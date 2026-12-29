package io.github.hiveko.keycaps.model;

import java.util.List;
import java.util.Set;

/** Standalone assertions executed only by the analysis workflow. */
public final class TestConflicts {
    private TestConflicts() {}

    private static Entry entry(String id, String side, String also) {
        return new Entry(Layer.CTRL, "q", id, null, null, "example", null, Situations.IN_WORLD, side, also);
    }

    private static Entry sequence(String id, String first, String last, boolean ordered) {
        return new Entry(Layer.hold(first), last, id, null, null, "group", null, Situations.IN_MENU)
                .withChord(new Chord(List.of(first, last), ordered, false));
    }

    private enum Context { INGAME, GUI, ANY }

    public record Options(Context getContext, boolean isOrderSensitive, boolean getAllowExtraKeys) {}
    public record Legacy(Object getContext) {}

    private static void settings() throws ReflectiveOperationException {
        var reader = new HotkeyOptions(Options.class);
        var menu = new Options(Context.GUI, false, true);
        var world = new Options(Context.INGAME, true, false);
        var keys = List.of("ctrl", "c");
        assert reader.situations(menu).equals(Situations.IN_MENU);
        assert reader.situations(world).equals(Situations.IN_WORLD);
        assert reader.situations(new Options(Context.ANY, false, false)).equals(Situations.WORLD_AND_MENU);
        assert reader.chord(menu, keys).equals(new Chord(keys, false, true));
        assert reader.chord(world, keys).equals(new Chord(keys, true, false));
        var legacy = new HotkeyOptions(Legacy.class);
        assert legacy.situations(new Legacy(null)).equals(Situations.IN_WORLD);
        assert legacy.chord(new Legacy(Context.GUI), keys).equals(new Chord(keys, true, false));
        java.util.Locale previous = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"));
            assert HotkeyOptions.id("Item Scroller", "craft").equals("item_scroller:craft");
        } finally {
            java.util.Locale.setDefault(previous);
        }
    }

    private static boolean enabled;
    private static final TestConflicts CONFIG = new TestConflicts();
    private boolean nested;

    private static void options() {
        String prefix = TestConflicts.class.getName() + "#";
        var rule = new Situations.Rule(null, null, null, List.of(prefix + "enabled", prefix + "CONFIG.nested"), List.of());
        assert Needs.switchedOff(rule).size() == 2;
        enabled = true;
        CONFIG.nested = true;
        assert Needs.switchedOff(rule).isEmpty();
    }

    private static void contextOverrides() {
        var pattern = java.util.regex.Pattern.compile("test");
        var config = new com.google.gson.JsonObject();
        var inherited = Situations.parseRule(pattern, config);
        assert Situations.of(inherited, Situations.IN_MENU).equals(Situations.IN_MENU);
        config.add("when", new com.google.gson.JsonArray());
        var disabled = Situations.parseRule(pattern, config);
        assert Situations.of(disabled, Situations.IN_MENU).isEmpty();
        config.addProperty("when", "WORLD");
        var explicit = Situations.parseRule(pattern, config);
        assert Situations.of(explicit, Situations.IN_MENU).equals(Situations.IN_WORLD);
    }

    private static void expectFieldError(String field, Runnable read) {
        try {
            read.run();
            throw new AssertionError("Accepted invalid " + field);
        } catch (IllegalArgumentException invalid) {
            assert invalid.getMessage().contains(field) : invalid;
        }
    }

    private static void fieldDiagnostics() {
        var group = com.google.gson.JsonParser.parseString("""
                {"id":"group","color":"#012345","row":2.0}
                """).getAsJsonObject();
        assert Groups.parseGroup(group).row() == 2;
        group.addProperty("row", "2");
        assert Groups.parseGroup(group).row() == 2;
        group.addProperty("row", 2.5);
        expectFieldError("row", () -> Groups.parseGroup(group));
        group.addProperty("row", 2147483648L);
        expectFieldError("row", () -> Groups.parseGroup(group));
        group.addProperty("row", "first");
        expectFieldError("row", () -> Groups.parseGroup(group));
        group.remove("row");
        assert Groups.parseGroup(group).row() == 1;
        assert Groups.parseGroup(group).color() == 0xff012345;
        group.addProperty("color", "aBcDeF");
        assert Groups.parseGroup(group).color() == 0xffabcdef;
        group.addProperty("color", "#80AbCDef");
        assert Groups.parseGroup(group).color() == 0x80abcdef;
        group.addProperty("color", "00112233");
        assert Groups.parseGroup(group).color() == 0x00112233;
        for (String invalid : List.of("bad!", "#abc", "1234567", "123456789", "-12345", "+12345", "#GG0000", "", "##123456")) {
            group.addProperty("color", invalid);
            expectFieldError("color", () -> Groups.parseGroup(group));
        }

        var bad = com.google.gson.JsonParser.parseString("""
                {"id":"action","key":"space","with":null,"when":["world",null]}
                """).getAsJsonObject();
        expectFieldError("when[1]", () -> Situations.parseFixed(bad));
        bad.remove("when");
        expectFieldError("with", () -> Situations.parseFixed(bad));
        bad.remove("with");
        assert Situations.parseFixed(bad).mod().equals("minecraft");
    }

    private static void malformedConfig() {
        var config = com.google.gson.JsonParser.parseString("""
                {"groups": {}, "rules": null, "fixed": false}
                """).getAsJsonObject();
        Groups.load(config);
        Situations.load(config);
        assert Groups.all().size() == 1;
        assert Situations.fixed().isEmpty();
        assert Situations.ruleOf("x", "") == null;

        config = com.google.gson.JsonParser.parseString("""
                {"groups":[null,{},{"id":"a"},{"id":"b","color":"bad!"},
                           {"id":"badrow","color":"#123456","row":"first"},{"id":"ok","color":"#012345"}],
                 "fixed":[7,{},{"id":"badwith","key":"space","with":null},{"id":"jump","key":"space","while":"other","unless":"mod"}],
                 "rules":[null,{"match":"["},{"match":"jump","group":"ok","when":[]}]}
                """).getAsJsonObject();
        Groups.load(config);
        Situations.load(config);
        assert Groups.all().size() == 2;
        assert Groups.color("ok") == 0xff012345;
        assert Groups.groupOf("jump", "").equals("ok");
        assert Groups.groupOf("other", "").equals(Groups.OTHER);
        assert Situations.fixed().size() == 1;
        assert Situations.fixed().getFirst().keys().equals(List.of("space"));
        assert Situations.ruleOf("jump", "").when().isEmpty();

        config.addProperty("rules", "wrong type");
        Groups.load(config);
        Situations.load(config);
        assert Groups.groupOf("jump", "").equals(Groups.OTHER);
        assert Groups.all().size() == 2;
        assert Situations.fixed().size() == 1;
        assert Situations.ruleOf("jump", "") == null;
        Groups.load(null);
        Situations.load(null);
        assert Groups.all().size() == 1 && Situations.fixed().isEmpty();
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        settings();
        contextOverrides();
        fieldDiagnostics();
        malformedConfig();
        options();
        assert KeyboardShape.width(false) < KeyboardShape.width(true);
        Entry base = entry("a", "left", null);
        Entry plus = entry("a", "left", "Alt");
        Entry other = entry("b", null, "Alt");
        assert !base.worksWith("right") && base.worksWith(null) && base.worksWith("left");
        assert other.worksWith("right");
        assert !base.compatible(entry("c", "right", null));
        assert !base.compatible(other);
        List<Entry> variants = List.of(base, plus, other, plus);
        var pairs = new Conflicts(variants).pairs(variants, null);
        Conflicts cache = new Conflicts(variants);
        assert cache.forKey("q", Layer.CTRL, "key.keyboard.left.control", () -> variants).size() == 1;
        assert cache.forKey("q", Layer.CTRL, "key.keyboard.left.control", List::of).size() == 1;
        assert cache.forKey("q", Layer.CTRL, "key.keyboard.right.control", List::of).isEmpty();
        cache.invalidate();
        assert cache.forKey("q", Layer.CTRL, "key.keyboard.left.control", List::of).isEmpty();
        cache.reset(variants);
        assert cache.forKey("q", Layer.CTRL, "key.keyboard.left.control", () -> variants).size() == 1;
        assert pairs.size() == 1 && pairs.getFirst().counts();
        assert pairs.getFirst().a() == plus;
        Entry menu = new Entry(Layer.CTRL, "q", "menu", null, null, "", null, Situations.IN_MENU);
        var separate = List.of(base, menu);
        assert !new Conflicts(separate).pairs(separate, null).getFirst().counts();
        assert !Situations.overlap(Situations.SWITCHED_OFF, Situations.SWITCHED_OFF);
        assert Situations.overlap(Situations.IN_MENU, Situations.WORLD_AND_MENU);
        assert !Situations.overlap(Set.of("passive"), Set.of("passive"));

        Entry ab = sequence("ab", "a", "b", false);
        Entry ba = sequence("ba", "b", "a", true);
        assert !sequence("ordered", "a", "b", true).compatible(ba);
        Conflicts index = new Conflicts(List.of(ab, ba));
        var left = index.pairs(List.of(ab), null).getFirst();
        var right = index.pairs(List.of(ba), null).getFirst();
        assert left.counts() && right.counts() && left.stored().equals(right.stored());
        Entry shorter = base.withChord(new Chord(List.of("ctrl", "q"), false, true));
        Entry longer = other.withChord(new Chord(List.of("ctrl", "alt", "q"), true, false));
        assert shorter.compatible(longer) && longer.compatible(shorter);
        assert !shorter.withChord(new Chord(List.of("ctrl", "q"), true, true)).compatible(longer);
        assert !shorter.withChord(new Chord(List.of("ctrl", "q"), false, false)).compatible(longer);
        assert !shorter.withChord(new Chord(List.of("shift", "q"), false, true)).compatible(longer);
        String ctrl = "key.keyboard.left.control";
        String alt = "key.keyboard.left.alt";
        Chord ctrlQ = new Chord(List.of(ctrl, "q"), false, true);
        Chord altQ = new Chord(List.of(alt, "q"), false, true);
        assert ctrlQ.overlaps(altQ) && altQ.overlaps(ctrlQ);
        assert !ctrlQ.overlaps(new Chord(List.of(ctrl, "w"), false, true));
        assert !ctrlQ.overlaps(new Chord(List.of(alt, "q"), false, false));
        assert ctrlQ.overlaps(new Chord(List.of(alt, "q"), true, true));
        assert new Chord(List.of(ctrl, "q"), true, true).overlaps(altQ);
        Entry ctrlEntry = base.withChord(ctrlQ);
        Entry altEntry = new Entry(Layer.ALT, "q", "alt", null, null, "", null, Situations.IN_WORLD)
                .withChord(altQ);
        var shared = new Conflicts(List.of(ctrlEntry, altEntry));
        assert shared.pairs(List.of(ctrlEntry), null).getFirst().counts();
        assert shared.pairs(List.of(altEntry), null).getFirst().counts();
        Entry ctrlAlt = new Entry(Layer.CTRL, alt, "ctrlAlt", null, null, "", null,
                Situations.IN_WORLD, ctrl).withChord(new Chord(List.of(ctrl, "shift", alt), false, false));
        Entry ctrlShift = new Entry(Layer.CTRL, "shift", "ctrlShift", null, null, "", null,
                Situations.IN_WORLD, ctrl).withChord(new Chord(List.of(ctrl, alt, "shift"), false, false));
        var popup = new Conflicts(List.of(ctrlAlt, ctrlShift));
        assert popup.forKey(alt, Layer.CTRL, "key.keyboard.right.alt", () -> List.of(ctrlAlt)).size() == 1;
        assert popup.forKey(alt, Layer.CTRL, ctrl, () -> List.of(ctrlAlt)).size() == 1;
        Entry single = new Entry(Layer.NORMAL, "a", "single", null, null, "", null, Situations.IN_MENU)
                .withChord(new Chord(List.of("a"), true, true));
        Conflicts cross = new Conflicts(List.of(single, ab));
        assert cross.pairs(List.of(single), null).getFirst().counts();
        assert cross.pairs(List.of(ab), null).getFirst().counts();
    }
}
