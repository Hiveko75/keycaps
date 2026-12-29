package io.github.hiveko.keycaps.model;

import java.util.Collections;
import java.util.List;

/** Physical malilib inputs, independent of the display layer and translated labels. */
public record Chord(List<String> keys, boolean ordered, boolean extra) {
    public Chord {
        if (keys.isEmpty()) throw new IllegalArgumentException("Empty hotkey");
        keys = List.copyOf(keys);
    }

    /** Compare combinations on a common trigger, respecting ordered contiguous key sequences. */
    public boolean overlaps(Chord other) {
        if (keys.size() > other.keys.size()) return other.overlaps(this);
        if (!extra && keys.size() < other.keys.size()) return false;
        if (!ordered || !other.ordered) {
            if (other.keys.containsAll(keys)) return true;
            // Both allow extra keys. Ctrl+Q and Alt+Q can fire together on Ctrl+Alt+Q.
            if (!extra || !other.extra) return false;
            if (ordered) return other.keys.contains(keys.getLast());
            if (other.ordered) return keys.contains(other.keys.getLast());
            for (String key : keys) {
                if (Layer.ofModifier(key) == null && other.keys.contains(key)) return true;
            }
            return false;
        }
        return Collections.indexOfSubList(other.keys, keys) >= 0;
    }
}
