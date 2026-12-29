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

    public static void main(String[] args) {
        Entry base = entry("a", "left", null);
        Entry plus = entry("a", "left", "Alt");
        Entry other = entry("b", null, "Alt");
        assert !base.worksWith("right") && base.worksWith(null) && base.worksWith("left");
        assert other.worksWith("right");
        assert !base.compatible(entry("c", "right", null));
        assert !base.compatible(other);
        List<Entry> variants = List.of(base, plus, other, plus);
        var pairs = new Conflicts(variants).pairs(variants, null);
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
        Entry single = new Entry(Layer.NORMAL, "a", "single", null, null, "", null, Situations.IN_MENU)
                .withChord(new Chord(List.of("a"), true, true));
        Conflicts cross = new Conflicts(List.of(single, ab));
        assert cross.pairs(List.of(single), null).getFirst().counts();
        assert cross.pairs(List.of(ab), null).getFirst().counts();
    }
}
