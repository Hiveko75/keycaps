"""Which masa hotkeys only act while a boolean option is on.

Reads javap -c -p output (dis/<mod>/*.txt). For every reference to a Hotkeys.FIELD:
  - callback branch: `key == Hotkeys.X.getKeybind()` -> the body until the next branch; every effect (a call
    that is not a plain getter) and the conditions that must hold for it; what is returned when a gate fails.
  - held/pressed check: `Hotkeys.X.getKeybind().isKeybindHeld()` -> the conditions dominating the code that
    runs when the key is held, plus gates chained right after it (`held && option`).
Conditions are `getstatic <option>; getBooleanValue; ifeq/ifne`; others are shown as ?call / ?local.
"""
import re
import sys
from pathlib import Path
from collections import defaultdict

INS = re.compile(r'^\s*+(\d++): (\w++)\s*+(.*)$')


def method_name(line):
    if line == "  static {};":
        return "static{}"
    if not line.startswith("  ") or not line.endswith(";"):
        return None
    head, sep, params = line.partition("(")
    if not sep or ")" not in params:
        return None
    name = head.rsplit(" ", 1)[-1]
    return name if re.fullmatch(r"[\w$<>]+(?:\.[\w$<>]+)*", name) else None


def parse(path):
    """{method name: [(off, op, arg)]} plus switch targets folded into arg lists."""
    methods = {}; cur = None; ins = None; sw = None
    for line in path.read_text(encoding='utf-8', errors='replace').splitlines():
        name = method_name(line)
        if name:
            key = name; i = 2
            while key in methods: key = f'{name}#{i}'; i += 1
            cur = key; ins = methods[cur] = []; sw = None
            continue
        if ins is None: continue
        if sw is not None:
            t = re.match(r'^\s*(?:-?\d+|default): (\d+)$', line)
            if t: sw[2].append(int(t.group(1))); continue
            if line.strip() == '}': sw = None; continue
        mi = INS.match(line)
        if mi:
            off, op, arg = int(mi.group(1)), mi.group(2), mi.group(3)
            if op in ('tableswitch', 'lookupswitch'):
                sw = (off, op, []); ins.append(sw); continue
            ins.append((off, op, arg))
    return methods

def ref(arg):
    m = re.search(r'// (?:Field|Method|InterfaceMethod) ([\w/$]+)\.([\w$<>]+):', arg)
    return (m.group(1).replace('/', '.'), m.group(2)) if m else (None, None)

def short(cls, f):
    if cls is None: return '?'
    return cls.split('.')[-1] + '.' + str(f)

JUMPS = {'ifeq','ifne','iflt','ifge','ifgt','ifle','if_icmpeq','if_icmpne','if_icmplt','if_icmpge','if_icmpgt','if_icmple',
         'if_acmpeq','if_acmpne','ifnull','ifnonnull','goto','goto_w'}
ENDS = {'ireturn','areturn','return','lreturn','freturn','dreturn','athrow'}

def block_starts(ins, offs, idx):
    leaders = {offs[0]}
    for k, (_, op, arg) in enumerate(ins):
        if op in JUMPS:
            leaders.add(int(arg.split()[0]))
        elif op in ("tableswitch", "lookupswitch"):
            leaders.update(arg)
        elif op not in ENDS:
            continue
        if k + 1 < len(ins):
            leaders.add(offs[k + 1])
    return sorted(leaders.intersection(idx))


def split_blocks(ins):
    offs = [i[0] for i in ins]
    idx = {o: k for k, o in enumerate(offs)}
    starts = block_starts(ins, offs, idx)
    block_of = {}
    blocks = {}
    for bi, s in enumerate(starts):
        e = starts[bi + 1] if bi + 1 < len(starts) else None
        k = idx[s]; lst = []
        while k < len(ins) and (e is None or ins[k][0] < e):
            lst.append(ins[k]); block_of[ins[k][0]] = s; k += 1
        blocks[s] = lst
    return blocks, block_of, idx


def cfg(ins):
    blocks, block_of, idx = split_blocks(ins)
    succ = {}
    for s, lst in blocks.items():
        o, op, a = lst[-1]
        nxt = None
        k = idx[o] + 1
        if k < len(ins): nxt = ins[k][0]
        if op in ('goto', 'goto_w'): succ[s] = [int(a.split()[0])]
        elif op in JUMPS: succ[s] = [x for x in (int(a.split()[0]), nxt) if x is not None]
        elif op in ('tableswitch', 'lookupswitch'): succ[s] = list(set(a))
        elif op in ENDS: succ[s] = []
        else: succ[s] = [nxt] if nxt is not None else []
    preds = defaultdict(list)
    for s, ss in succ.items():
        for t in ss: preds[t].append(s)
    return blocks, succ, preds, dominators(blocks, preds, ins[0][0]), block_of, idx


def dominators(blocks, preds, entry):
    allb = list(blocks)
    dom = {b: set(allb) for b in allb}; dom[entry] = {entry}
    changed = True
    while changed:
        changed = False
        for b in allb:
            if b == entry: continue
            ps = [dom[p] for p in preds[b]]
            new = (set.intersection(*ps) if ps else set()) | {b}
            if new != dom[b]: dom[b] = new; changed = True
    return dom

GETTERS = re.compile(r'\.(getBooleanValue|getKeybind|isKeybindHeld|isPressed|getIntegerValue|getDoubleValue|getStringValue|'
                     r'getOptionListValue|getInstance|equals|ordinal|values|valueOf|getKeys|hasToolItem|getToolMode|'
                     r'booleanValue|intValue|getBooleanValueDefault|isModifierKeyHeld|isScreenOpen|getScreen|screen)\b')

def condition(lst):
    """For a block ending in ifeq/ifne after getBooleanValue: (name, jump_if_true?)"""
    _, op, _ = lst[-1]
    if op not in ('ifeq', 'ifne'): return None
    if len(lst) >= 2:
        _, op2, a2 = lst[-2]
        c2, m2 = ref(a2)
        if op2.startswith('invoke') and m2 == 'getBooleanValue' and len(lst) >= 3:
            c3, f3 = ref(lst[-3][2])
            if lst[-3][1] == 'getstatic':
                return (short(c3, f3), op == 'ifne')
        if op2.startswith('invoke') and c2:
            return ('?call:' + short(c2, m2), op == 'ifne')
        if op2 == 'iload' or op2.startswith('iload_'):
            return ('?local' + (a2 or op2.split('_')[-1]), op == 'ifne')
        if op2 in ('getstatic', 'getfield'):
            return ('?field:' + short(*ref(a2)), op == 'ifne')
    return ('?cond', op == 'ifne')

def gates_for(target, blocks, succ, preds, dom):
    """Conditions that must hold to reach block `target`: for a condition block B with successors, if one
    successor S dominates target and S's only predecessor is B, the edge to S is required."""
    out = []
    for b in dom[target]:
        lst = blocks[b]
        c = condition(lst)
        if not c: continue
        name, jump_if_true = c
        jt = int(lst[-1][2].split()[0])
        ss = succ[b]
        ft = [s for s in ss if s != jt]
        for s, val in ((jt, jump_if_true), (ft[0] if ft else None, not jump_if_true)):
            if s is None or s == target and b == target: continue
            if s in dom[target] and preds[s] == [b]:
                out.append(('+' if val else '-') + name)
    return out

def read_hotkeys(path):
    hk = {}  # FIELD -> name
    expect = False; last = None
    for line in path.read_text(encoding='utf-8').splitlines():
        if re.search(r'new\s+#\d+\s+// class fi/dy/masa/malilib/config/options/ConfigHotkey$', line):
            expect = True; last = None; continue
        m = re.search(r'ldc(?:_w)?\s+#\d+\s+// String (\w+)$', line)
        if m and expect and last is None: last = m.group(1)
        m2 = re.search(r'putstatic.*Field (\w+):Lfi/dy/masa/malilib/config/options/ConfigHotkey;', line)
        if m2:
            hk[m2.group(1)] = last or m2.group(1); expect = False; last = None

    return hk


def collect(folder, hkcls, hk):
    result = defaultdict(lambda: {'callback': [], 'sites': []})
    for path in folder.glob("*.txt"):
        if not path.is_file() or path.is_symlink() or path.resolve().parent != folder:
            continue
        cls = path.stem
        try:
            methods = parse(path)
        except Exception as e:
            print('parse fail', path.name, e, file=sys.stderr); continue
        if cls != hkcls:
            for name, instructions in methods.items():
                inspect_method(instructions, hkcls, hk, result, short(cls, name))
    return result


def inspect_method(ins, hkcls, hk, result, location):
    references = {}
    for k, (_, op, arg) in enumerate(ins):
        if op == "getstatic":
            owner, field = ref(arg)
            if owner == hkcls and field in hk:
                references[k] = hk[field]
    if not references:
        return
    try:
        graph = cfg(ins)
    except (ValueError, KeyError, IndexError) as error:
        print("cfg fail", location, error, file=sys.stderr)
        return
    for k, name in references.items():
        inspect_site(ins, k, graph, result[name], location)


def inspect_site(ins, k, graph, result, location):
    nxt = ins[k + 1:k + 4]
    ops = [(op, ref(arg)[1]) for _, op, arg in nxt]
    site = {"in": location}
    if len(ops) >= 2 and ops[0][1] == "getKeybind":
        op, method = ops[1]
        if method == "setCallback":
            result["callback"].append(location)
            return
        if op in ("if_acmpne", "if_acmpeq"):
            site.update(kind="callback-branch", effects=effects_for(ins, nxt[1], graph))
        elif method in ("isKeybindHeld", "isPressed"):
            site.update(held_site(ins, k + 3, graph, method))
    if "kind" not in site:
        site["kind"] = "other:" + ",".join(f"{a}/{b}" for a, b in ops[:2])
    result["sites"].append(site)


def effects_for(ins, branch, graph):
    blocks, succ, preds, dom, block_of, idx = graph
    offset, op, arg = branch
    target = int(arg.split()[0])
    start = idx[offset] + 1 if op == "if_acmpne" else idx[target]
    effects = []
    for pos, opcode, operand in ins[start:]:
        if op == "if_acmpne" and pos >= target:
            break
        owner, method = ref(operand)
        if opcode.startswith("invoke"):
            if not owner or GETTERS.search("." + method) or owner.startswith(("java.", "com.google")):
                continue
            effect = short(owner, method)
        elif opcode in ("putstatic", "putfield"):
            effect = "set " + short(owner, method)
        else:
            continue
        effects.append((effect, gates_for(block_of[pos], blocks, succ, preds, dom)))
    return effects


def held_site(ins, j, graph, method):
    if j >= len(ins) or ins[j][1] not in ("ifeq", "ifne"):
        return {"kind": method + "(value used)"}
    blocks, succ, preds, dom, block_of, _ = graph
    _, op, arg = ins[j]
    held = int(arg.split()[0]) if op == "ifne" else ins[j + 1][0]
    gates = gates_for(block_of[held], blocks, succ, preds, dom) if held in block_of else ["?unreachable"]
    seen = set()
    while held in blocks and held not in seen:
        seen.add(held)
        block = blocks[held]
        test = condition(block)
        if not test or len(block) > 4:
            break
        name, jump_if_true = test
        gates.append(("-" if jump_if_true else "+") + name)
        target = int(block[-1][2].split()[0])
        held = next((s for s in succ[held] if s != target), None)
    return {"kind": method, "gates": gates}



def display(hk, result):
    for f, n in sorted(hk.items(), key=lambda x: x[1]):
        r = result.get(n)
        print(f'## {n}  ({f}){"  CALLBACK" if r and r["callback"] else ""}')
        if not r: print('   (no uses)'); continue
        for s in r['sites']:
            if s['kind'] == 'callback-branch':
                eff = s['effects']
                print(f'   branch in {s["in"]}: ' + ('; '.join(f'{e}[{" ".join(g)}]' for e, g in eff[:6]) or 'no effects'))
            elif 'gates' in s:
                print(f'   {s["kind"]} in {s["in"]}: gates {" ".join(s["gates"]) or "-"}')
            else:
                print(f'   {s["kind"]} in {s["in"]}')


def main(mod, hotkeys):
    if not re.fullmatch(r"[\w-]+", mod) or not re.fullmatch(r"[\w$]+(?:\.[\w$]+)*", hotkeys):
        raise ValueError("Expected a mod directory name and a Java class name")
    base = Path("dis").resolve()
    folder = (base / mod).resolve()
    path = (folder / (hotkeys + ".txt")).resolve()
    if folder.parent != base or path.parent != folder:
        raise ValueError("Unexpected input path")
    hk = read_hotkeys(path)
    display(hk, collect(folder, hotkeys, hk))


if __name__ == "__main__":
    main(*sys.argv[1:])
