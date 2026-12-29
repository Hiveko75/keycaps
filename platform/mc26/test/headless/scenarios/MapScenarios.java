package scenarios;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.hiveko.keycaps.KeycapsConfig;
import io.github.hiveko.keycaps.model.Collector;
import io.github.hiveko.keycaps.model.KeyboardShape;
import io.github.hiveko.keycaps.model.Layer;
import io.github.hiveko.keycaps.screen.KeycapsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiGraphicsExtractor.Rect;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.*;

/** Exercise the real map and configuration readers without a game window or player files. */
public final class MapScenarios {
    private static final int RED = 0xffe0453a;
    private static final int GOLD = 0xffe8c34a;
    private static final int BLUE = 0xff1166cc;
    private final KeycapsScreen screen = new KeycapsScreen(null);

    public static void main(String[] args) throws IOException {
        if (!MapScenarios.class.desiredAssertionStatus()) throw new IllegalStateException("Run with -ea");
        var config = Files.createDirectory(Path.of(System.getProperty("keycaps.testDir"), "keycaps"));
        var test = new MapScenarios();
        KeycapsConfig.setShape(KeycapsConfig.Shape.ISO);
        test.invalidSections(config);
        test.configure(config);
        test.fixedKeys();
        test.tooltipsAndPopup();
        test.modifiers();
        test.legend();
        test.tips();
        test.resize();
        System.out.println("Headless Keycaps screen checks passed");
    }

    private void invalidSections(Path config) throws IOException {
        Files.writeString(config.resolve("groups.json"), """
                {"groups":{},"rules":false}
                """);
        Files.writeString(config.resolve("situations.json"), """
                {"fixed":false,"rules":{}}
                """);
        screen.resize(1000, 600);
        assert frame().labels.contains("Map +1");
    }

    private void configure(Path config) throws IOException {
        Files.writeString(config.resolve("groups.json"), """
                {"groups":[{},{"id":"map","color":"1166cc"}],
                 "rules":[null,{"match":"open map|altaction|disabled","group":"map"}]}
                """);
        Files.writeString(config.resolve("situations.json"), """
                {"rules":[null,{"match":"open map","when":[]},{"match":"toggle grid","when":"menu"}],
                 "fixed":[{},
                   {"id":"disabled","key":"key.keyboard.w","when":"off"},
                   {"id":"altaction","key":"key.keyboard.a","adds":"alt"},
                   {"id":"shifted","key":"key.keyboard.s","adds":"shift"},
                   {"id":"zoom","key":"keycaps.mouse.move","while":"Hold"},
                   {"id":"mouse","key":"keycaps.mouse.move"},
                   {"id":"chord","key":"key.keyboard.c","while":"Control"},
                   {"id":"unbound","key":"key.keyboard.x","while":"unused"},
                   {"id":"missing","key":"key.keyboard.x","while":"absent"},
                   {"id":"hidden","key":"key.keyboard.x","unless":"Hold"},
                   {"id":"drop","with":"Hold","adds":"ctrl"},
                   {"id":"debugExtra","with":"debug.detail","adds":"shift"},
                   {"id":"absent","mod":"not_installed","key":"key.keyboard.z"}]}
                """);
        Files.writeString(config.resolve("tips.json"), """
                {"tips":[7,{},{"mods":["absent"],"en_us":"skip"},{"en_us":"{key:none}"},
                         {"en_us":"First {key:Open Map}"},{"en_us":"Second"}]}
                """);
        screen.resize(1000, 600);
    }

    private void fixedKeys() {
        var actions = Collector.collect();
        assert actions.stream().noneMatch(e -> List.of("absent", "missing", "hidden", "unbound").contains(e.id()));
        assert actions.stream().anyMatch(e -> e.id().equals("zoom") && e.layer() == Layer.hold("key.keyboard.b"));
        assert actions.stream().anyMatch(e -> e.id().equals("debugExtra") && e.layer() == Layer.F3);
        assert actions.stream().anyMatch(e -> e.id().equals("chord") && e.layer() == Layer.CTRL);
        assert frame().labels.contains("disabled");
        assert frame().labels.contains("Alt: altaction");
    }

    private GuiGraphicsExtractor frame() { return draw(-1, -1); }

    private GuiGraphicsExtractor draw(int x, int y) {
        var graphics = new GuiGraphicsExtractor();
        screen.extractRenderState(graphics, x, y, 0);
        return graphics;
    }

    private boolean click(int x, int y, int button) {
        return screen.mouseClicked(new MouseButtonEvent(x, y, button), false);
    }

    private void tooltipsAndPopup() {
        assert frame().outlines.stream().noneMatch(r -> r.color() == RED);
        screen.button("keycaps.button.smart").press();
        Rect q = frame().outlines.stream().filter(r -> r.color() == RED).findFirst().orElseThrow();
        int x = q.x() + 3, y = q.y() + 3;
        var lines = draw(x, y).tooltip;
        assert lines.stream().anyMatch(t -> t.startsWith("Open Map") && !t.contains(" · ")) : lines;
        assert lines.stream().anyMatch(t -> t.startsWith("Toggle Grid") && t.contains(" · ")) : lines;
        assert click(x, y, MOUSE_BUTTON_RIGHT);
        assert frame().layers() == 1;
        assert screen.mouseScrolled(x, y, 0, -1);
        assert click(0, 0, MOUSE_BUTTON_LEFT);
        assert frame().layers() == 0;
        assert click(x, y, MOUSE_BUTTON_RIGHT);
        assert screen.keyPressed(new KeyEvent(KEY_ESCAPE));
        assert !screen.keyPressed(new KeyEvent(0));
        assert !click(0, 0, MOUSE_BUTTON_RIGHT);
        assert !click(0, 0, MOUSE_BUTTON_LEFT);
        screen.button("keycaps.button.conflicts").press();
        assert !frame().labels.contains("disabled");
        screen.button("keycaps.button.conflicts").press();
        screen.button("keycaps.button.smart").press();
    }

    private void modifiers() {
        for (int code : List.of(KEY_LCONTROL, KEY_RCONTROL, KEY_LSHIFT, KEY_RSHIFT, KEY_LALT, KEY_RALT)) {
            InputConstants.hold(code);
            screen.keyPressed(new KeyEvent(code));
            var graphics = frame();
            assert graphics.outlines.stream().anyMatch(r -> r.color() == GOLD) : code;
            if (code == KEY_LCONTROL) assert graphics.labels.contains("chord");
            if (code == KEY_RCONTROL) assert !graphics.labels.contains("chord");
        }
        InputConstants.hold(KEY_LCONTROL, KEY_RALT);
        screen.keyPressed(new KeyEvent(KEY_RALT));
        assert frame().labels.contains("altaction");
        InputConstants.hold();
        screen.keyPressed(new KeyEvent(0));
        screen.button("keycaps.layer.ctrl").press();
        assert frame().labels.contains("chord");
        screen.button("keycaps.layer.ctrl").press();
    }

    private void legend() {
        Rect swatch = frame().fills.stream().filter(r -> r.color() == BLUE && r.w() == 6).findFirst().orElseThrow();
        assert !draw(swatch.x(), swatch.y()).tooltip.isEmpty();
        assert click(swatch.x(), swatch.y(), MOUSE_BUTTON_LEFT);
        var filtered = frame();
        assert filtered.labels.contains("Alt: altaction");
        assert filtered.labels.contains("Map");
        assert !filtered.labels.contains("Map +1");
        assert filtered.labels.contains("disabled");
        assert click(swatch.x(), swatch.y(), MOUSE_BUTTON_LEFT);
        assert frame().labels.contains("Map +1");
    }

    private void tips() {
        var original = frame();
        var next = original.position("▶");
        int before = Minecraft.getInstance().clicks();
        assert click(next.x(), next.y(), MOUSE_BUTTON_LEFT);
        var changed = frame();
        assert original.labels.contains("Second") != changed.labels.contains("Second");
        var prev = changed.position("◀");
        assert click(prev.x(), prev.y(), MOUSE_BUTTON_LEFT);
        assert frame().labels.equals(original.labels);
        var text = original.position("keycaps.tip.label ");
        assert click(text.x(), text.y(), MOUSE_BUTTON_LEFT);
        assert Minecraft.getInstance().clicks() == before + 3;
        assert frame().labels.equals(changed.labels);
        if (!changed.labels.contains("First ")) {
            // Different text widths recenter the tip. Use the latest frame's bounds.
            var current = changed.position("keycaps.tip.label ");
            assert click(current.x(), current.y(), MOUSE_BUTTON_LEFT);
        }
        var label = frame().position("keycaps.tip.label ");
        assert draw(label.x(), label.y()).outlines.stream().anyMatch(r -> r.color() == 0xffffd84a);
    }

    private void resize() {
        Rect mouse = frame().fills.stream().filter(r -> r.w() > 90 && r.h() == 2).findFirst().orElseThrow();
        assert draw(mouse.x(), mouse.y()).tooltip.stream().anyMatch(t -> t.contains(KeyboardShape.MOVE));
        screen.resize(430, 250);
        assert frame().fills.stream().noneMatch(r -> r.w() > 90 && r.h() == 2);
        assert frame().labels.stream().anyMatch(t -> t.contains(KeyboardShape.MOVE));
        screen.resize(1000, 600);
        assert draw(mouse.x(), mouse.y()).tooltip.stream().anyMatch(t -> t.contains(KeyboardShape.MOVE));
    }
}
