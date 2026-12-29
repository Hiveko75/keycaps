package io.github.hiveko.keycaps.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.hiveko.keycaps.Keycaps;

import java.util.function.Consumer;

/** Keep valid sibling sections and entries when a player edits a configuration file. */
final class ConfigRows {
    private ConfigRows() {}

    static void read(JsonObject root, String field, Consumer<JsonObject> accept) {
        if (!root.has(field)) return;
        if (!(root.get(field) instanceof JsonArray rows)) {
            Keycaps.LOGGER.warn("Skipping Keycaps section {} because it must be an array", field);
            return;
        }
        int index = 0;
        for (JsonElement row : rows) {
            try {
                accept.accept(row.getAsJsonObject());
            } catch (RuntimeException invalid) {
                Keycaps.LOGGER.warn("Skipping invalid Keycaps entry {}[{}] ({})", field, index, invalid.getClass().getSimpleName());
            }
            index++;
        }
    }
}
