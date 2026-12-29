package net.minecraft.client.gui.screens;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public abstract class Screen {
    protected final Component title;
    protected final Minecraft minecraft = Minecraft.getInstance();
    protected final Font font = new Font();
    public int width, height;
    private final List<Button> buttons = new ArrayList<>();
    protected Screen(Component title) { this.title = title; }
    protected abstract void init();
    public void resize(int w, int h) { width = w; height = h; rebuildWidgets(); }
    protected void rebuildWidgets() { buttons.clear(); init(); }
    protected <T> T addRenderableWidget(T widget) {
        if (widget instanceof Button button) buttons.add(button);
        return widget;
    }
    public Button button(String key) {
        return buttons.stream().filter(b -> b.label().contains(key)).findFirst().orElseThrow();
    }
    public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
        graphics.centeredText(font, title, x, y, 0);
    }
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) { return false; }
    public boolean keyPressed(KeyEvent event) { return false; }
    public boolean mouseScrolled(double x, double y, double dx, double dy) { return false; }
    public abstract void onClose();
}
