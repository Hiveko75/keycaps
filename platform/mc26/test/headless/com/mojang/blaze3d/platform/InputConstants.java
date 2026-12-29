package com.mojang.blaze3d.platform;

import java.util.Set;
import net.minecraft.network.chat.Component;

public final class InputConstants {
    private InputConstants() {}
    public static final int KEY_LCONTROL = 1, KEY_RCONTROL = 2, KEY_LALT = 3, KEY_RALT = 4;
    public static final int KEY_LSHIFT = 5, KEY_RSHIFT = 6, KEY_ESCAPE = 7;
    public static final int MOUSE_BUTTON_LEFT = 1, MOUSE_BUTTON_RIGHT = 3;
    private static Set<Integer> down = Set.of();

    public static void hold(Integer... codes) { down = Set.of(codes); }
    public static boolean isKeyDown(int code) { return down.contains(code); }
    public static Key getKey(String name) { return new Key(name); }

    public enum Type {
        KEYBOARD, MOUSE;
        public Key getOrCreate(int code) { return new Key("key." + code); }
    }

    public record Key(String getName) {
        public Type getType() { return Type.KEYBOARD; }
        public int getValue() { return 12; }
        public Component getDisplayName() {
            return Component.literal(getName.substring(getName.lastIndexOf('.') + 1));
        }
    }
}
