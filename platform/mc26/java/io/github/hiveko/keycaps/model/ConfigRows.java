package io.github.hiveko.keycaps.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.hiveko.keycaps.Keycaps;

import java.math.BigDecimal;
import java.util.function.Consumer;

/** Keep valid sibling sections and entries when a player edits a configuration file. */
public final class ConfigRows {
    private ConfigRows() {}

    public static void read(String file, JsonObject root, String field, Consumer<JsonObject> accept) {
        if (!root.has(field)) return;
        if (!(root.get(field) instanceof JsonArray rows)) {
            Keycaps.LOGGER.warn("Skipping {} section {} because it must be an array", file, field);
            return;
        }
        int index = 0;
        for (JsonElement row : rows) {
            try {
                accept.accept(row.getAsJsonObject());
            } catch (RuntimeException invalid) {
                Keycaps.LOGGER.warn("Skipping invalid {} entry {}[{}] ({})", file, field, index, reason(invalid));
            }
            index++;
        }
    }

    static String required(JsonObject row, String name) {
        return scalar(row.get(name), name);
    }

    static String optional(JsonObject row, String name, String fallback) {
        return row.has(name) ? required(row, name) : fallback;
    }

    static int optionalInt(JsonObject row, String name, int fallback) {
        if (!row.has(name)) return fallback;
        try {
            String text = required(row, name);
            // JSON numbers can spell an integer as 2.0. Never truncate a fractional row.
            if (row.getAsJsonPrimitive(name).isNumber()) return new BigDecimal(text).intValueExact();
            return Integer.parseInt(text);
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Expected an integer for " + name, invalid);
        }
    }

    static String scalar(JsonElement value, String name) {
        if (value == null) throw new IllegalArgumentException("Missing field " + name);
        if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Expected a single value for " + name);
        return value.getAsString();
    }

    private static String reason(RuntimeException invalid) {
        String message = invalid.getMessage();
        if (message == null || message.isBlank()) return invalid.getClass().getSimpleName();
        // Pattern errors include the expression on later lines. Keep only the explanation.
        String first = message.lines().findFirst().orElse("");
        return first.substring(0, Math.min(first.length(), 180));
    }
}
