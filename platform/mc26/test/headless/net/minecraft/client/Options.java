package net.minecraft.client;

public final class Options {
    public final KeyMapping keyDebugModifier = new KeyMapping("debug", "key.keyboard.f3");
    public final KeyMapping keyDebugOverlay = new KeyMapping("overlay", "key.keyboard.f3");
    public final KeyMapping[] debugKeys = {
        new KeyMapping("debug.detail", "key.keyboard.d"), new KeyMapping("debug.extra", "key.keyboard.f14")
    };
    public final KeyMapping[] keyMappings = {
        keyDebugModifier, keyDebugOverlay, debugKeys[0], debugKeys[1], new KeyMapping("unused", ""),
        new KeyMapping("Open Map", "key.keyboard.q"), new KeyMapping("Toggle Grid", "key.keyboard.q"),
        new KeyMapping("Hold", "key.keyboard.b"), new KeyMapping("Control", "key.keyboard.left.control"),
        new KeyMapping("Left Alt", "key.keyboard.left.alt"), new KeyMapping("Right Alt", "key.keyboard.right.alt"),
        new KeyMapping("Spare", "key.keyboard.f19")
    };
}
