package io.github.hiveko.keycaps.model;

import io.github.hiveko.keycaps.KeycapsConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Compare physical bindings first and only then combine equivalent action pairs. */
public final class Conflicts {
    public record Pair(Entry a, Entry b, boolean together, boolean marked, String stored) {
        public boolean counts() {
            return together && !marked;
        }
    }

    private final Map<String, List<Entry>> byInput = new HashMap<>();

    public Conflicts(List<Entry> entries) {
        for (Entry e : entries) {
            if (e.chord() == null) continue;
            for (String input : e.chord().keys()) {
                byInput.computeIfAbsent(input, k -> new ArrayList<>()).add(e);
            }
        }
    }

    public List<Pair> pairs(List<Entry> here, String heldSide) {
        Map<String, Pair> matched = new LinkedHashMap<>();
        for (int i = 0; i < here.size(); i++) {
            Entry a = here.get(i);
            for (int j = i + 1; j < here.size(); j++) consider(matched, a, here.get(j));
            if (a.chord() != null) otherLayers(matched, a, heldSide);
        }
        return List.copyOf(matched.values());
    }

    private void otherLayers(Map<String, Pair> matched, Entry a, String heldSide) {
        // A shorter binding accepting extras can end on a different physical key.
        for (String input : a.chord().keys()) {
            for (Entry b : byInput.getOrDefault(input, List.of())) {
                if (!b.key().equals(input)) continue;
                if (b.layer() == a.layer() && (b.key().equals(a.key()) || !b.worksWith(heldSide))) continue;
                consider(matched, a, b);
            }
        }
        // A longer chord can include a without ending on any of its keys.
        if (a.chord().extra()) {
            for (Entry b : byInput.getOrDefault(a.key(), List.of())) {
                if (!a.chord().keys().contains(b.key())) consider(matched, a, b);
            }
        }
    }

    private static void consider(Map<String, Pair> matched, Entry a, Entry b) {
        if (!a.compatible(b)) return;
        Entry anchor = a.id().compareTo(b.id()) < 0 ? a : b;
        String stored = KeycapsConfig.pair(anchor.layer().id, anchor.key(), a.id(), b.id());
        boolean together = !KeycapsConfig.smartConflicts()
                || (Situations.overlap(a.when(), b.when()) && !Collector.madeToShare(a, b));
        Pair previous = matched.get(stored);
        if (previous == null || (!previous.together() && together)) {
            matched.put(stored, new Pair(a, b, together, KeycapsConfig.notConflict(stored), stored));
        }
    }
}
