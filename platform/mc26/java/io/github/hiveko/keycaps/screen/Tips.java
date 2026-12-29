package io.github.hiveko.keycaps.screen;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.hiveko.keycaps.Keycaps;
import io.github.hiveko.keycaps.model.ConfigRows;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tip line under the legend: a modpack's own tips from {@code config/keycaps/tips.json}, with Keycaps' own
 * ("keycaps.tip.1", "keycaps.tip.2", … in the language file: how to use the map) spread evenly among them. Each
 * opening of the map shows the next one.
 * <p>
 * {@code tips.json}: <pre>
 * {
 *   "builtin": true,
 *   "tips": [
 *     {"en_us": "{key:iris.keybind.toggleShaders}: shaders on or off.", "hu_hu": "…"},
 *     {"en_us": "{key:key.crawl|multi.key.crawl}: crawl.", "mods": ["crawl"]}
 *   ]
 * }</pre>
 * A tip's text is taken in the game's language, else in {@code en_us}. {@code {key:<id>}} is the key of an action
 * as the map shows it ("Ctrl + F12"; ids as in the hover text: a key binding's name, {@code <mod>:<hotkey>} for
 * malilib, the ids in situations.json); {@code {key:a|b}} lists the keys of all of them ("Z or Y"). A tip whose
 * action has no key now (unbound, its mod not installed, switched off) is left out, and so is one whose
 * {@code mods} are not all loaded. {@code "builtin": false} leaves out Keycaps' own tips.
 */
final class Tips {
    /** One piece of a tip: plain text, or the keys of an action (drawn brighter). */
    record Part(String text, boolean key) {}

    /** A tip ready to draw, with the keys it is about (lit up on the keyboard while the tip is hovered). */
    record Tip(List<Part> parts, Set<String> keys) {
        String plain() {
            StringBuilder sb = new StringBuilder();
            for (Part p : parts) sb.append(p.text());
            return sb.toString();
        }
    }

    /** The keys of an action as shown ("Ctrl + F12"), and Minecraft's names of every key involved. */
    record Resolved(String name, Set<String> keys) {}

    private static final Pattern KEY = Pattern.compile("\\{key:([^}]+)}");
    /** Moves on with every opening, so each map shows the next tip; starts somewhere random. */
    private static int opened = ThreadLocalRandom.current().nextInt(1 << 16);
    private static final java.util.concurrent.atomic.AtomicBoolean WARNED = new java.util.concurrent.atomic.AtomicBoolean();

    private Tips() {}

    static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("keycaps").resolve("tips.json");
    }

    /** Called once per opened map: where its tip list starts. */
    static int nextStart() {
        return opened++;
    }

    /**
     * The tips that apply now: the modpack's, with Keycaps' own spread evenly among them (so the ones about using
     * the map come up every few openings). {@code resolver} gives an action's keys, or null when it has none now.
     */
    static List<Tip> load(Function<String, Resolved> resolver) {
        List<Tip> out = new ArrayList<>(), own = new ArrayList<>();
        boolean builtin = true;
        JsonObject root = read();
        if (root != null) {
            if (root.has("builtin")) {
                JsonElement setting = root.get("builtin");
                if (setting.isJsonPrimitive()) builtin = setting.getAsBoolean();
                else Keycaps.LOGGER.warn("Invalid builtin setting in tips.json, using built-in tips");
            }
            String lang = language();
            ConfigRows.read("tips.json", root, "tips", row -> {
                if (!modsLoaded(row)) return;
                String value = text(row, lang);
                Tip tip = value == null ? null : parse(value, resolver);
                if (tip != null) out.add(tip);
            });
        }
        if (builtin) {
            for (int i = 1; Language.getInstance().has("keycaps.tip." + i); i++) {
                Tip t = parse(Component.translatable("keycaps.tip." + i).getString(), resolver);
                if (t != null) own.add(t);
            }
        }
        return mix(out, own);
    }

    private static List<Tip> mix(List<Tip> out, List<Tip> own) {
        if (own.isEmpty() || out.isEmpty()) {
            out.addAll(own);
            return out;
        }
        // one of Keycaps' own after every few of the modpack's
        List<Tip> mixed = new ArrayList<>();
        double every = out.size() / (double) own.size();
        int next = 0;
        for (int i = 0; i < out.size(); i++) {
            mixed.add(out.get(i));
            if (next < own.size() && i + 1 >= Math.round((next + 1) * every)) mixed.add(own.get(next++));
        }
        while (next < own.size()) mixed.add(own.get(next++));
        return mixed;
    }

    private static JsonObject read() {
        Path f = file();
        if (!Files.exists(f)) return null;
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            return new Gson().fromJson(r, JsonObject.class);
        } catch (Exception e) {
            warnOnce(e);
            return null;
        }
    }

    private static void warnOnce(Exception e) {
        if (WARNED.getAndSet(true)) return;
        Keycaps.LOGGER.warn("Could not read {}; showing only Keycaps' own tips", file(), e);
    }

    private static String language() {
        try {
            String l = Minecraft.getInstance().getLanguageManager().getSelected();
            return l.toLowerCase(Locale.ROOT);
        } catch (RuntimeException | LinkageError e) {
            return "en_us";
        }
    }

    /** The text in the game's language; a resource pack variant ("en_us-showtext") counts as its language. */
    private static String text(JsonObject o, String lang) {
        int dash = lang.indexOf('-');
        for (String l : new String[]{lang, dash > 0 ? lang.substring(0, dash) : null, "en_us"}) {
            if (l != null && o.has(l) && o.get(l).isJsonPrimitive()) {
                String s = o.get(l).getAsString();
                if (!s.isBlank()) return s;
            }
        }
        return null;
    }

    private static boolean modsLoaded(JsonObject o) {
        if (!o.has("mods")) return true;
        if (!o.get("mods").isJsonArray()) throw new IllegalArgumentException("Expected an array of mod IDs");
        for (JsonElement m : o.getAsJsonArray("mods")) {
            if (!m.isJsonPrimitive() || !m.getAsJsonPrimitive().isString() || m.getAsString().isBlank()) {
                throw new IllegalArgumentException("Expected a non-empty mod ID in mods");
            }
            if (!FabricLoader.getInstance().isModLoaded(m.getAsString())) return false;
        }
        return true;
    }

    /** The tip with its {key:…} filled in, or null when one of them has no key now. */
    static Tip parse(String text, Function<String, Resolved> resolver) {
        List<Part> parts = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        Matcher m = KEY.matcher(text);
        int at = 0;
        while (m.find()) {
            if (m.start() > at) parts.add(new Part(text.substring(at, m.start()), false));
            LinkedHashSet<String> names = new LinkedHashSet<>();
            for (String id : m.group(1).split("\\|")) {
                Resolved r = resolver.apply(id.trim());
                if (r == null) continue;
                names.add(r.name());
                keys.addAll(r.keys());
            }
            if (names.isEmpty()) return null;
            parts.add(new Part(String.join(Component.translatable("keycaps.tip.or").getString(), names), true));
            at = m.end();
        }
        if (at < text.length()) parts.add(new Part(text.substring(at), false));
        return parts.isEmpty() ? null : new Tip(List.copyOf(parts), Set.copyOf(keys));
    }
}
