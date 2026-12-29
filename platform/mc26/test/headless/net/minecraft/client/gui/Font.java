package net.minecraft.client.gui;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

public final class Font {
    public final int lineHeight = 9;
    public int width(Component text) { return width(text.getString()); }
    public int width(String text) { return text.length() * 5; }
    public String plainSubstrByWidth(String text, int width) {
        return text.substring(0, Math.min(text.length(), Math.max(0, width / 5)));
    }
    public List<FormattedCharSequence> split(Component text, int width) {
        return List.of(text.getVisualOrderText());
    }
}
