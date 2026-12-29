package net.minecraft.client.gui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fStack;

public final class GuiGraphicsExtractor {
    public record Label(String text, int x, int y) {}
    public final List<Label> positions = new ArrayList<>();
    public Label position(String name) {
        return positions.stream().filter(l -> l.text().equals(name)).findFirst().orElseThrow();
    }
    public record KeyPaint(String label, Rect fill, Rect border) {}
    public final List<KeyPaint> keys = new ArrayList<>();
    public record Rect(int x, int y, int w, int h, int color) {}
    public final List<Rect> outlines = new ArrayList<>();
    public final List<Rect> fills = new ArrayList<>();
    public final List<String> labels = new ArrayList<>();
    public List<String> tooltip = List.of();
    public List<Component> tooltipLines = List.of();
    private final Matrix3x2fStack pose = new Matrix3x2fStack(12);
    private int layers;
    public Matrix3x2fStack pose() { return pose; }
    public void nextStratum() { layers++; }
    public int layers() { return layers; }
    public void setComponentTooltipForNextFrame(Font font, List<Component> lines, int x, int y) {
        tooltipLines = List.copyOf(lines);
        tooltip = lines.stream().map(Component::getString).toList();
    }
    public void fill(int x, int y, int endX, int endY, int color) {
        fills.add(new Rect(x, y, endX - x, endY - y, color));
    }
    public void outline(int x, int y, int w, int h, int color) { outlines.add(new Rect(x, y, w, h, color)); }
    public void centeredText(Font font, Component text, int x, int y, int color) { labels.add(text.getString()); }
    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        labels.add(text);
        positions.add(new Label(text, x, y));
        // Key labels are drawn at the translated origin, after the fill and outline.
        if (x == 0 && y == 0 && !outlines.isEmpty() && !fills.isEmpty()) {
            keys.add(new KeyPaint(text, fills.getLast(), outlines.getLast()));
        }
    }
    public void text(Font font, Component text, int x, int y, int color, boolean shadow) { labels.add(text.getString()); }
    public void text(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
        StringBuilder value = new StringBuilder();
        text.accept((i, style, cp) -> { value.appendCodePoint(cp); return true; });
        labels.add(value.toString());
    }
}
