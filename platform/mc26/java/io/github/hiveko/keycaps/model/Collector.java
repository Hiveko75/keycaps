package io.github.hiveko.keycaps.model;

import io.github.hiveko.keycaps.Compat;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.hiveko.keycaps.Keycaps;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads every key binding live: Minecraft's key mappings (which includes every mod that uses the Key
 * Binds menu) with the debug (F3) combinations, Multi Key Bindings' extra bindings and modifiers, and
 * malilib hotkeys. Multi Key Bindings and malilib are read through reflection, so they stay optional.
 */
public final class Collector {
    private static final Set<String> WARNED = new HashSet<>();

    private Collector() {}

    /** Ids of the malilib hotkeys found by the last {@link #collect()}. */
    private static final Set<String> MALILIB_IDS = new HashSet<>();

    /** The actions each action is made to share its key with (a situation rule's "shares"), from the last collect. */
    private static final Map<String, Set<String>> SHARES = new HashMap<>();

    /**
     * True when one of the two actions is made to share its key with the other, so they never count as a
     * conflict: Litematica's schematic pick block keys only act on schematic blocks and leave the key to
     * Minecraft's Pick Block otherwise.
     */
    public static boolean madeToShare(Entry a, Entry b) {
        Set<String> sa = SHARES.get(a.id()), sb = SHARES.get(b.id());
        return (sa != null && sa.contains(b.id())) || (sb != null && sb.contains(a.id()));
    }

    static void rememberShares(String id, Situations.Rule rule) {
        if (rule == null || rule.shares().isEmpty()) return;
        SHARES.computeIfAbsent(id, k -> new HashSet<>()).addAll(rule.shares());
    }

    public static boolean isMalilib(Entry e) {
        return MALILIB_IDS.contains(e.id());
    }

    public static List<Entry> collect() {
        List<Entry> out = new ArrayList<>();
        MALILIB_IDS.clear();
        SHARES.clear();
        Minecraft mc = Minecraft.getInstance();
        Options o = mc.options;
        Mkb mkb = Mkb.get();

        Set<KeyMapping> debug = new HashSet<>(Compat.debugKeys(o));
        addMappings(out, o, mkb, debug);
        addExtras(out, mkb);
        Malilib.collect(out);
        Compat.addHardcodedDebug(out);
        addFixed(out, o, mkb, debug);
        return out;
    }

    private static void addMappings(List<Entry> out, Options o, Mkb mkb, Set<KeyMapping> debug) {
        KeyMapping debugModifierMapping = Compat.debugModifier(o), overlayMapping = Compat.debugOverlay(o);
        InputConstants.Key debugModifier = Compat.debugModifierKey();
        InputConstants.Key overlay = overlayMapping == null ? null : KeyMappingHelper.getBoundKeyOf(overlayMapping);

        for (KeyMapping km : o.keyMappings) {
            if (km.isUnbound()) continue;
            InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(km);
            String id = km.getName();
            Component name = Component.translatable(id);
            Component source = Compat.categoryLabel(km);
            String context = Compat.categoryId(km) + " " + source.getString();
            String group = Groups.groupOf(id, context);
            Situations.Rule rule = Situations.ruleOf(id, context);
            Component off = offNote(rule);
            Set<String> when = off != null ? Situations.SWITCHED_OFF : Situations.of(rule, Situations.IN_WORLD);
            rememberShares(id, rule);
            // the overlay (F3) and the debug modifier are not in Options.debugKeys, only the F3 + … combinations
            if (debug.contains(km) || km == debugModifierMapping || km == overlayMapping) {
                if (km == debugModifierMapping) {
                    if (!key.equals(overlay)) {
                        out.add(new Entry(Layer.NORMAL, key.getName(), id, name, source, group,
                                join(Component.translatable("keycaps.note.debug_modifier"), off), when));
                    }
                } else if (km == overlayMapping) {
                    Component note = key.equals(debugModifier) ? Component.translatable("keycaps.note.debug_modifier") : null;
                    out.add(new Entry(Layer.NORMAL, key.getName(), id, name, source, group, join(note, off), when));
                } else {
                    out.add(new Entry(Layer.F3, key.getName(), id, name, source, group, off, when));
                }
                continue;
            }
            addWithModifiers(out, key.getName(), withAdded(mkb.modifiers(id), rule), id, name, source, group, when, off);
        }
    }

    private static void addExtras(List<Entry> out, Mkb mkb) {
        // Multi Key Bindings: extra bindings for an action, and its own toggle actions
        for (Mkb.Extra b : mkb.extras()) {
            String base = b.action().startsWith("multi.") ? b.action().substring("multi.".length()) : b.action();
            String group = Groups.groupOf(b.action(), base + " " + b.category());
            Situations.Rule rule = Situations.ruleOf(base, b.category());
            rememberShares(b.action(), rule);
            Component source = Component.translatable("keycaps.source.mkb");
            List<String> mods = mkb.modifiers(b.id());
            if (mods.isEmpty()) mods = mkb.modifiers(b.action());
            Component off = offNote(rule);
            addWithModifiers(out, b.key(), withAdded(mods, rule), b.action(), b.name(), source, group,
                    off != null ? Situations.SWITCHED_OFF : Situations.of(rule, Situations.IN_WORLD), off);
        }
    }

    private static KeyMapping mapping(Options options, String id) {
        KeyMapping match = null;
        for (KeyMapping key : options.keyMappings) {
            if (key.getName().equals(id)) match = key;
        }
        return match;
    }

    /**
     * Keys mods read directly instead of registering them ({@link Situations#fixed()}): a fixed key (Scroll Walk's
     * Alt) or a modifier on another action's key (Minecraft's Ctrl + Drop drops the whole stack). Shown with a
     * "fixed in …" note and checked for conflicts like the rest.
     */
    private static void addFixed(List<Entry> out, Options o, Mkb mkb, Set<KeyMapping> debug) {
        for (Situations.Fixed f : Situations.fixed()) {
            if (!applies(f, o)) continue;
            Situations.Rule rule = f.rule();
            Component name = Component.translatableWithFallback(f.name(), f.fallback());
            Component source = Component.literal(ModScreens.modName(f.mod()));
            Component off = offNote(rule);
            Component note = join(Component.translatable("keycaps.note.fixed", source), off);
            Set<String> when = off != null ? Situations.SWITCHED_OFF : Situations.of(rule, Situations.IN_WORLD);
            rememberShares(f.id(), rule);
            if (f.whileHeld() != null) {
                addHeld(out, f, mapping(o, f.whileHeld()), name, source, when, off);
                continue;
            }
            String group = Groups.groupOf(f.id(), f.mod());
            if (f.with() == null) {
                for (String key : f.keys()) {
                    // the wheel and mouse movement are no key bindings anywhere: no "fixed in" note for them
                    Component n = KeyboardShape.isMouseExtra(key) ? off : note;
                    addWithModifiers(out, key, withAdded(List.of(), rule), f.id(), name, source, group, when, n);
                }
            } else {
                KeyMapping base = mapping(o, f.with());
                if (base == null || base.isUnbound()) continue;
                String key = KeyMappingHelper.getBoundKeyOf(base).getName();
                if (debug.contains(base)) {
                    // an F3 combination with one more key held (Language Reload: F3 + Shift + J)
                    String added = Situations.addedModifier(rule);
                    Component held = added == null ? null
                            : Component.translatable("keycaps.note.hold", io.github.hiveko.keycaps.Compat.keyDisplayName(InputConstants.getKey(added)));
                    out.add(new Entry(Layer.F3, key, f.id(), name, source, group, join(held, note), when));
                } else {
                    addWithModifiers(out, key, withAdded(mkb.modifiers(f.with()), rule), f.id(), name, source, group, when, note);
                }
            }
        }
    }

    private static boolean applies(Situations.Fixed fixed, Options options) {
        if (!"minecraft".equals(fixed.mod()) && !FabricLoader.getInstance().isModLoaded(fixed.mod())) return false;
        // A registered binding takes precedence over its fixed fallback.
        return fixed.unless() == null || mapping(options, fixed.unless()) == null;
    }

    private static void addHeld(List<Entry> out, Situations.Fixed f, KeyMapping held, Component name,
                                Component source, Set<String> when, Component off) {
        // the wheel or mouse movement while another binding's key is held (Leawind's Adjust Camera):
        // a Ctrl / Alt / Shift key gives that layer (its side), any other key its own "X +" layer
        if (held == null || held.isUnbound()) return;
        String group = Groups.groupOf(f.id(), f.mod());
        String heldKey = KeyMappingHelper.getBoundKeyOf(held).getName();
        for (String key : f.keys()) {
            if (Layer.ofModifier(heldKey) != null) {
                addWithModifiers(out, key, List.of(heldKey), f.id(), name, source, group, when, off);
            } else {
                out.add(new Entry(Layer.hold(heldKey), key, f.id(), name, source, group, off, when));
            }
        }
    }

    /** Marks a modifier that works on either side (left or right Ctrl, Alt, Shift). */
    static final String ANY_SIDE = "*";

    /** The modifiers plus the one a situation rule says the mod adds itself (the emoji picker's Ctrl). */
    static List<String> withAdded(List<String> modifiers, Situations.Rule rule) {
        String added = Situations.addedModifier(rule);
        if (added == null) return modifiers;
        Layer layer = Layer.ofModifier(added);
        for (String m : modifiers) if (Layer.ofModifier(m) == layer) return modifiers;
        List<String> out = new ArrayList<>(modifiers);
        out.add(0, ANY_SIDE + added); // the mod checks Ctrl/Alt/Shift itself: either side works
        return out;
    }

    /**
     * "Works only while … is on" when an option the rule needs is switched off now ({@link Needs}), else null.
     * Such an action is {@link Situations#OFF}: shown, but never part of a conflict.
     */
    static Component offNote(Situations.Rule rule) {
        List<String> off = Needs.switchedOff(rule);
        if (off.isEmpty()) return null;
        return Component.translatable("keycaps.note.needs", String.join(", ", off));
    }

    /** Both notes in one line ("a · b"), or the one that is there. */
    static Component join(Component a, Component b) {
        if (a == null) return b;
        if (b == null) return a;
        return Component.empty().append(a).append(" · ").append(b);
    }

    /** Puts an action into the layer its modifiers stand for; other held keys become a note. */
    static void addWithModifiers(List<Entry> out, String key, List<String> modifiers, String id,
                                 Component name, Component source, String group, Set<String> when, Component extra) {
        Layer layer = Layer.NORMAL;
        String side = null;
        List<String> other = new ArrayList<>();
        // The layer does not depend on the order the keys were stored in (Ctrl + Alt + Q and Alt + Ctrl + Q are the
        // same shortcut and must meet on one layer to be compared): Ctrl before Alt before Shift.
        int layerAt = -1, best = Integer.MAX_VALUE;
        for (int i = 0; i < modifiers.size(); i++) {
            int rank = modifierRank(stripAnySide(modifiers.get(i)));
            if (rank < best) {
                best = rank;
                layerAt = i;
            }
        }
        for (int i = 0; i < modifiers.size(); i++) {
            String m = modifiers.get(i);
            boolean anySide = m.startsWith(ANY_SIDE);
            m = stripAnySide(m);
            if (i == layerAt) {
                layer = Layer.ofModifier(m);
                side = anySide ? null : m;
            } else other.add(m);
        }
        // A chord requiring both sides remains visible with either side selected.
        for (String m : other) {
            if (Layer.ofModifier(m) == layer && !m.equals(side)) side = null;
        }
        other.sort(java.util.Comparator.<String>comparingInt(Collector::modifierRank)
                .thenComparing(java.util.Comparator.naturalOrder()));
        // other keys held as well ("Alt" for Ctrl + Drop when Drop is Alt + Q): shown before the action's name
        out.add(new Entry(layer, key, id, name, source, group, extra, when, side, heldText(other)));
    }

    private static String stripAnySide(String modifier) {
        return modifier.startsWith(ANY_SIDE) ? modifier.substring(ANY_SIDE.length()) : modifier;
    }

    /** Ctrl 0, Alt 1, Shift 2; any other key comes after them. */
    private static int modifierRank(String keyName) {
        Layer l = Layer.ofModifier(keyName);
        return l == Layer.CTRL ? 0 : l == Layer.ALT ? 1 : l == Layer.SHIFT ? 2 : Integer.MAX_VALUE;
    }

    /** The keys' names joined with " + " ("Ctrl + B"), or null for none. */
    static String heldText(List<String> keys) {
        if (keys.isEmpty()) return null;
        StringBuilder held = new StringBuilder();
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) held.append(" + ");
            held.append(io.github.hiveko.keycaps.Compat.keyDisplayName(InputConstants.getKey(keys.get(i))).getString());
        }
        return held.toString();
    }

    static void warnOnce(String what, Throwable t) {
        if (WARNED.add(what)) Keycaps.LOGGER.warn("Keycaps could not read {}; leaving it out", what, t);
    }

    // ------------------------------------------------------------------------------------------------

    /** Multi Key Bindings (us.kenny), through reflection. */
    static final class Mkb {
        record Extra(String id, String action, String key, Component name, String category) {}

        private static final Mkb INSTANCE = new Mkb();
        private final boolean present;
        private Method getAllModifiers, getKeyBindings, getId, getAction, getKey, getTranslationKey, getCategory, isUnbound;

        static Mkb get() {
            return INSTANCE;
        }

        private Mkb() {
            boolean ok = false;
            if (FabricLoader.getInstance().isModLoaded("multi-key-bindings") || classExists("us.kenny.ModifierManager")) {
                try {
                    Class<?> mm = Class.forName("us.kenny.ModifierManager");
                    getAllModifiers = mm.getMethod("getAllModifiers");
                    Class<?> kbm = Class.forName("us.kenny.MultiKeyBindingManager");
                    getKeyBindings = kbm.getMethod("getKeyBindings");
                    Class<?> mkb = Class.forName("us.kenny.core.MultiKeyBinding");
                    getId = mkb.getMethod("getId");
                    getAction = mkb.getMethod("getAction");
                    getKey = mkb.getMethod("getKey");
                    try {
                        getTranslationKey = mkb.getMethod("getTranslationKey");
                    } catch (NoSuchMethodException e) {
                        getTranslationKey = null; // older Multi Key Bindings: worked out from the action below
                    }
                    getCategory = mkb.getMethod("getCategory");
                    isUnbound = mkb.getMethod("isUnbound");
                    ok = true;
                } catch (Throwable t) {
                    warnOnce("Multi Key Bindings", t);
                }
            }
            present = ok;
        }

        List<String> modifiers(String action) {
            if (!present) return List.of();
            try {
                Map<?, ?> all = (Map<?, ?>) getAllModifiers.invoke(null);
                Object list = all.get(action);
                if (!(list instanceof Collection<?> c)) return List.of();
                List<String> names = new ArrayList<>();
                for (Object k : c) if (k instanceof InputConstants.Key key) names.add(key.getName());
                return names;
            } catch (Throwable t) {
                warnOnce("Multi Key Bindings modifiers", t);
                return List.of();
            }
        }

        /**
         * The action's name key. Multi Key Bindings' getDisplayName() is the bound key's name ("Middle Button"),
         * so the name comes from getTranslationKey(): its own toggles keep their id ("multi.toggle.options.autoJump"
         * = Auto-Jump Toggle), extra bindings of a key binding drop the "multi." prefix ("key.crawl").
         */
        private String translationKey(Object binding, String action) {
            try {
                if (getTranslationKey != null && getTranslationKey.invoke(binding) instanceof String k && !k.isEmpty()) return k;
            } catch (Throwable t) {
                warnOnce("a Multi Key Bindings action name", t);
            }
            if (action.startsWith("multi.toggle.")) return action;
            return action.startsWith("multi.") ? action.substring("multi.".length()) : action;
        }

        List<Extra> extras() {
            if (!present) return List.of();
            List<Extra> out = new ArrayList<>();
            try {
                if (!(getKeyBindings.invoke(null) instanceof Collection<?> bindings)) {
                    throw new IllegalStateException("Expected a collection of key bindings");
                }
                for (Object b : bindings) {
                    if ((boolean) isUnbound.invoke(b)) continue;
                    InputConstants.Key key = (InputConstants.Key) getKey.invoke(b);
                    Object cat = getCategory.invoke(b);
                    String category = Compat.categoryIdOf(cat);
                    String action = (String) getAction.invoke(b);
                    out.add(new Extra(String.valueOf(getId.invoke(b)), action, key.getName(),
                            Component.translatable(translationKey(b, action)), category));
                }
            } catch (Throwable t) {
                warnOnce("Multi Key Bindings bindings", t);
            }
            return out;
        }
    }

    /** malilib hotkeys (MiniHUD, Tweakeroo, Litematica, …), through reflection. */
    static final class Malilib {
        private static final Component SOURCE_FALLBACK = Component.literal("malilib");

        private final Method getKeybindManager, getKeybindCategories, getModName, getHotkeys, getKeybind, getKeys,
                getSettings, getName, getPrettyName;
        private final HotkeyOptions options;

        private Malilib() throws ReflectiveOperationException {
            // methods taken from the public interfaces, so the classes behind them may be anything
            getKeybindManager = Class.forName("fi.dy.masa.malilib.event.InputEventHandler").getMethod("getKeybindManager");
            getKeybindCategories = Class.forName("fi.dy.masa.malilib.hotkeys.IKeybindManager").getMethod("getKeybindCategories");
            Class<?> cat = Class.forName("fi.dy.masa.malilib.hotkeys.KeybindCategory");
            getModName = cat.getMethod("getModName");
            getHotkeys = cat.getMethod("getHotkeys");
            getKeybind = Class.forName("fi.dy.masa.malilib.hotkeys.IHotkey").getMethod("getKeybind");
            Class<?> keybind = Class.forName("fi.dy.masa.malilib.hotkeys.IKeybind");
            getKeys = keybind.getMethod("getKeys");
            getSettings = keybind.getMethod("getSettings");
            Class<?> config = Class.forName("fi.dy.masa.malilib.config.IConfigBase");
            getName = config.getMethod("getName");
            getPrettyName = config.getMethod("getPrettyName");
            options = new HotkeyOptions(getSettings.getReturnType());
        }

        static void collect(List<Entry> out) {
            if (!FabricLoader.getInstance().isModLoaded("malilib")) return;
            try {
                new Malilib().read(out);
            } catch (ReflectiveOperationException | LinkageError failure) {
                warnOnce("malilib methods", failure);
            }
        }

        private void read(List<Entry> out) {
            try {
                Object manager = getKeybindManager.invoke(null);
                if (!(getKeybindCategories.invoke(manager) instanceof List<?> categories)) {
                    throw new IllegalStateException("Expected a list of malilib categories");
                }
                for (Object cat : categories) {
                    String modName = (String) getModName.invoke(cat);
                    if (!(getHotkeys.invoke(cat) instanceof List<?> hotkeys)) {
                        throw new IllegalStateException("Expected a list of malilib hotkeys");
                    }
                    for (Object hk : hotkeys) {
                        try {
                            add(out, modName, hk);
                        } catch (Throwable t) {
                            warnOnce("a malilib hotkey of " + modName, t);
                        }
                    }
                }
            } catch (Throwable t) {
                warnOnce("malilib hotkeys", t);
            }
        }

        /**
         * One malilib hotkey. A single key goes on the plain keyboard. Combinations get their own tabs, so the
         * plain keyboard stays single keys only: Ctrl / Alt / Shift + key go to those layers, debug key + key
         * to the F3 layer, and a sequence that starts with an ordinary key (Litematica's B, C) to that key's
         * "B +" layer. Additional held keys appear beside the action name.
         */
        private void add(List<Entry> out, String modName, Object hotkey) throws Exception {
            Object keybind = getKeybind.invoke(hotkey);
            List<?> keys = (List<?>) getKeys.invoke(keybind);
            if (keys == null || keys.isEmpty()) return;
            Object settings = getSettings.invoke(keybind);
            Set<String> defaults = options.situations(settings);

            List<String> names = new ArrayList<>();
            for (Object k : keys) {
                String n = keyName(((Number) k).intValue());
                if (n == null) return;
                names.add(n);
            }
            String main = names.get(names.size() - 1);
            List<String> held = new ArrayList<>(names.subList(0, names.size() - 1));

            String hotkeyName = (String) getName.invoke(hotkey);
            String pretty = (String) getPrettyName.invoke(hotkey);
            String id = HotkeyOptions.id(modName, hotkeyName);
            Component source = modName.isEmpty() ? SOURCE_FALLBACK : Component.literal(modName);
            String group = Groups.groupOf(id, modName);
            Component name = Component.literal(pretty);
            MALILIB_IDS.add(id);
            Situations.Rule rule = Situations.ruleOf(id, modName);
            rememberShares(id, rule);
            Component off = offNote(rule);
            Set<String> when = off != null ? Situations.SWITCHED_OFF
                    : Situations.of(rule, defaults);

            Chord chord = options.chord(settings, names);
            List<String> ordinary = new ArrayList<>();
            for (String h : held) if (Layer.ofModifier(h) == null) ordinary.add(h);
            if (ordinary.isEmpty()) {
                addWithModifiers(out, main, held, id, name, source, group, when, off);
            } else if (held.size() == 1) {
                String debugKey = Compat.debugModifierKey().getName();
                Layer layer = held.get(0).equals(debugKey) ? Layer.F3 : Layer.hold(held.get(0));
                out.add(new Entry(layer, main, id, name, source, group, off, when));
            } else {
                // An ordinary key held first and more keys with it (B + Ctrl + Q): on that key's layer, the other
                // held keys written before the action's name. Before, such a hotkey was left out of the map.
                String first = ordinary.get(0);
                String debugKey = Compat.debugModifierKey().getName();
                Layer layer = first.equals(debugKey) ? Layer.F3 : Layer.hold(first);
                List<String> rest = new ArrayList<>(held);
                rest.remove(first);
                out.add(new Entry(layer, main, id, name, source, group, off, when, null, heldText(rest)));
            }
            out.set(out.size() - 1, out.getLast().withChord(chord));
        }

        /**
         * malilib 26.3 stores SDL scan codes (the key's position, like Minecraft's own key values: A = 4,
         * Left Alt = 226) and mouse buttons as Minecraft's button number minus 100 (left = -99).
         */
        private static String keyName(int code) {
            if (code >= -100 && code < 0) {
                return InputConstants.Type.MOUSE.getOrCreate(code + 100).getName();
            }
            if (code <= 0) return null;
            return Compat.KEYBOARD.getOrCreate(code).getName();
        }
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name, false, Collector.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
