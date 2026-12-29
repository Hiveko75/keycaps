package io.github.hiveko.keycaps.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.hiveko.keycaps.model.Entry;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Short texts for the key caps: the key's own label and a caption for the action on it. */
final class Labels {
    /**
     * Words that only make a caption longer ("Toggle Freecam" → "Freecam"). The English ones always apply (many mods
     * have no translation); each language adds its own in its language file: {@code keycaps.strip.prefixes} and
     * {@code keycaps.strip.suffixes}, separated by "|" ("Öffne " / " umschalten").
     */
    private static final List<String> ENGLISH_PREFIXES = List.of("toggle ", "open ", "show ", "switch ", "key ", "keybind ");
    /** The language's own words, read again when the language changes. */
    private record Words(Language language, List<String> prefixes, List<String> suffixes) {}
    private static volatile Words cached = new Words(null, ENGLISH_PREFIXES, List.of());

    private Labels() {}

    /** The letter or short name printed on a key; follows the player's keyboard layout. */
    static String keyLabel(String keyName) {
        String k = "keycaps.cap." + keyName;
        if (Language.getInstance().has(k)) return Component.translatable(k).getString();
        if (keyName.startsWith("keycaps.")) return keyName(keyName).getString();
        InputConstants.Key key = key(keyName);
        if (key == null) return keyName.substring(keyName.lastIndexOf('.') + 1);
        String s = io.github.hiveko.keycaps.Compat.keyDisplayName(key).getString();
        return s.length() <= 4 ? s : s.substring(0, 3) + ".";
    }

    /** The full name of a key, for the hover text. */
    static Component keyName(String keyName) {
        // the mouse wheel and mouse movement are not keys: their names come from Keycaps' language file
        if (keyName.startsWith("keycaps.")) return Component.translatable("keycaps.keyname." + keyName);
        InputConstants.Key key = key(keyName);
        return key == null ? Component.literal(keyName) : io.github.hiveko.keycaps.Compat.keyDisplayName(key);
    }

    /**
     * The game's key for a name, or null when this Minecraft version has no key of that name (the game throws on
     * an unknown "key.keyboard." name instead of returning the unknown key).
     */
    private static InputConstants.Key key(String keyName) {
        try {
            return InputConstants.getKey(keyName);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The caption of an action: its short label from the language file, or a shortened name. */
    static String caption(Entry e) {
        String k = "keycaps.short." + e.id();
        if (Language.getInstance().has(k)) return Component.translatable(k).getString();
        String s = e.name().getString().trim();
        Words labels = loadWords();
        String lower = s.toLowerCase(Locale.ROOT);
        for (String p : labels.prefixes()) {
            if (lower.startsWith(p) && s.length() > p.length()) {
                s = s.substring(p.length());
                break;
            }
        }
        lower = s.toLowerCase(Locale.ROOT);
        for (String x : labels.suffixes()) {
            if (lower.endsWith(x) && s.length() > x.length()) {
                s = s.substring(0, s.length() - x.length());
                break;
            }
        }
        return s;
    }

    private static Words loadWords() {
        Language language = Language.getInstance();
        Words current = cached;
        if (language == current.language()) return current;
        List<String> p = new ArrayList<>(ENGLISH_PREFIXES);
        p.addAll(words(language, "keycaps.strip.prefixes"));
        Words updated = new Words(language, List.copyOf(p), words(language, "keycaps.strip.suffixes"));
        cached = updated;
        return updated;
    }

    /** A "|"-separated list from the language file, in lower case; empty when the language has none. */
    private static List<String> words(Language language, String key) {
        if (!language.has(key)) return List.of();
        List<String> out = new ArrayList<>();
        for (String w : Component.translatable(key).getString().split("\\|")) {
            if (!w.isEmpty()) out.add(w.toLowerCase(Locale.ROOT));
        }
        return out;
    }
}
