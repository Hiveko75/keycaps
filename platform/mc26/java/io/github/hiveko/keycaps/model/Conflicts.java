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

    private final Map<String, List<Pair>> cache = new HashMap<>();

    public Conflicts(List<Entry> entries) {
        reset(entries);
    }

    public void invalidate() {
        cache.clear();
    }

    public void reset(List<Entry> entries) {
        invalidate();
        byInput.clear();
        for (Entry e : entries) {
            if (e.chord() == null) continue;
            for (String input : e.chord().keys()) {
                byInput.computeIfAbsent(input, k -> new ArrayList<>()).add(e);
            }
        }
    }

    public List<Pair> forKey(String key, Layer layer, String side, java.util.function.Supplier<List<Entry>> visible) {
        if (side != null && Layer.ofModifier(side) != layer) side = null;
        String id = layer.id + '\n' + key + '\n' + side;
        List<Pair> found = cache.get(id);
        if (found != null) return found;
        List<Pair> result = pairs(visible.get(), side);
        cache.put(id, result);
        return result;
    }

    List<Pair> pairs(List<Entry> here, String heldSide) {
        Map<String, Pair> matched = new LinkedHashMap<>();
        for (int i = 0; i < here.size(); i++) {
            Entry a = here.get(i);
            for (int j = i + 1; j < here.size(); j++) consider(matched, a, here.get(j));
            if (a.chord() != null) otherLayers(matched, a, heldSide);
        }
        return List.copyOf(matched.values());
    }

    private void otherLayers(Map<String, Pair> matched, Entry a, String heldSide) {
        for (String input : a.chord().keys()) {
            for (Entry b : byInput.getOrDefault(input, List.of())) {
                if (b.layer() == a.layer() && b.key().equals(a.key())) continue;
                if (b.layer() == a.layer() && !b.worksWith(heldSide)) continue;
                // Visit the pair once, even when it shares several held keys.
                if (firstCommon(a.chord(), b.chord()).equals(input)) consider(matched, a, b);
            }
        }
    }

    private static String firstCommon(Chord a, Chord b) {
        for (String key : a.keys()) if (b.keys().contains(key)) return key;
        throw new IllegalArgumentException("Unrelated chords in input index");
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
