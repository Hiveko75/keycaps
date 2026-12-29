"""Small javap fixtures for the offline hotkey inspector."""
from contextlib import chdir, redirect_stdout
import io
from pathlib import Path
import tempfile
import unittest

import masa_gates as gates


class InspectorTest(unittest.TestCase):
    def test_hotkey_usage(self):
        with tempfile.TemporaryDirectory() as tmp, chdir(tmp):
            folder = Path("dis/tw")
            folder.mkdir(parents=True)
            folder.joinpath("mod.Keys.txt").write_text("""
  static {};
     0: new #1 // class fi/dy/masa/malilib/config/options/ConfigHotkey
     1: ldc #2 // String action
     2: putstatic #3 // Field ACTION:Lfi/dy/masa/malilib/config/options/ConfigHotkey;
     3: putstatic #4 // Field UNUSED:Lfi/dy/masa/malilib/config/options/ConfigHotkey;
""")
            def method(name, body):
                return f"""
  public void {name}();
    0: getstatic #1 // Field mod/Keys.ACTION:Z
    1: invokevirtual #2 // Method mod/Keys.getKeybind:()Z
{body}
   10: return
"""
            pressed = "    2: invokevirtual #3 // Method mod/Input.isPressed:()Z"
            gates_file = folder / "mod.Player.txt"
            gates_file.write_text(
                method("click", "    2: if_acmpne 10\n    3: invokevirtual #3 // Method mod/Effect.run:()V\n    4: putfield #4 // Field mod/State.value:Z")
                + method("hold", pressed + "\n    3: ifeq 10\n    4: iload_1\n    5: ifeq 10\n    6: return")
                + method("hold", pressed)
                + method("callback", "    2: invokevirtual #4 // Method mod/Input.setCallback:()V")
                + method("other", "    2: pop"))
            out = io.StringIO()
            with redirect_stdout(out):
                gates.main("tw", "mod.Keys")
            for text in ("Player.click", "Effect.run", "Player.hold", "CALLBACK", "UNUSED", "other:"):
                self.assertIn(text, out.getvalue())
            for mod, cls in [("../tw", "mod.Keys"), ("tw", "../Keys"), ("tw", "a..b")]:
                with self.assertRaises(ValueError):
                    gates.main(mod, cls)

    def test_control_flow(self):
        self.assertEqual(gates.method_name("  public mod.Player();"), "mod.Player")
        self.assertEqual(gates.condition([(0, "iload_1", ""), (1, "ifne", "4")]), ("?local1", True))
        self.assertEqual(gates.condition([(0, "getfield", "// Field a/B.flag:Z"), (1, "ifeq", "4")]),
                         ("?field:B.flag", False))
        self.assertEqual(gates.condition([(0, "getstatic", "// Field a/B.option:Z"),
                                          (1, "invokevirtual", "// Method a/C.getBooleanValue:()Z"),
                                          (2, "ifeq", "6")]), ("B.option", False))
        blocks, succ, _, dom, _, _ = gates.cfg([(0, "tableswitch", [2, 4]), (2, "goto", "4"), (4, "return", "")])
        self.assertEqual(set(blocks), {0, 2, 4})
        self.assertEqual(set(succ[0]), {2, 4})
        self.assertEqual(dom[4], {0, 4})
