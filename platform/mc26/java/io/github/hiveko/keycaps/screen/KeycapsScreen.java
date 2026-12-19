package io.github.hiveko.keycaps.screen;

import io.github.hiveko.keycaps.Compat;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.hiveko.keycaps.Keycaps;
import io.github.hiveko.keycaps.KeycapsConfig;
import io.github.hiveko.keycaps.model.Collector;
import io.github.hiveko.keycaps.model.Entry;
import io.github.hiveko.keycaps.model.Groups;
import io.github.hiveko.keycaps.model.KeyboardShape;
import io.github.hiveko.keycaps.model.Layer;
import io.github.hiveko.keycaps.model.ModScreens;
import io.github.hiveko.keycaps.model.Situations;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The keyboard map: a tenkeyless keyboard (plus the three mouse buttons) coloured by what each key does,
 * with tabs for the Ctrl, Alt, Shift and F3 layers (no tab selected: keys without a modifier; clicking the
 * selected tab again goes back there, like the colour filter). Holding the real modifier key shows its layer;
 * hovering a key lists everything on it; clicking opens Minecraft's Key Binds screen (or the malilib mod's
 * settings). A key is a conflict when two of its actions can fire at the same time: with the smart check on,
 * only actions that share a situation ({@link Situations}) count; right-click marks pairs as fine.
 */
public class KeycapsScreen extends Screen {
    /** Space left around the window, like Better Advancements; the window fills the rest of the screen. */
    private static final int MARGIN = 30;
    /** Key size limits (GUI pixels per key): below MIN the numeric keypad is left out, above MAX the window shrinks. */
    private static final int MIN_UNIT_NUMPAD = 18, MAX_UNIT = 36;
    private static final int TEXT = 0xFFFFFFFF, TEXT_DIM = 0xFF9AA3AD, TEXT_FAINT = 0xFF6B737C;

    private final Screen parent;
    private List<Entry> entries = List.of();
    /** key name -> layer -> entries */
    private final Map<String, Map<Layer, List<Entry>>> byKey = new HashMap<>();
    private List<KeyboardShape.Cap> caps = List.of();
    private final Set<String> capKeys = new HashSet<>();
    private List<Layer> layers = List.of();
    private Layer selected = Layer.NORMAL;
    private final Map<Layer, Button> tabs = new LinkedHashMap<>();
    private Button shapeButton;

    private int px, py, pw, ph, unit, kbX, kbY, elsewhereY, legendY;
    private String hoveredKey;
    private boolean hoveredElsewhere;
    /** Filters: only one colour group (legend click), or only keys with more than one action. */
    private String filterGroup;
    private boolean conflictsOnly;
    private Button conflictsButton, smartButton;
    /** The right-click list of pairs on one key, or null. */
    private PairsPopup popup;
    private final List<LegendHit> legendHits = new ArrayList<>();
    private String hoveredLegend;
    /** The tip line under the legend ({@link Tips}): where this opening starts, and the arrows' steps since. */
    private List<Tips.Tip> tips = List.of();
    private final int tipStart = Tips.nextStart();
    private int tipOffset, tipY;
    /** Where the last frame drew the tip text and its arrows (-1: not drawn), for hovering and clicks. */
    private int tipX0 = -1, tipX1 = -1, prevX = -1, nextX = -1;
    private boolean tipCut;
    /** The keys of the hovered tip, lit up on the keyboard. */
    private Set<String> tipKeys = Set.of();
    private static final int TIP_LIGHT = 0xFFFFD84A;
    private static final List<String> MODIFIER_KEYS = List.of("key.keyboard.left.control", "key.keyboard.right.control",
            "key.keyboard.left.alt", "key.keyboard.right.alt", "key.keyboard.left.shift", "key.keyboard.right.shift");

    private record LegendHit(int x0, int y0, int x1, int y1, String id) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    public KeycapsScreen(Screen parent) {
        super(Component.translatable("keycaps.title"));
        this.parent = parent;
    }

    // ---------------------------------------------------------------- data and layout

    @Override
    protected void init() {
        Groups.load();
        Situations.load();
        popup = null;
        forgetCached();
        entries = Collector.collect();
        byKey.clear();
        for (Entry e : entries) {
            byKey.computeIfAbsent(e.key(), k -> new HashMap<>())
                    .computeIfAbsent(e.layer(), l -> new ArrayList<>()).add(e);
        }
        tips = Tips.load(this::tipKeysOf);
        Set<Layer> used = new LinkedHashSet<>();
        for (Entry e : entries) used.add(e.layer());
        layers = new ArrayList<>(List.of(Layer.NORMAL, Layer.CTRL, Layer.ALT));
        if (used.contains(Layer.SHIFT)) layers.add(Layer.SHIFT);
        layers.add(Layer.F3);
        // "B +", "Z +": malilib key sequences that start with an ordinary key, by that key's label
        List<Layer> holds = new ArrayList<>();
        for (Layer l : used) if (l.isHold()) holds.add(l);
        holds.sort((a, b) -> Labels.keyLabel(a.holdKey).compareToIgnoreCase(Labels.keyLabel(b.holdKey)));
        layers.addAll(holds);
        if (!layers.contains(selected)) selected = Layer.NORMAL;

        // window: the screen minus a margin (smaller screens: almost all of it)
        pw = width - 2 * MARGIN >= 320 ? width - 2 * MARGIN : width - 8;
        ph = height - 2 * MARGIN >= 220 ? height - 2 * MARGIN : height - 8;

        // keyboard size: with the numeric keypad when its keys stay big enough. Under the keyboard there must be
        // room for the "Elsewhere" line (3 + 11), the legend (19, two rows at most), the tip line (12, with its gaps)
        // and the footer buttons (24); 58 + tipH, so the tip never runs into the buttons on wide, low screens.
        int tipH = tips.isEmpty() ? 0 : 12; // the tip line under the legend
        int below = 58 + tipH;
        int areaW = pw - 12, areaH = ph - 38 - below;
        boolean numpad = unitFor(areaW, areaH, true) >= MIN_UNIT_NUMPAD;
        unit = Math.min(MAX_UNIT, unitFor(areaW, areaH, numpad));
        float kbWidth = KeyboardShape.width(numpad);
        int kbW = Math.round(kbWidth * unit), kbH = Math.round(KeyboardShape.HEIGHT * unit);
        if (unit == MAX_UNIT) {
            // very large screens: the window hugs the keyboard instead of growing further
            pw = Math.min(pw, kbW + 12);
            ph = Math.min(ph, kbH + 38 + below);
            areaH = ph - 38 - below;
        }
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        caps = KeyboardShape.caps(KeycapsConfig.effectiveShape() == KeycapsConfig.Shape.ISO, numpad);
        capKeys.clear();
        for (KeyboardShape.Cap c : caps) capKeys.add(c.key());
        // above the keypad the mouse has its movement frame; without the keypad movement is listed "elsewhere"
        if (capKeys.contains(KeyboardShape.WHEEL)) capKeys.add(KeyboardShape.MOVE);

        // tabs: one per modifier layer; the plain keys are shown when none is selected
        tabs.clear();
        int tabCount = Math.max(1, layers.size() - 1);
        int tabW = Math.min(60, (pw - 12) / tabCount);
        int tx = px + (pw - (tabW * tabCount - 2)) / 2; // the row centred in the window, like the keyboard
        for (Layer l : layers) {
            if (l == Layer.NORMAL) continue;
            Button b = Button.builder(layerLabel(l), btn -> {
                selected = selected == l ? Layer.NORMAL : l;
                updateTabs();
            }).bounds(tx, py + 18, tabW - 2, 16).build();
            tabs.put(l, addRenderableWidget(b));
            tx += tabW;
        }
        updateTabs();

        // keyboard, with the "Elsewhere" line, the legend and the tip under it, centred between the tabs and the footer
        kbX = px + (pw - kbW) / 2;
        kbY = py + 38 + Math.max(0, (areaH - kbH) / 2);
        elsewhereY = kbY + kbH + 3;
        legendY = elsewhereY + 11;
        // the tip line halfway between the legend (two rows at most) and the footer buttons
        int legendBottom = legendY + 19, footerTop = py + ph - 24;
        tipY = legendBottom + Math.max(2, (footerTop - legendBottom - 9) / 2);

        // footer: keyboard shape, Key Binds, conflicts, smart check, caption size, Done
        int by = py + ph - 24;
        int[] fws = footerWidths(pw - 12 - 5 * 4);
        int shapeW = fws[0], keysW = fws[1], conflictsW = fws[2], smartW = fws[3], sizeW = fws[4], doneW = fws[5];
        int fx = px + 6;
        shapeButton = addRenderableWidget(Button.builder(shapeLabel(), b -> {
            KeycapsConfig.Shape next = switch (KeycapsConfig.shape()) {
                case AUTO -> KeycapsConfig.Shape.ANSI;
                case ANSI -> KeycapsConfig.Shape.ISO;
                case ISO -> KeycapsConfig.Shape.AUTO;
            };
            KeycapsConfig.setShape(next);
            rebuildWidgets();
        }).bounds(fx, by, shapeW, 20).build());
        fx += shapeW + 4;
        // own short label (vanilla's "Key Binds..." is very long in some languages), its full title as tooltip
        addRenderableWidget(Button.builder(Component.translatable("keycaps.button.keybinds"),
                b -> openKeyBinds()).bounds(fx, by, keysW, 20)
                .tooltip(Tooltip.create(Component.translatable("controls.keybinds.title"))).build());
        fx += keysW + 4;
        conflictsButton = addRenderableWidget(Button.builder(Component.empty(), b -> {
            conflictsOnly = !conflictsOnly;
            if (conflictsOnly) filterGroup = null;
        }).bounds(fx, by, conflictsW, 20).tooltip(Tooltip.create(Component.translatable("keycaps.tooltip.conflicts"))).build());
        fx += conflictsW + 4;
        smartButton = addRenderableWidget(Button.builder(smartLabel(), b -> {
            KeycapsConfig.setSmartConflicts(!KeycapsConfig.smartConflicts());
            forgetCached();
            b.setMessage(smartLabel());
        }).bounds(fx, by, smartW, 20).tooltip(Tooltip.create(Component.translatable("keycaps.tooltip.smart"))).build());
        fx += smartW + 4;
        addRenderableWidget(new CaptionSizeSlider(fx, by, sizeW, 20));
        fx += sizeW + 4;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(fx, by, doneW, 20).build());
    }

    /**
     * Size of the action names on the keys. The steps are whole screen pixels per font pixel (1 … GUI scale),
     * so the small text stays sharp; shown as a percentage of normal text.
     */
    private final class CaptionSizeSlider extends AbstractSliderButton {
        private final int steps;

        CaptionSizeSlider(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty(), 0);
            steps = Math.max(1, (int) minecraft.getWindow().getGuiScale());
            int n = captionPixels();
            value = steps <= 1 ? 1 : (n - 1) / (double) (steps - 1);
            active = steps > 1;
            updateMessage();
        }

        private int stepOfValue() {
            return steps <= 1 ? 1 : 1 + (int) Math.round(value * (steps - 1));
        }

        @Override
        protected void updateMessage() {
            int percent = Math.round(100f * stepOfValue() / steps);
            setMessage(Component.translatable("keycaps.button.caption", percent));
        }

        @Override
        protected void applyValue() {
            KeycapsConfig.setCaptionSize(Math.round(100f * stepOfValue() / steps));
        }
    }

    /**
     * Widths of the six footer buttons in {@code total} pixels: each gets the width of its longest label (in the
     * game's language) and the rest is shared equally, so no label has to scroll while there is room. When the
     * labels do not fit at all, each gets its share of the room by its label's width.
     */
    private int[] footerWidths(int total) {
        int shape = 0;
        for (KeycapsConfig.Shape s : KeycapsConfig.Shape.values()) {
            if (s == KeycapsConfig.Shape.AUTO) {
                shape = Math.max(shape, labelW(Component.translatable("keycaps.button.shape",
                        Component.translatable("keycaps.shape.auto", shapeName(KeycapsConfig.Shape.ANSI)))));
                shape = Math.max(shape, labelW(Component.translatable("keycaps.button.shape",
                        Component.translatable("keycaps.shape.auto", shapeName(KeycapsConfig.Shape.ISO)))));
            } else {
                shape = Math.max(shape, labelW(Component.translatable("keycaps.button.shape", shapeName(s))));
            }
        }
        int[] need = {
                shape,
                labelW(Component.translatable("keycaps.button.keybinds")),
                labelW(Component.translatable("keycaps.button.conflicts", 99)),
                Math.max(labelW(Component.translatable("keycaps.button.smart", CommonComponents.OPTION_ON)),
                        labelW(Component.translatable("keycaps.button.smart", CommonComponents.OPTION_OFF))),
                labelW(Component.translatable("keycaps.button.caption", 100)),
                labelW(CommonComponents.GUI_DONE)
        };
        int sum = 0;
        for (int n : need) sum += n;
        int[] out = new int[need.length];
        int used = 0;
        for (int i = 0; i < need.length; i++) {
            out[i] = sum <= total ? need[i] + (total - sum) / need.length : need[i] * total / sum;
            used += out[i];
        }
        out[out.length - 1] += total - used; // the rounding rest to Done
        return out;
    }

    /** A footer label's width with the button's own margins and a little air. */
    private int labelW(Component label) {
        return font.width(label) + 12;
    }

    private static int unitFor(int areaW, int areaH, boolean numpad) {
        return (int) Math.max(8, Math.floor(Math.min(areaW / KeyboardShape.width(numpad), areaH / KeyboardShape.HEIGHT)));
    }

    private void updateTabs() {
        for (Map.Entry<Layer, Button> t : tabs.entrySet()) {
            MutableComponent label = layerLabel(t.getKey()).copy();
            boolean on = t.getKey() == selected;
            if (on) label = label.withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE);
            t.getValue().setMessage(label);
            t.getValue().setTooltip(Tooltip.create(on ? Component.translatable("keycaps.tooltip.layer.off") : layerTooltip(t.getKey())));
        }
    }

    /** What a tab shows and that it is clicked: "Ctrl + key combinations. Click to show them, or just hold Ctrl." */
    private Component layerTooltip(Layer l) {
        if (l == Layer.F3) {
            Component key = Compat.keyDisplayName(Compat.debugModifierKey());
            return Component.translatable("keycaps.tooltip.layer.debug", key, key);
        }
        if (l.isHold()) {
            // whose combinations these are: the mods of the actions on this layer ("Litematica")
            Set<String> mods = new LinkedHashSet<>();
            for (Entry e : entries) if (e.layer() == l) mods.add(e.source().getString());
            return Component.translatable("keycaps.tooltip.layer.hold", Labels.keyName(l.holdKey), String.join(", ", mods));
        }
        String name = l == Layer.CTRL ? "Ctrl" : l == Layer.ALT ? "Alt" : "Shift";
        return Component.translatable("keycaps.tooltip.layer.modifier", name, name);
    }

    private static Component smartLabel() {
        return Component.translatable("keycaps.button.smart",
                KeycapsConfig.smartConflicts() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
    }

    private Component shapeLabel() {
        KeycapsConfig.Shape s = KeycapsConfig.shape();
        Component name = s == KeycapsConfig.Shape.AUTO
                ? Component.translatable("keycaps.shape.auto", shapeName(KeycapsConfig.effectiveShape()))
                : shapeName(s);
        return Component.translatable("keycaps.button.shape", name);
    }

    private static Component shapeName(KeycapsConfig.Shape s) {
        return Component.translatable(s == KeycapsConfig.Shape.ISO ? "keycaps.shape.iso" : "keycaps.shape.ansi");
    }

    private Component layerLabel(Layer l) {
        if (l.isHold()) {
            return Component.translatable(l.translationKey, Labels.keyLabel(l.holdKey));
        }
        if (l == Layer.F3) {
            return Component.translatable(l.translationKey, Compat.keyDisplayName(Compat.debugModifierKey()));
        }
        return Component.translatable(l.translationKey);
    }

    /** The layer being shown: the one whose modifier key is held, else the selected tab. */
    private Layer view() {
        pollKeys();
        // the first keys of malilib sequences (B, Z …) are ordinary keys: their layers are only shown from the tabs
        return polledLayer != null ? polledLayer : selected;
    }

    /** The exact Ctrl, Alt or Shift key held now ("key.keyboard.right.alt"), or null (none, or a tab is shown). */
    private String heldSide() {
        pollKeys();
        return polledSide;
    }

    /** When the keys were last asked for (System.nanoTime), the layer their modifier stands for, and the exact key. */
    private long polledAt;
    private Layer polledLayer;
    private String polledSide;
    /** Whether a key makes a conflict on a layer, kept until a click, a key press or another held modifier. */
    private final Map<String, Boolean> conflictCache = new HashMap<>();

    /**
     * Asks the system which modifier keys are held, at most once every two milliseconds: one frame asks for the
     * layer and the held key several times per key drawn, and every question was up to seven calls to the system.
     */
    private void pollKeys() {
        long now = System.nanoTime();
        if (polledAt != 0 && now - polledAt < 2_000_000L) return;
        polledAt = now;
        String sideBefore = polledSide;
        boolean lCtrl = Compat.isKeyDown(InputConstants.KEY_LCONTROL), rCtrl = Compat.isKeyDown(InputConstants.KEY_RCONTROL);
        boolean lAlt = Compat.isKeyDown(InputConstants.KEY_LALT), rAlt = Compat.isKeyDown(InputConstants.KEY_RALT);
        boolean lShift = Compat.isKeyDown(InputConstants.KEY_LSHIFT), rShift = Compat.isKeyDown(InputConstants.KEY_RSHIFT);
        // Right Alt first: as AltGr (Hungarian and other keyboards) Windows also reports Left Control with it
        if (rAlt) polledLayer = Layer.ALT;
        else if (lCtrl || rCtrl) polledLayer = Layer.CTRL;
        else if (lAlt) polledLayer = Layer.ALT;
        else if (layers.contains(Layer.SHIFT) && (lShift || rShift)) polledLayer = Layer.SHIFT;
        else {
            InputConstants.Key dbg = Compat.debugModifierKey();
            polledLayer = dbg.getType() == Compat.KEYBOARD && Compat.isKeyDown(dbg.getValue()) ? Layer.F3 : null;
        }
        polledSide = rAlt ? "key.keyboard.right.alt" // AltGr: see above
                : lCtrl ? "key.keyboard.left.control"
                : rCtrl ? "key.keyboard.right.control"
                : lAlt ? "key.keyboard.left.alt"
                : lShift ? "key.keyboard.left.shift"
                : rShift ? "key.keyboard.right.shift"
                : null;
        if (!java.util.Objects.equals(sideBefore, polledSide)) conflictCache.clear();
    }

    /** After anything that can change bindings, settings or what is held: ask again and work the conflicts out again. */
    private void forgetCached() {
        polledAt = 0;
        conflictCache.clear();
    }

    private List<Entry> on(String key, Layer layer) {
        Map<Layer, List<Entry>> m = byKey.get(key);
        if (m == null) return List.of();
        List<Entry> l = m.get(layer);
        if (l == null) return List.of();
        // holding left or right Ctrl/Alt/Shift: only the actions for that side (or either side)
        String held = heldSide();
        String side = held != null && Layer.ofModifier(held) == layer ? held : null;
        if (side == null) return l;
        List<Entry> out = new ArrayList<>();
        for (Entry e : l) if (e.worksWith(side)) out.add(e);
        return out;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Layer view = view();
        int realMouseX = mouseX, realMouseY = mouseY;
        float cs = captionScale();
        float labelScale = labelScaleFor(cs);

        g.fill(px, py, px + pw, py + ph, 0xD0101318);
        g.outline(px, py, pw, ph, 0xFF3C434C);
        g.centeredText(font, title, width / 2, py + 6, TEXT);

        if (popup != null) {
            // the list covers the keyboard: nothing under it is hovered
            mouseX = -1000;
            mouseY = -1000;
        }
        // a hovered tip lights up its keys (the tip's place is from the last frame)
        boolean overTip = !tips.isEmpty() && tipX0 >= 0 && mouseY >= tipY - 1 && mouseY < tipY + 9
                && mouseX >= tipX0 && mouseX < tipX1;
        tipKeys = overTip ? currentTip().keys() : Set.of();
        hoveredKey = keyAt(mouseX, mouseY);
        java.util.Set<String> drawn = new HashSet<>();
        for (KeyboardShape.Cap c : caps) {
            int x0 = kbX + Math.round(c.x() * unit), y0 = kbY + Math.round(c.y() * unit);
            int x1 = kbX + Math.round((c.x() + c.w()) * unit) - 1, y1 = kbY + Math.round((c.y() + c.h()) * unit) - 1;
            if (KeyboardShape.WHEEL.equals(c.key())) x0 -= 1; // joined to the middle button: one double button
            boolean second = !drawn.add(c.key()); // the lower part of the ISO Enter
            if (second) y0 -= 1;
            int fill = drawCap(g, c, x0, y0, x1, y1, view, c.key().equals(hoveredKey), labelScale, !second);
            if (second) g.fill(x0 + 1, y0 - 1, x1 - 1, y0 + 1, fill); // no line between the two parts: one key
            if (tipKeys.contains(c.key())) {
                g.outline(x0 - 1, y0 - 1, x1 - x0 + 2, y1 - y0 + 2, TIP_LIGHT);
                g.outline(x0, y0, x1 - x0, y1 - y0, TIP_LIGHT);
            }
        }
        drawMouseFrame(g, view, mouseX, mouseY);
        drawElsewhere(g, view, mouseX, mouseY, cs);
        drawLegend(g, view, cs, mouseX, mouseY);
        drawTip(g, mouseX, mouseY);
        updateConflictsButton(view);

        super.extractRenderState(g, mouseX, mouseY, partialTick);

        if (popup != null) {
            popup.extract(g, realMouseX, realMouseY);
        } else if (hoveredKey != null) {
            Compat.tooltip(g, font, keyTooltip(hoveredKey), mouseX, mouseY);
        } else if (hoveredElsewhere) {
            Compat.tooltip(g, font, elsewhereTooltip(), mouseX, mouseY);
        } else if (overTip && tipCut) {
            Compat.tooltip(g, font, wrap(currentTip().plain(), 220), mouseX, mouseY);
        } else if (hoveredLegend != null) {
            Compat.tooltip(g, font, List.of(
                    Component.translatable("keycaps.group." + hoveredLegend).withStyle(ChatFormatting.WHITE),
                    Component.translatable(hoveredLegend.equals(filterGroup) ? "keycaps.tooltip.legend.off" : "keycaps.tooltip.legend")
                            .withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
        }
    }

    /**
     * Mouse movement: a frame around the mouse buttons above the keypad, in the colour of what moving the mouse
     * does on the layer shown (grey when it only looks around), its action written under it. Hovering the frame
     * (not a button) shows its actions like a key's.
     */
    private void drawMouseFrame(GuiGraphicsExtractor g, Layer view, int mouseX, int mouseY) {
        KeyboardShape.Cap first = null, last = null;
        for (KeyboardShape.Cap c : caps) {
            if (c.key().equals("key.mouse.left")) first = c;
            if (c.key().equals("key.mouse.right")) last = c;
        }
        if (first == null || last == null || first.y() > 0) return; // no keypad: movement is listed "elsewhere"
        int m = Math.max(2, unit / 10);
        int x0 = kbX + Math.round(first.x() * unit) - m, y0 = kbY + Math.round(first.y() * unit) - m;
        int x1 = kbX + Math.round((last.x() + last.w()) * unit) - 1 + m, y1 = kbY + Math.round((last.y() + last.h()) * unit) - 1 + m;
        boolean inside = mouseX >= x0 && mouseX < x1 && mouseY >= y0 && mouseY < y1;
        if (inside && hoveredKey == null) hoveredKey = KeyboardShape.MOVE;
        boolean hover = KeyboardShape.MOVE.equals(hoveredKey);

        Entry e = shownEntry(KeyboardShape.MOVE, view);
        boolean active = e != null && !e.when().contains(Situations.OFF);
        boolean conflict = isConflict(KeyboardShape.MOVE, view);
        int color = hover ? 0xFFFFFFFF : tipKeys.contains(KeyboardShape.MOVE) ? TIP_LIGHT : conflict && e != null ? 0xFFE0453A
                : active ? (Groups.color(e.group()) | 0xFF000000) : 0x60FFFFFF;
        int w = active || hover || tipKeys.contains(KeyboardShape.MOVE) ? 2 : 1;
        g.fill(x0, y0, x1, y0 + w, color);
        g.fill(x0, y1 - w, x1, y1, color);
        g.fill(x0, y0, x0 + w, y1, color);
        g.fill(x1 - w, y0, x1, y1, color);
        if (e == null) return;
        // what moving the mouse does, in the gap under the frame
        String caption = Labels.keyLabel(KeyboardShape.MOVE) + ": "
                + captionFor(e, view);
        float fs = functionScale();
        int maxW = (int) ((x1 - x0) / fs);
        Compat.push(g);
        Compat.translate(g, x0 + 1, y1 + 2);
        Compat.scale(g, fs);
        g.text(font, ellipsize(caption, maxW), 0, 0, active ? TEXT_DIM : TEXT_FAINT, false);
        Compat.pop(g);
    }

    /** The key's own label is drawn a little smaller: one screen pixel less per font pixel than the GUI scale. */
    private float captionScale() {
        int s = (int) minecraft.getWindow().getGuiScale();
        return s >= 2 ? (s - 1f) / s : 1f;
    }

    /** Screen pixels per font pixel for the action names, from the caption size setting (50% by default). */
    private int captionPixels() {
        int s = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        int n = (int) Math.floor(s * KeycapsConfig.captionSize() / 100.0 + 0.05);
        return Math.max(1, Math.min(s, n));
    }

    /** Scale of the action names on the keys (whole screen pixels per font pixel, so the text stays sharp). */
    private float functionScale() {
        return captionPixels() / (float) Math.max(1, minecraft.getWindow().getGuiScale());
    }

    /** True when the mouse is over any rectangle of this key (the ISO Enter has two). */
    /** The key drawn under this point, or null; where two keys touch, the one drawn later. One pass over the keys. */
    private String keyAt(int mouseX, int mouseY) {
        String found = null;
        for (KeyboardShape.Cap c : caps) {
            int x0 = kbX + Math.round(c.x() * unit), y0 = kbY + Math.round(c.y() * unit);
            int x1 = kbX + Math.round((c.x() + c.w()) * unit) - 1, y1 = kbY + Math.round((c.y() + c.h()) * unit) - 1;
            if (KeyboardShape.WHEEL.equals(c.key())) x0 -= 1;
            if (mouseX >= x0 && mouseX < x1 && mouseY >= y0 - 1 && mouseY < y1) found = c.key();
        }
        return found;
    }

    /**
     * One size for every key's label: the usual one, or smaller when a label would not fit its key (the mouse
     * wheel's "Wheel" on one key width), the same for all keys.
     */
    private float labelScaleFor(float cs) {
        float s = cs;
        for (KeyboardShape.Cap c : caps) {
            int w = Math.round((c.x() + c.w()) * unit) - Math.round(c.x() * unit) - 1 - 3;
            int text = font.width(Labels.keyLabel(c.key()));
            if (text > 0 && w > 0) s = Math.min(s, w / (float) text);
        }
        return Math.max(cs * 0.6f, s);
    }

    /** Draws one rectangle of a key and returns its fill colour; {@code text}: false for the ISO Enter's lower part. */
    private int drawCap(GuiGraphicsExtractor g, KeyboardShape.Cap c, int x0, int y0, int x1, int y1, Layer view, boolean hover, float cs, boolean text) {
        List<Entry> all = on(c.key(), view);
        boolean conflict = isConflict(c.key(), view);
        List<Entry> here = conflictsOnly && !conflict ? List.of() : filtered(all);
        boolean heldModifier = isViewModifier(c.key(), view);
        if (heldModifier && all.isEmpty() && !conflictsOnly) {
            // the modifier of the layer shown (Alt on Alt +): its own actions stay on it
            all = on(c.key(), Layer.NORMAL);
            here = filtered(all);
        }

        String caption = null;
        int fill, textColor = TEXT;
        boolean lit = !here.isEmpty();
        if (filterGroup != null && !conflictsOnly) {
            // one colour group chosen: all its keys, also from the other layers; switched-off ones dark
            List<Entry> mine = groupEntries(c.key(), view);
            Entry first = firstActive(mine);
            lit = first != null;
            if (first == null && !mine.isEmpty()) first = mine.get(0);
            if (first != null) {
                caption = captionFor(first, view);
                if (distinctIds(mine) > 1) caption = caption + " +" + (distinctIds(mine) - 1);
            }
            if (lit) {
                fill = (Groups.color(first.group()) & 0x00FFFFFF) | 0xD8000000;
            } else if (first != null) {
                fill = 0xA0262B31;
                textColor = TEXT_DIM;
            } else {
                fill = 0x80181C21;
                textColor = TEXT_FAINT;
            }
        } else if (!here.isEmpty() && firstActive(here) == null) {
            // bound, but every action on it is switched off now
            fill = 0xA0262B31;
            textColor = TEXT_DIM;
            lit = false;
            caption = captionFor(here.get(0), view);
            if (distinctIds(all) > 1) caption = caption + " +" + (distinctIds(all) - 1);
        } else if (!here.isEmpty()) {
            // the first action that is not switched off gives the colour and the caption, as in shownEntry
            Entry active = firstActive(here);
            fill = (Groups.color(active.group()) & 0x00FFFFFF) | 0xD8000000;
            caption = captionFor(active, view);
            if (distinctIds(all) > 1) caption = caption + " +" + (distinctIds(all) - 1);
        } else if (!conflictsOnly && view == Layer.NORMAL && hasOtherLayers(c.key())) {
            fill = 0xA0262B31;
            textColor = TEXT_DIM;
            Entry first = firstOtherLayer(c.key());
            caption = captionFor(first, view);
        } else {
            fill = 0x80181C21;
            textColor = TEXT_FAINT;
        }
        if (heldModifier) fill = 0xE05A4A14;

        g.fill(x0, y0, x1, y1, fill);
        int border = hover ? 0xFFFFFFFF : conflict && !here.isEmpty() ? 0xFFE0453A : heldModifier ? 0xFFE8C34A : 0x50000000;
        g.outline(x0, y0, x1 - x0, y1 - y0, border);
        if (!text) return fill;

        // key label, top left
        int innerPx = x1 - x0 - 3;
        Compat.push(g);
        Compat.translate(g, x0 + 2, y0 + 2);
        Compat.scale(g, cs);
        String label = font.plainSubstrByWidth(Labels.keyLabel(c.key()), (int) (innerPx / cs));
        g.text(font, label, 0, 0, lit ? 0xFFFFFFFF : TEXT_DIM, false);
        Compat.pop(g);
        // action name under it, in smaller text (caption size setting), as many lines as fit (at most 3)
        if (caption != null) {
            float fs = functionScale();
            float labelH = (font.lineHeight - 1) * cs + 1;
            int innerW = (int) (innerPx / fs);
            float lineH = font.lineHeight * fs;
            int maxLines = Math.max(1, Math.min(3, (int) ((y1 - y0 - 3 - labelH) / lineH)));
            List<FormattedCharSequence> lines = font.split(Component.literal(caption), innerW);
            int n = Math.min(lines.size(), maxLines);
            Compat.push(g);
            Compat.translate(g, x0 + 2, y0 + 2 + labelH);
            Compat.scale(g, fs);
            for (int i = 0; i < n; i++) {
                FormattedCharSequence line = lines.get(i);
                if (i == n - 1 && lines.size() > n) {
                    line = Component.literal(ellipsize(lastLineText(caption, lines, i), innerW)).getVisualOrderText();
                }
                g.text(font, line, 0, font.lineHeight * i, textColor, false);
            }
            Compat.pop(g);
        }
        return fill;
    }

    private String lastLineText(String caption, List<FormattedCharSequence> lines, int index) {
        // rebuild the plain text of lines index.. and cut it with an ellipsis
        StringBuilder sb = new StringBuilder();
        for (int i = index; i < lines.size(); i++) {
            lines.get(i).accept((pos, style, cp) -> {
                sb.appendCodePoint(cp);
                return true;
            });
            if (i < lines.size() - 1) sb.append(' ');
        }
        return sb.toString();
    }

    private String ellipsize(String s, int maxWidth) {
        if (font.width(s) <= maxWidth) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxWidth - font.width("…"))) + "…";
    }

    /** Two different actions on one key in one layer, and whether they count as a conflict. */
    private record Pair(Entry a, Entry b, boolean together, boolean marked, String stored) {
        boolean counts() {
            return together && !marked;
        }
    }

    /**
     * Every pair of different actions on this key in this layer. "together": they can fire at the same time
     * (always, with the smart check off); "marked": right-clicked as not a conflict.
     */
    private List<Pair> pairs(String key, Layer layer) {
        Map<String, Entry> byId = new LinkedHashMap<>();
        for (Entry e : on(key, layer)) byId.putIfAbsent(e.id(), e);
        List<Entry> list = new ArrayList<>(byId.values());
        List<Pair> out = new ArrayList<>();
        boolean smart = KeycapsConfig.smartConflicts();
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                Entry a = list.get(i), b = list.get(j);
                if (a.side() != null && b.side() != null && !a.side().equals(b.side())) continue; // left vs right
                // different combinations (Ctrl + Q and Ctrl + Alt + Q) never fire together
                if (!java.util.Objects.equals(a.also(), b.also())) continue;
                String stored = KeycapsConfig.pair(layer.id, key, a.id(), b.id());
                boolean together = !smart || (Situations.overlap(a.when(), b.when()) && !Collector.madeToShare(a, b));
                out.add(new Pair(a, b, together, KeycapsConfig.notConflict(stored), stored));
            }
        }
        return out;
    }

    private boolean isConflict(String key, Layer layer) {
        pollKeys(); // empties the kept answers when another modifier is held
        String cacheKey = layer.id + '\n' + key;
        Boolean known = conflictCache.get(cacheKey);
        if (known != null) return known;
        boolean conflict = conflictNow(key, layer);
        conflictCache.put(cacheKey, conflict);
        return conflict;
    }

    private boolean conflictNow(String key, Layer layer) {
        if (distinctIds(on(key, layer)) < 2) return false;
        for (Pair p : pairs(key, layer)) if (p.counts()) return true;
        return false;
    }

    /** The actions on this key and layer that are part of a conflict (red in the hover text). */
    private Set<String> clashingIds(String key, Layer layer) {
        Set<String> out = new HashSet<>();
        if (distinctIds(on(key, layer)) < 2) return out;
        for (Pair p : pairs(key, layer)) {
            if (!p.counts()) continue;
            out.add(p.a().id());
            out.add(p.b().id());
        }
        return out;
    }

    private static int distinctIds(List<Entry> list) {
        Set<String> ids = new HashSet<>();
        for (Entry e : list) ids.add(e.id());
        return ids.size();
    }

    /** The action the key shows (its caption): first in the layer shown, else the grey one from another layer. */
    private Entry shownEntry(String key, Layer view) {
        if (filterGroup != null && !conflictsOnly) {
            List<Entry> mine = groupEntries(key, view);
            Entry first = firstActive(mine);
            return first != null ? first : mine.isEmpty() ? null : mine.get(0);
        }
        List<Entry> all = on(key, view);
        List<Entry> here = conflictsOnly && !isConflict(key, view) ? List.of() : filtered(all);
        if (!here.isEmpty()) {
            // an action that is switched off gives the caption only when nothing else is on the key
            Entry active = firstActive(here);
            return active != null ? active : here.get(0);
        }
        if (!conflictsOnly && view == Layer.NORMAL) return firstOtherLayer(key);
        return null;
    }

    /** The entries the colour filter lets through (all of them without a filter). */
    private List<Entry> filtered(List<Entry> list) {
        if (filterGroup == null || list.isEmpty()) return list;
        List<Entry> out = new ArrayList<>();
        for (Entry e : list) if (e.group().equals(filterGroup)) out.add(e);
        return out;
    }

    /**
     * The chosen colour group's actions on this key: those of the layer shown, and on the plain layer also those
     * of the other layers (so a Ctrl + or B + key of the group lights up too).
     */
    private List<Entry> groupEntries(String key, Layer view) {
        List<Entry> out = new ArrayList<>(filtered(on(key, view)));
        if (view != Layer.NORMAL && isViewModifier(key, view)) out.addAll(filtered(on(key, Layer.NORMAL)));
        if (view == Layer.NORMAL) {
            for (Layer l : layers) {
                if (l == Layer.NORMAL || hidden(l, view)) continue;
                out.addAll(filtered(on(key, l)));
            }
        }
        return out;
    }

    /**
     * True for the key that is the modifier of the layer shown: Alt (the held side, or either) on Alt +, the
     * debug key on F3 +, B on B +.
     */
    private boolean isViewModifier(String key, Layer view) {
        if (view == Layer.NORMAL) return false;
        String held = heldSide();
        return (Layer.ofModifier(key) == view && (held == null || key.equals(held)))
                || (view == Layer.F3 && key.equals(Compat.debugModifierKey().getName()))
                || (view.isHold() && key.equals(view.holdKey));
    }

    /** The first action that is not switched off (its option is on), or null. */
    private static Entry firstActive(List<Entry> list) {
        for (Entry e : list) if (!e.when().contains(Situations.OFF)) return e;
        return null;
    }

    /** With Smart on, the debug combinations (F3 +) only show while the F3 + layer is shown. */
    private static boolean hidden(Layer l, Layer view) {
        return l == Layer.F3 && view != Layer.F3 && KeycapsConfig.smartConflicts();
    }

    private boolean hasOtherLayers(String key) {
        return firstOtherLayer(key) != null;
    }

    /** The first action on this key in another layer (that the colour filter lets through), or null. */
    private Entry firstOtherLayer(String key) {
        for (Layer l : layers) {
            if (l == Layer.NORMAL || hidden(l, Layer.NORMAL)) continue;
            List<Entry> e = filtered(on(key, l));
            if (!e.isEmpty()) return e.get(0);
        }
        return null;
    }

    /** "Conflicts: N" for the layer shown; highlighted while only conflicts are shown. */
    private void updateConflictsButton(Layer view) {
        if (conflictsButton == null) return;
        int n = 0;
        for (String key : byKey.keySet()) if (isConflict(key, view)) n++;
        MutableComponent label = Component.translatable("keycaps.button.conflicts", n);
        if (conflictsOnly) label = label.withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE);
        conflictsButton.setMessage(label);
        conflictsButton.active = n > 0 || conflictsOnly;
    }

    /**
     * The right-hand modifier an action needs, when only that one works: "AltGr" (its own name on the keyboard),
     * else "R. Alt" / "R. Ctrl" / "R. Shift". Null for the left key or either side (shown as just "Alt").
     */
    private static String rightSide(Entry e) {
        if (e.side() == null || !e.side().contains(".right.")) return null;
        String right = Labels.keyLabel(e.side());
        String left = Labels.keyLabel(e.side().replace(".right.", ".left."));
        return right.equals(left) ? Component.translatable("keycaps.side.right", right).getString() : right;
    }

    /** "Alt:" before an action of another layer, "R. Alt:" / "AltGr:" when only the right key works. */
    private String shortFor(Entry e) {
        String right = rightSide(e);
        return right != null ? right + ":" : shortLayer(e.layer());
    }

    /**
     * An action's caption on a key: with "Alt:" when it is from another layer, and with "R. Alt:" / "AltGr:"
     * when only the right key works and that side is not the one held.
     */
    private String captionFor(Entry e, Layer view) {
        String also = e.also() != null ? e.also() : null;
        if (e.layer() != view) {
            String s = shortFor(e);
            if (also != null) s = s.substring(0, s.length() - 1) + "+" + also + ":"; // "Ctrl+Alt:"
            return s + " " + Labels.caption(e);
        }
        String right = rightSide(e);
        String before = right != null && heldSide() == null ? right : null;
        if (also != null) before = (before != null ? before + "+" : "+") + also;
        return before != null ? before + ": " + Labels.caption(e) : Labels.caption(e);
    }

    /** "Alt + " before an action in the hover text, "R. Alt + " / "AltGr + " when only the right key works. */
    private Component prefixFor(Entry e, Layer l) {
        String right = rightSide(e);
        Component base = right != null ? Component.literal(right + " + ") : prefix(l);
        return e.also() == null ? base : Component.empty().append(base).append(e.also() + " + ");
    }

    private String shortLayer(Layer l) {
        if (l == Layer.CTRL) return "Ctrl:";
        if (l == Layer.ALT) return "Alt:";
        if (l == Layer.SHIFT) return "Shift:";
        if (l == Layer.F3) return Compat.keyDisplayName(Compat.debugModifierKey()).getString() + ":";
        if (l.isHold()) return Labels.keyLabel(l.holdKey) + ":";
        return "";
    }

    /** One line under the keyboard for actions on keys it doesn't show (numpad, extra mouse buttons, F13+). */
    private void drawElsewhere(GuiGraphicsExtractor g, Layer view, int mouseX, int mouseY, float cs) {
        hoveredElsewhere = false;
        List<String> items = new ArrayList<>();
        for (Map.Entry<String, Map<Layer, List<Entry>>> k : byKey.entrySet()) {
            if (capKeys.contains(k.getKey())) continue;
            List<Entry> l = k.getValue().get(view);
            if (l == null || (conflictsOnly && !isConflict(k.getKey(), view))) continue;
            l = filtered(l);
            if (l.isEmpty()) continue;
            items.add(Labels.keyName(k.getKey()).getString() + ": " + Labels.caption(l.get(0)));
        }
        if (items.isEmpty()) return;
        items.sort(String::compareTo);
        String text = Component.translatable("keycaps.elsewhere").getString() + " " + String.join(" · ", items);
        int maxW = pw - 12;
        g.text(font, ellipsize(text, maxW), px + 6, elsewhereY, TEXT_DIM, false);
        hoveredElsewhere = mouseY >= elsewhereY - 1 && mouseY < elsewhereY + font.lineHeight && mouseX >= px + 6 && mouseX < px + 6 + maxW;
    }

    private List<Component> elsewhereTooltip() {
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("keycaps.elsewhere.title").withStyle(ChatFormatting.WHITE));
        Map<String, Map<Layer, List<Entry>>> sorted = new LinkedHashMap<>();
        byKey.entrySet().stream().filter(e -> !capKeys.contains(e.getKey()))
                .sorted(Map.Entry.comparingByKey()).forEach(e -> sorted.put(e.getKey(), e.getValue()));
        for (Map.Entry<String, Map<Layer, List<Entry>>> k : sorted.entrySet()) {
            for (Layer l : layers) {
                if (hidden(l, view()) || (view() != Layer.NORMAL && l != view())) continue;
                for (Entry e : k.getValue().getOrDefault(l, List.of())) {
                    out.add(Component.empty().append(prefixFor(e, l)).append(Labels.keyName(k.getKey())).append(": ")
                            .append(e.name()).append(Component.literal("  " + e.source().getString()).withStyle(ChatFormatting.DARK_GRAY)));
                }
            }
        }
        return out;
    }

    /**
     * The colour groups on the keys of this layer, in two centred rows: the general groups, then the mods
     * with their own colour (Litematica, Tweakeroo, MiniHUD, Axiom; "row": 2 in groups.json). Clicking one
     * shows only its keys; clicking the chosen one again shows all keys.
     */
    private void drawLegend(GuiGraphicsExtractor g, Layer view, float cs, int mouseX, int mouseY) {
        legendHits.clear();
        hoveredLegend = null;
        List<Groups.Group> row1 = new ArrayList<>(), row2 = new ArrayList<>();
        for (Groups.Group gr : Groups.all()) {
            boolean present = gr.id().equals(filterGroup);
            search:
            for (Map<Layer, List<Entry>> m : byKey.values()) {
                if (present) break;
                for (Entry e : m.getOrDefault(view, List.of())) {
                    if (e.group().equals(gr.id())) {
                        present = true;
                        break search;
                    }
                }
            }
            if (present) (gr.row() >= 2 ? row2 : row1).add(gr);
        }
        if (row1.isEmpty()) {
            row1 = row2;
            row2 = List.of();
        }
        drawLegendRow(g, row1, legendY, cs, mouseX, mouseY);
        drawLegendRow(g, row2, legendY + 10, cs, mouseX, mouseY);
    }

    private void drawLegendRow(GuiGraphicsExtractor g, List<Groups.Group> row, int y, float cs, int mouseX, int mouseY) {
        if (row.isEmpty()) return;
        int maxW = pw - 12;
        int[] widths = new int[row.size()];
        int total = 0;
        for (int i = 0; i < row.size(); i++) {
            widths[i] = 8 + (int) Math.ceil(font.width(Component.translatable("keycaps.group." + row.get(i).id())) * cs);
            total += widths[i];
        }
        // gap between items: 8 when it fits, less on a narrow window
        int gap = row.size() > 1 ? Math.max(2, Math.min(8, (maxW - total) / (row.size() - 1))) : 0;
        int rowW = total + gap * (row.size() - 1);
        int x = px + 6 + Math.max(0, (maxW - rowW) / 2);
        for (int i = 0; i < row.size(); i++) {
            if (x + widths[i] > px + pw - 6) break; // a very narrow window: the rest does not fit
            String id = row.get(i).id();
            Component name = Component.translatable("keycaps.group." + id);
            boolean chosen = id.equals(filterGroup);
            boolean faded = filterGroup != null && !chosen;
            LegendHit hit = new LegendHit(x - 1, y - 1, x + widths[i] + 1, y + 9, id);
            legendHits.add(hit);
            // hovered: underlined and bright like a link, so it reads as something to click
            boolean hovered = hit.contains(mouseX, mouseY);
            if (hovered) hoveredLegend = id;
            int color = Groups.color(id);
            g.fill(x, y + 1, x + 6, y + 7, faded && !hovered ? (color & 0x00FFFFFF) | 0x60000000 : color);
            if (chosen || hovered) g.outline(x - 1, y, 8, 8, chosen ? 0xFFFFFFFF : 0xB0FFFFFF);
            Compat.push(g);
            Compat.translate(g, x + 8, y + 1);
            Compat.scale(g, cs);
            g.text(font, chosen || hovered ? name.copy().withStyle(ChatFormatting.UNDERLINE) : name, 0, 0,
                    chosen || hovered ? TEXT : faded ? TEXT_FAINT : TEXT_DIM, false);
            Compat.pop(g);
            x += widths[i] + gap;
        }
    }

    private Tips.Tip currentTip() {
        return tips.get(Math.floorMod(tipStart + tipOffset, tips.size()));
    }

    /**
     * One line under the legend: "Tip: …" with the keys in white, ◀ ▶ around it when there are more tips. Hovering
     * it lights up its keys (yellow frames); clicking it or ▶ shows the next tip, ◀ the one before.
     */
    private void drawTip(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        tipX0 = tipX1 = prevX = nextX = -1;
        tipCut = false;
        if (tips.isEmpty()) return;
        Tips.Tip tip = currentTip();
        boolean arrows = tips.size() > 1;
        String label = Component.translatable("keycaps.tip.label").getString() + " ";
        int arrowW = Math.max(font.width("◀"), font.width("▶"));
        int maxW = pw - 12 - (arrows ? 2 * (arrowW + 6) : 0);
        int textW = font.width(label);
        for (Tips.Part p : tip.parts()) textW += font.width(p.text());
        int lineW = Math.min(maxW, textW);
        int x = px + 6 + (pw - 12 - lineW) / 2;
        tipX0 = x;
        tipX1 = x + lineW;
        boolean over = popup == null && mouseY >= tipY - 1 && mouseY < tipY + 9 && mouseX >= tipX0 && mouseX < tipX1;
        g.text(font, label, x, tipY, 0xFFE8C34A, false);
        x += font.width(label);
        for (Tips.Part p : tip.parts()) {
            int color = p.key() ? (over ? TIP_LIGHT : TEXT) : (over ? 0xFFC8CED5 : TEXT_DIM);
            int w = font.width(p.text());
            if (x + w > tipX1) {
                // too long for the window: cut, the whole tip shows when hovered
                g.text(font, ellipsize(p.text(), Math.max(0, tipX1 - x)), x, tipY, color, false);
                tipCut = true;
                break;
            }
            g.text(font, p.text(), x, tipY, color, false);
            x += w;
        }
        if (!arrows) return;
        prevX = tipX0 - 6 - arrowW;
        nextX = tipX1 + 6;
        g.text(font, "◀", prevX, tipY, overArrow(prevX, arrowW, mouseX, mouseY) ? TEXT : TEXT_DIM, false);
        g.text(font, "▶", nextX, tipY, overArrow(nextX, arrowW, mouseX, mouseY) ? TEXT : TEXT_DIM, false);
    }

    private boolean overArrow(int x, int w, double mouseX, double mouseY) {
        return popup == null && x >= 0 && mouseX >= x - 3 && mouseX < x + w + 3 && mouseY >= tipY - 2 && mouseY < tipY + 10;
    }

    /** A tip's {key:<id>}: the action's keys as shown ("Ctrl + F12"), or null when it has none now. */
    private Tips.Resolved tipKeysOf(String id) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        Set<String> keys = new HashSet<>();
        for (Entry e : entries) {
            if (!e.id().equals(id) || e.when().contains(Situations.OFF)) continue;
            names.add(Component.empty().append(prefixFor(e, e.layer())).append(Labels.keyName(e.key())).getString());
            keys.add(e.key());
            keys.addAll(modifierKeysOf(e));
        }
        return names.isEmpty() ? null : new Tips.Resolved(String.join(Component.translatable("keycaps.tip.or").getString(), names), keys);
    }

    /** The keys held for an action besides its own key: its layer's modifier (or the side it needs) and "also". */
    private static Set<String> modifierKeysOf(Entry e) {
        Set<String> out = new HashSet<>();
        Layer l = e.layer();
        if (l == Layer.CTRL || l == Layer.ALT || l == Layer.SHIFT) {
            if (e.side() != null) out.add(e.side());
            else for (String m : MODIFIER_KEYS) if (Layer.ofModifier(m) == l) out.add(m);
        } else if (l == Layer.F3) {
            out.add(Compat.debugModifierKey().getName());
        } else if (l.isHold()) {
            out.add(l.holdKey);
        }
        if (e.also() != null) {
            for (String part : e.also().split(" \\+ ")) {
                for (String m : MODIFIER_KEYS) {
                    if (Compat.keyDisplayName(InputConstants.getKey(m)).getString().equals(part.trim())) out.add(m);
                }
            }
        }
        return out;
    }

    /** Plain text in lines of at most {@code width} pixels, for a tooltip. */
    private List<Component> wrap(String text, int width) {
        List<Component> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && font.width(next) > width) {
                out.add(Component.literal(line.toString()));
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(next);
            }
        }
        if (!line.isEmpty()) out.add(Component.literal(line.toString()));
        return out;
    }

    private Component prefix(Layer l) {
        return l == Layer.NORMAL ? Component.empty() : Component.empty().append(layerLabel(l)).append(" ");
    }

    /**
     * The key's actions with their source ("Pick Block  Litematica"), conflicts in red. With the smart check
     * off it also says when an action works, its notes and the click hints; with it on, only the actions.
     */
    private List<Component> keyTooltip(String key) {
        boolean full = !KeycapsConfig.smartConflicts();
        List<Component> out = new ArrayList<>();
        out.add(Labels.keyName(key).copy().withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
        boolean any = false;
        Layer shown = view();
        for (Layer l : layers) {
            // a modifier layer shown (its tab, or the key held): only that layer's actions
            if (hidden(l, shown) || (shown != Layer.NORMAL && l != shown
                    && !(l == Layer.NORMAL && isViewModifier(key, shown)))) continue;
            List<Entry> list = on(key, l);
            Set<String> clash = clashingIds(key, l);
            for (Entry e : list) {
                if (filterGroup != null && !e.group().equals(filterGroup)) continue;
                any = true;
                MutableComponent line = Component.empty().append(prefixFor(e, l)).append(e.name().copy());
                line = line.withStyle(clash.contains(e.id()) ? ChatFormatting.RED
                        : e.when().contains(Situations.OFF) ? ChatFormatting.GRAY : ChatFormatting.WHITE);
                line.append(Component.literal("  " + e.source().getString()).withStyle(ChatFormatting.DARK_GRAY));
                // the 10-second hold is part of how the key works: shown with Smart on too
                Component when = full || e.when().contains("hold_10s") ? whenText(e) : null;
                if (when != null) line.append(Component.literal(" · ").append(when).withStyle(ChatFormatting.DARK_GRAY));
                out.add(line);
                if (full && e.note() != null) out.add(Component.literal("   ").append(e.note()).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            }
        }
        if (!any) out.add(Component.translatable("keycaps.tooltip.nothing").withStyle(ChatFormatting.GRAY));
        if (!full) return out;
        Layer view = view();
        String mod = ModScreens.modOf(shownEntry(key, view));
        out.add((mod != null ? Component.translatable("keycaps.tooltip.click.mod", ModScreens.modName(mod))
                : Component.translatable("keycaps.tooltip.click")).withStyle(ChatFormatting.DARK_GRAY));
        if (distinctIds(on(key, view)) > 1) {
            out.add(Component.translatable("keycaps.tooltip.rightclick").withStyle(ChatFormatting.DARK_GRAY));
        }
        return out;
    }

    /** When the action works, unless it is just "in the world" (most actions): "in menus", "in chat", … */
    private static Component whenText(Entry e) {
        if (e.when().equals(Situations.IN_WORLD)) return null;
        MutableComponent out = Component.empty();
        boolean first = true;
        for (String s : e.when()) {
            if (!first) out.append(", ");
            first = false;
            String k = "keycaps.when." + s;
            out.append(net.minecraft.locale.Language.getInstance().has(k) ? Component.translatable(k) : Component.literal(s));
        }
        return out;
    }

    // ---------------------------------------------------------------- right-click: pairs that are fine

    /**
     * The pairs of actions on one key, each with a box to tick when the pair is not a conflict. Pairs the
     * smart check already lets through ("never at the same time") are shown greyed out.
     */
    private final class PairsPopup {
        private static final int ROW = 12;
        private final String key;
        private final Layer layer;
        private final int x, y, w, h;
        /** How many rows fit, and the first one shown (the wheel scrolls a list that is longer than the screen). */
        private final int visibleRows;
        private int firstRow;

        PairsPopup(String key, Layer layer, int mouseX, int mouseY) {
            this.key = key;
            this.layer = layer;
            int width = font.width(title()) + 12;
            for (Pair p : pairs(key, layer)) width = Math.max(width, 22 + font.width(rowText(p)) + 8);
            width = Math.max(width, font.width(Component.translatable("keycaps.pairs.hint")) + 12);
            w = Math.min(width, pw - 12);
            int rows = pairs(key, layer).size();
            int frame = 6 + 11 + 4 + 10 + 4;
            visibleRows = Math.max(1, Math.min(rows, (ph - 12 - frame) / ROW));
            h = frame + visibleRows * ROW;
            x = Math.max(px + 6, Math.min(mouseX + 4, px + pw - 6 - w));
            y = Math.max(py + 6, Math.min(mouseY + 4, py + ph - 6 - h));
        }

        private Component title() {
            return Component.translatable("keycaps.pairs.title", Component.empty().append(prefix(layer)).append(Labels.keyName(key)));
        }

        private String rowText(Pair p) {
            String text = p.a().name().getString() + "  ↔  " + p.b().name().getString();
            if (!p.together()) {
                boolean off = p.a().when().contains(Situations.OFF) || p.b().when().contains(Situations.OFF);
                String why = off ? "keycaps.pairs.off" : Collector.madeToShare(p.a(), p.b()) ? "keycaps.pairs.shared" : "keycaps.pairs.apart";
                text += "  (" + Component.translatable(why).getString() + ")";
            }
            return text;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }

        private int rowAt(double my) {
            int top = y + 6 + 11;
            if (my < top) return -1;
            int i = (int) ((my - top) / ROW);
            if (i >= visibleRows) return -1;
            i += firstRow;
            return i < pairs(key, layer).size() ? i : -1;
        }

        /** The mouse wheel: moves a list that does not fit by one row per step. */
        void scroll(double amount) {
            int max = Math.max(0, pairs(key, layer).size() - visibleRows);
            firstRow = Math.max(0, Math.min(max, firstRow - (int) Math.signum(amount)));
        }

        void extract(GuiGraphicsExtractor g, int mouseX, int mouseY) {
            Compat.nextLayer(g);
            g.fill(x, y, x + w, y + h, 0xF0101318);
            g.outline(x, y, w, h, 0xFFFFFFFF);
            g.text(font, ellipsize(title().getString(), w - 12), x + 6, y + 6, TEXT, false);
            List<Pair> list = pairs(key, layer);
            int hover = contains(mouseX, mouseY) ? rowAt(mouseY) : -1;
            if (list.size() > visibleRows) {
                // a thin bar at the right edge: where the shown rows are in the whole list
                int trackTop = y + 6 + 11, trackH = visibleRows * ROW - 2;
                int barH = Math.max(6, trackH * visibleRows / list.size());
                int barY = trackTop + (trackH - barH) * firstRow / (list.size() - visibleRows);
                g.fill(x + w - 3, barY, x + w - 2, barY + barH, 0xFF8A929B);
            }
            for (int i = firstRow; i < list.size() && i < firstRow + visibleRows; i++) {
                Pair p = list.get(i);
                int ry = y + 6 + 11 + (i - firstRow) * ROW;
                if (i == hover && p.together()) g.fill(x + 2, ry - 1, x + w - 2, ry + ROW - 1, 0xFF2C333B);
                // the box: ticked = not a conflict; greyed when the smart check already lets the pair through
                int box = p.together() ? 0xFFD0D0D0 : 0xFF4A5058;
                g.outline(x + 6, ry, 9, 9, box);
                if (p.marked() || !p.together()) g.text(font, "✔", x + 7, ry + 1, p.together() ? 0xFF7FD86A : 0xFF6B737C, false);
                int color = !p.together() ? TEXT_FAINT : p.marked() ? TEXT_DIM : 0xFFFF8A80;
                g.text(font, font.plainSubstrByWidth(rowText(p), w - 30), x + 20, ry + 1, color, false);
            }
            g.text(font, ellipsize(Component.translatable("keycaps.pairs.hint").getString(), w - 12), x + 6, y + h - 13, TEXT_FAINT, false);
        }

        /** Ticks or unticks the pair under the mouse; true when the click was inside the list. */
        boolean click(double mx, double my) {
            if (!contains(mx, my)) return false;
            int i = rowAt(my);
            List<Pair> list = pairs(key, layer);
            if (i >= 0 && list.get(i).together()) {
                Pair p = list.get(i);
                KeycapsConfig.setNotConflict(p.stored(), !p.marked());
                forgetCached();
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
            }
            return true;
        }
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        forgetCached();
        // the key under the cursor now, not the one from the last frame drawn
        if (popup == null) hoveredKey = keyAt((int) event.x(), (int) event.y());
        if (popup != null) {
            // a click outside the list closes it
            if (!popup.click(event.x(), event.y())) popup = null;
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && hoveredKey != null
                && distinctIds(on(hoveredKey, view())) > 1) {
            popup = new PairsPopup(hoveredKey, view(), (int) event.x(), (int) event.y());
            return true;
        }
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && !tips.isEmpty()) {
            // the tip line: ◀ the tip before, ▶ or the tip itself the next one
            int arrowW = Math.max(font.width("◀"), font.width("▶"));
            int step = 0;
            if (overArrow(prevX, arrowW, event.x(), event.y())) step = -1;
            else if (overArrow(nextX, arrowW, event.x(), event.y())) step = 1;
            else if (tipX0 >= 0 && event.y() >= tipY - 1 && event.y() < tipY + 9 && event.x() >= tipX0 && event.x() < tipX1) step = 1;
            if (step != 0) {
                tipOffset += step;
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (LegendHit hit : legendHits) {
                if (!hit.contains(event.x(), event.y())) continue;
                filterGroup = hit.id().equals(filterGroup) ? null : hit.id();
                if (filterGroup != null) conflictsOnly = false;
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        if (hoveredKey != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            // a malilib hotkey (Litematica, MiniHUD, Tweakeroo, …) opens its own mod's settings
            if (!ModScreens.open(shownEntry(hoveredKey, view()), this)) openKeyBinds();
            return true;
        }
        return false;
    }

    /** The wheel scrolls the list of pairs when it is open and longer than the screen. */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (popup != null) {
            popup.scroll(scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** The open key (Home by default) closes the map again. */
    @Override
    public boolean keyPressed(KeyEvent event) {
        forgetCached();
        if (popup != null && event.key() == InputConstants.KEY_ESCAPE) {
            popup = null;
            return true;
        }
        if (Keycaps.openKey != null && !Keycaps.openKey.isUnbound() && Compat.matches(Keycaps.openKey, event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    private void openKeyBinds() {
        Compat.setScreen(new KeyBindsScreen(this, minecraft.options));
    }

    @Override
    public void onClose() {
        Compat.setScreen(parent);
    }
}
