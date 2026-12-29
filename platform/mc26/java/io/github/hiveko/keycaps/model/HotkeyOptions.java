package io.github.hiveko.keycaps.model;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Malilib is optional. Older settings without combination flags require exact keys. */
final class HotkeyOptions {
    private final Method context;
    private final Method orderSensitive;
    private final Method allowExtra;

    HotkeyOptions(Class<?> type) throws NoSuchMethodException {
        context = type.getMethod("getContext");
        orderSensitive = optional(type, "isOrderSensitive");
        allowExtra = optional(type, "getAllowExtraKeys");
    }

    private static Method optional(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    static String id(String modName, String hotkeyName) {
        return modName.toLowerCase(Locale.ROOT).replace(' ', '_') + ":" + hotkeyName;
    }

    Set<String> situations(Object settings) throws ReflectiveOperationException {
        Object value = context.invoke(settings);
        return switch (value instanceof Enum<?> e ? e.name() : "") {
            case "GUI" -> Situations.IN_MENU;
            case "ANY" -> Situations.WORLD_AND_MENU;
            default -> Situations.IN_WORLD;
        };
    }

    Chord chord(Object settings, List<String> names) throws ReflectiveOperationException {
        return new Chord(names, orderSensitive == null || (boolean) orderSensitive.invoke(settings),
                allowExtra != null && (boolean) allowExtra.invoke(settings));
    }
}
