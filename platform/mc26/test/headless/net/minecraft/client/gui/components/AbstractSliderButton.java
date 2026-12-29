package net.minecraft.client.gui.components;

import net.minecraft.network.chat.Component;

public abstract class AbstractSliderButton {
    protected double value;
    protected boolean active;
    private Component message;
    protected AbstractSliderButton(int x, int y, int w, int h, Component text, double initial) {
        value = initial;
        message = text;
    }
    protected void setMessage(Component text) { message = text; }
    protected Component label() { return message; }
    protected abstract void updateMessage();
    protected abstract void applyValue();
}
