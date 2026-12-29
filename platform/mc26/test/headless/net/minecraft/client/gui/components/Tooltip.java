package net.minecraft.client.gui.components;

import net.minecraft.network.chat.Component;

public final class Tooltip {
    private final Component label;
    private Tooltip(Component label) { this.label = label; }
    public Component label() { return label; }
    public static Tooltip create(Component label) { return new Tooltip(label); }
}
