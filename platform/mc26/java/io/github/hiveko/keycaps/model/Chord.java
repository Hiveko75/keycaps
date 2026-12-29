package io.github.hiveko.keycaps.model;

import java.util.Collections;
import java.util.List;

/** Physical malilib inputs, independent of the display layer and translated labels. */
public record Chord(List<String> keys, boolean ordered, boolean extra) {
    public Chord {
        keys = List.copyOf(keys);
    }

    /** Can one of these two input sequences trigger both bindings? */
    public boolean overlaps(Chord other) {
        if (keys.size() > other.keys.size()) return other.overlaps(this);
        if (!extra && keys.size() < other.keys.size()) return false;
        if (!ordered || !other.ordered) return other.keys.containsAll(keys);
        return Collections.indexOfSubList(other.keys, keys) >= 0;
    }
}
