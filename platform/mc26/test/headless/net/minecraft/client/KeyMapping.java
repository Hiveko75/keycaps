package net.minecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public record KeyMapping(String getName, String key) {
    public boolean isUnbound() { return key.isEmpty(); }
    public InputConstants.Key bound() { return InputConstants.getKey(key); }
    public Category getCategory() { return new Category(); }

    public static final class Category {
        public Component label() { return Component.literal("Controls"); }
        public Identifier id() { return Identifier.fromNamespaceAndPath("test", "controls"); }
    }
}
