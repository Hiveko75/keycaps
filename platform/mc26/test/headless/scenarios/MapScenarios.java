package scenarios;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.hiveko.keycaps.KeycapsConfig;
import io.github.hiveko.keycaps.model.Collector;
import io.github.hiveko.keycaps.model.Entry;
import io.github.hiveko.keycaps.model.Groups;
import io.github.hiveko.keycaps.model.KeyboardShape;
import io.github.hiveko.keycaps.model.Layer;
import io.github.hiveko.keycaps.screen.KeycapsScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiGraphicsExtractor.Rect;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.*;

/** Exercise the real map and configuration readers without a game window or player files. */
public final class MapScenarios {
    private static final int RED = 0xffe0453a;
    private static final int GOLD = 0xffe8c34a;
    private static final int BLUE = 0xff1166cc;
    private Entry clicked;
    private final KeycapsScreen screen = new KeycapsScreen(null) {
        @Override
        protected void openSettings(Entry action) {
            clicked = action;
        }
    };

    public static void main(String[] args) throws IOException {
        if (!MapScenarios.class.desiredAssertionStatus()) throw new IllegalStateException("Run with -ea");
        var config = Files.createDirectory(Path.of(System.getProperty("keycaps.testDir"), "keycaps"));
        var test = new MapScenarios();
        KeycapsConfig.setShape(KeycapsConfig.Shape.ISO);
        test.invalidSections(config);
        test.configure(config);
        test.fixedKeys();
        test.actionColours();
        test.clickTargets();
        test.tooltipsAndPopup();
        test.modifiers();
        test.legend();
        test.tips();
        test.resize();
        test.actionPriority(config);
        test.layerFallbacks(config);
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
                 "rules":[null,{"group":"map","match":"["},{"match":"open map|altaction|disabled|activechoice|on5","group":"map"}]}
                """);
        Files.writeString(config.resolve("situations.json"), """
                {"rules":[null,{"match":"["},{"match":"open map","when":[]},{"match":"toggle grid","when":"menu"}],
                 "fixed":[{},
                   {"id":"disabled","key":"key.keyboard.w","when":"off"},
                   {"id":"idlechoice","key":"key.keyboard.e","when":"off"},
                   {"id":"activechoice","key":"key.keyboard.e"},
                   {"id":"x1","key":"key.keyboard.k","adds":"ctrl","when":"off"},
                   {"id":"x2","key":"key.keyboard.k","adds":"alt"},
                   {"id":"y1","key":"key.keyboard.j","adds":"ctrl","when":"off"},
                   {"id":"y2","key":"key.keyboard.j","adds":"alt","when":"off"},
                   {"id":"leftonly","key":"key.keyboard.l","while":"Left Alt"},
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
                {"builtin":false,"tips":[7,{},{"mods":["absent"],"en_us":"skip"},{"en_us":"{key:none}"},
                         {"en_us":"First {key:Open Map}"},{"mods":[{}],"en_us":"broken"},
                         {"en_us":"Second"},{"mods":{},"en_us":"wrong type"},{"en_us":"Third"}]}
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
        var labels = frame().labels;
        assert labels.contains("Alt: altaction");
        assert labels.contains("Alt: x2");
        assert !labels.contains("Ctrl: x1");
        assert labels.contains("Ctrl: y1");
    }

    private void clickTargets() {
        var plain = frame();
        assert plain.labels.contains("Hold") && !plain.labels.contains("Ctrl: drop");
        assertClick(plain, "b", "Hold");
        assertClick(plain, "k", "x2");
        screen.button("keycaps.layer.alt").press();
        var alt = frame();
        assert alt.labels.contains("Left Alt") : alt.labels;
        assertClick(alt, "alt", "Left Alt");
        assert alt.labels.contains("Right Alt");
        screen.button("keycaps.layer.alt").press();
    }

    private void assertClick(GuiGraphicsExtractor graphics, String key, String id) {
        Rect rect = graphics.keys.stream().filter(k -> k.label().equals(key))
                .map(GuiGraphicsExtractor.KeyPaint::border).min(Comparator.comparingInt(Rect::x)).orElseThrow();
        clickKey(rect);
        assert clicked != null && id.equals(clicked.id()) : clicked;
    }

    private void clickKey(Rect rect) {
        clicked = null;
        assert click(rect.x() + 3, rect.y() + 3, MOUSE_BUTTON_LEFT);
    }

    private void actionColours() {
        var graphics = frame();
        var disabled = graphics.keys.stream().filter(k -> k.label().equals("w")).findFirst().orElseThrow();
        assert disabled.fill().color() == 0xa0262b31;
        assert Groups.groupOf("idlechoice", "minecraft").equals(Groups.OTHER);
        var mixed = graphics.keys.stream().filter(k -> k.label().equals("e")).findFirst().orElseThrow();
        assert mixed.fill().color() == 0xd81166cc;
        assert graphics.labels.contains("activechoice +1");
        assert !graphics.labels.contains("idlechoice +1");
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
            if (code == KEY_LALT) checkHeldAlt(graphics);
            if (code == KEY_LCONTROL) assert graphics.labels.contains("chord");
            if (code == KEY_RCONTROL) assert !graphics.labels.contains("chord");
        }
        InputConstants.hold(KEY_LCONTROL, KEY_RALT);
        screen.keyPressed(new KeyEvent(KEY_RALT));
        var altGr = frame();
        assert altGr.labels.contains("altaction");
        assert !altGr.labels.contains("leftonly");
        var altKeys = altGr.keys.stream().filter(k -> k.label().equals("alt"))
                .sorted(Comparator.comparingInt(k -> k.border().x())).toList();
        assert altKeys.size() == 2;
        assert altKeys.getFirst().border().color() != GOLD;
        assert altKeys.getLast().border().color() == GOLD;
        InputConstants.hold();
        screen.keyPressed(new KeyEvent(0));
        screen.button("keycaps.layer.ctrl").press();
        assert frame().labels.contains("chord");
        screen.button("keycaps.layer.ctrl").press();
    }

    private void checkHeldAlt(GuiGraphicsExtractor graphics) {
        assert graphics.labels.contains("leftonly");
        assert graphics.labels.contains("Left Alt") && !graphics.labels.contains("Right Alt");
        assertClick(graphics, "alt", "Left Alt");
        Rect right = graphics.keys.stream().filter(k -> k.label().equals("alt"))
                .map(GuiGraphicsExtractor.KeyPaint::border).max(Comparator.comparingInt(Rect::x)).orElseThrow();
        clickKey(right);
        assert clicked == null : clicked;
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

    private static final String TIP_LABEL = "keycaps.tip.label ";
    private static final List<String> TIP_ORDER = List.of("First ", "Second", "Third");

    private int tipIndex(GuiGraphicsExtractor graphics) {
        var visible = TIP_ORDER.stream().filter(graphics.labels::contains).toList();
        assert visible.size() == 1 : graphics.labels;
        return TIP_ORDER.indexOf(visible.getFirst());
    }

    private void checkStep(String control, int direction) {
        var current = frame();
        var button = current.position(control);
        int expected = Math.floorMod(tipIndex(current) + direction, TIP_ORDER.size());
        assert click(button.x(), button.y(), MOUSE_BUTTON_LEFT);
        assert tipIndex(frame()) == expected : control;
    }

    private void tips() {
        int before = Minecraft.getInstance().clicks();
        int initial = tipIndex(frame());
        // Visit every tip regardless of the initial random offset. Use fresh bounds for each click.
        for (int i = 0; i < TIP_ORDER.size(); i++) {
            var current = frame();
            int expected = (initial + i) % TIP_ORDER.size();
            assert tipIndex(current) == expected;
            if (expected == 0) {
                var label = current.position(TIP_LABEL);
                assert draw(label.x(), label.y()).outlines.stream().anyMatch(r -> r.color() == 0xffffd84a);
            }
            checkStep("▶", 1);
            checkStep("◀", -1);
            checkStep(TIP_LABEL, 1);
        }
        assert Minecraft.getInstance().clicks() == before + 3 * TIP_ORDER.size();
    }

    private void actionPriority(Path config) throws IOException {
        // Use a separate layout so the extra Elsewhere entries cannot truncate the resize scenario.
        Files.writeString(config.resolve("situations.json"), """
                {"fixed":[
                   {"id":"disabled","key":"key.keyboard.h","when":"off"},
                   {"id":"altaction","key":"key.keyboard.h","adds":"alt"},
                   {"id":"idle","key":"key.keyboard.d","when":"off"},
                   {"id":"off1","key":"key.keyboard.f18","when":"off"},
                   {"id":"on2","key":"key.keyboard.f18"},
                   {"id":"off3","key":"key.keyboard.f17","when":"off"},
                   {"id":"off4","key":"key.keyboard.f16","when":"off"},
                   {"id":"on5","key":"key.keyboard.f16","adds":"alt"},
                   {"id":"on6","key":"key.keyboard.f15","adds":"ctrl"}]}
                """);
        screen.resize(1000, 600);
        var plain = frame();
        assert plain.labels.contains("Alt: altaction") : plain.labels;
        assert !plain.labels.contains("disabled");
        var h = plain.keys.stream().filter(k -> k.label().equals("h")).findFirst().orElseThrow();
        assert h.fill().color() == 0xa0262b31;
        assertClick(plain, "h", "altaction");
        elsewherePriority(plain);
        screen.button("keycaps.button.conflicts").press();
        var conflicts = frame();
        assert !conflicts.labels.contains("Alt: altaction");
        assert conflicts.labels.stream().noneMatch(l -> l.contains("f16:"));
        screen.button("keycaps.button.conflicts").press();

        // Smart hides the active F3 + D action until debug shortcuts are visible.
        assert plain.labels.contains("idle");
        assert plain.labels.stream().noneMatch(l -> l.contains("f14:"));
        screen.button("keycaps.button.smart").press();
        var debug = frame();
        assert debug.labels.stream().anyMatch(l -> l.startsWith("f3: ")) : debug.labels;
        assert !debug.labels.contains("idle");
        assert debug.labels.stream().anyMatch(l -> l.contains("f14: f3: debug.extra")) : debug.labels;
        screen.button("keycaps.button.smart").press();

        Rect swatch = frame().fills.stream().filter(r -> r.color() == BLUE && r.w() == 6).findFirst().orElseThrow();
        assert click(swatch.x(), swatch.y(), MOUSE_BUTTON_LEFT);
        var filtered = frame();
        assert filtered.labels.contains("Alt: altaction +1") : filtered.labels;
        String line = filtered.labels.stream().filter(l -> l.contains("f16:")).findFirst().orElseThrow();
        assert line.contains("f16: Alt: on5") && !line.contains("f18:") : line;
        var pos = filtered.position(line);
        var hover = draw(pos.x() + 1, pos.y());
        assert hover.tooltip.stream().anyMatch(l -> l.contains("on5"));
        assert hover.tooltip.stream().noneMatch(l -> l.contains("off4") || l.contains("on2"));
        assert filtered.keys.stream().anyMatch(k -> k.label().equals("h") && k.fill().color() == 0xd81166cc);
        assert click(swatch.x(), swatch.y(), MOUSE_BUTTON_LEFT);
    }

    private void elsewherePriority(GuiGraphicsExtractor plain) {
        String line = plain.labels.stream().filter(l -> l.contains("f18:")).findFirst().orElseThrow();
        assert line.contains("f18: on2") && !line.contains("off1") : line;
        assert line.contains("f17: off3 (" + Component.translatable("keycaps.when.off").getString() + ")") : line;
        assert line.contains("f16: Alt: on5") && !line.contains("off4") : line;
        assert line.contains("f15: Ctrl: on6") : line;
        var pos = plain.position(line);
        var hover = draw(pos.x() + 1, pos.y());
        assertTooltipStyle(hover, "off1", ChatFormatting.GRAY);
        assertTooltipStyle(hover, "on2", ChatFormatting.WHITE);
    }

    private static void assertTooltipStyle(GuiGraphicsExtractor hover, String action, ChatFormatting color) {
        Component line = hover.tooltipLines.stream().filter(c -> c.getString().contains(action)).findFirst().orElseThrow();
        assert line.getStyle().equals(Component.empty().withStyle(color).getStyle()) : line;
    }

    private void layerFallbacks(Path config) throws IOException {
        // Spare needs V + F19. F19 also starts a sequence, so it has its own tab.
        Files.writeString(config.resolve("situations.json"), """
                {"fixed":[{"id":"follow","key":"key.keyboard.z","while":"Spare"},
                          {"id":"both","key":"key.keyboard.left.alt","adds":"alt"}]}
                """);
        screen.resize(1000, 600);
        assert frame().labels.stream().anyMatch(l -> l.contains("f19: +v: Spare"));
        screen.button("keycaps.layer.hold").press();
        var held = frame();
        assert held.labels.contains("follow");
        String line = held.labels.stream().filter(l -> l.contains("f19:")).findFirst().orElseThrow();
        assert line.contains("f19: +v: Spare") : line;
        var pos = held.position(line);
        var hover = draw(pos.x() + 1, pos.y());
        assert hover.tooltip.stream().anyMatch(l -> l.contains("v + f19: Spare")) : hover.tooltip;

        // A real binding on the selected layer takes precedence over the modifier's plain action.
        screen.button("keycaps.layer.alt").press();
        var alt = frame();
        assert alt.labels.contains("both") && !alt.labels.contains("Left Alt") : alt.labels;
        assertClick(alt, "alt", "both");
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
