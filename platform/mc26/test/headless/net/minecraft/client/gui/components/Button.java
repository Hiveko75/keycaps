package net.minecraft.client.gui.components;

import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

public final class Button {
    private Component message;
    private final Consumer<Button> action;
    public boolean active = true;
    private Tooltip tooltip;
    private Button(Component message, Consumer<Button> action) {
        this.message = message;
        this.action = action;
    }
    public static Button builder(Component message, Consumer<Button> action) { return new Button(message, action); }
    public Button bounds(int x, int y, int w, int h) {
        assert w > 0 && h > 0;
        return this;
    }
    public Button tooltip(Tooltip value) { setTooltip(value); return this; }
    public Button build() { return this; }
    public void setMessage(Component value) { message = value; }
    public void setTooltip(Tooltip value) { tooltip = value; }
    public String label() { return message.getString(); }
    public Tooltip hint() { return tooltip; }
    public void press() { if (active) action.accept(this); }
}
