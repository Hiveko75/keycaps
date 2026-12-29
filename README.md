# Keycaps

A visual keyboard map of your key bindings, for Fabric.

Press **Home** (changeable in Key Binds) in game, on the title screen or on the pause screen. What it does:
- A full keyboard with the numeric keypad (left out when the window is too small), drawn in a window that
  fills the screen with a margin, with every bound key coloured by group, short captions on the keys and
  everything bound to a key in its hover text (with the mod's name; conflicts in red). Home closes it again.
- Reads all bindings live: Minecraft's own key bindings (and so every mod that uses the Key Binds menu),
  Minecraft's debug combinations (F3 + …), **Multi Key Bindings**' extra bindings and modifiers, and
  **malilib** hotkeys (MiniHUD, Tweakeroo, Litematica, …): single keys on the plain keyboard,
  combinations on their own tabs ("B +" for Litematica's B, C sequences; "Z +" for Tweakeroo's Z, 1).
- Layers for Ctrl +, Alt +, Shift + and F3 + combinations and for malilib sequences (B +, Z +, …);
  hold a modifier or the debug key to switch layers. Select ordinary sequence keys such as B and Z using their tabs. Litematica, Tweakeroo, MiniHUD and Axiom have their own colours.
- Clicking a key opens Key Binds; for Litematica, MiniHUD, Tweakeroo and other malilib hotkeys it opens that
  mod's own settings (hotkeys tab).
- Click a colour in the legend to see only those keys (click again for all); **Conflicts** shows only the
  keys whose actions clash.
- **Smart conflict check** (button "Smart: ON/OFF", on by default): a shared key only counts as a conflict
  when both actions can work at the same time: in the world, in menus, in chat (the inventory key on E and
  a sort key used only in the inventory don't clash; Debug Crash only works when F3 + C is held for 10
  seconds, so it doesn't clash with Copy Location). malilib says this for its hotkeys; for the others it
  comes from `situations.json` (a copy in `config/keycaps/situations.json` replaces it), which can also say
  that a mod adds a modifier itself (the emoji picker is Ctrl + E, so it is shown on the Ctrl tab). OFF: every
  shared key counts, as in Minecraft's Key Binds.
- **Switched-off features:** a key whose feature is turned off does nothing, so it is never a conflict; its
  hover text says "switched off" and which option turns it on. Read live from the mods' settings when the
  map opens, through the rules' `needs` in `situations.json` (`<class>#<static field>`, a malilib option or
  a boolean field). Built in: Tweakeroo's flexible and accurate placement, hotbar swap and scroll,
  inventory preview, inventory peek, Y mirror and elytra camera keys (each needs its tweak); MiniHUD's
  inventory preview keys (Inventory Preview enabled); Litematica's Easy Place key (Easy Place mode), its
  pick block keys (pick block on, schematic rendering on) and its tool item keys and modifiers (tool item
  enabled; they only work while holding the tool item, so they don't clash with ordinary keys either).
  Every masa hotkey was checked in the mods' code; `docs/masa-hotkeys.md` lists the result and how to check a
  new mod version with `tools/masa_gates.py`.
- **Fixed keys:** keys mods read directly instead of registering them (`fixed` in `situations.json`: a fixed
  `key`, or `with` another action's key plus a modifier; `when`, `needs`, `shares` as in the rules) are shown with
  a "Fixed in …" note and checked for conflicts. Built in: Minecraft's Ctrl + Drop (whole stack) and Ctrl + Pick
  Block (with data), Scroll Walk, HeyWiki, Xaero's World Map and Language Reload.
- **Made to share a key:** a rule's `shares` lists the actions an action is made to share its key with; such a
  pair is never a conflict. Built in: Litematica's schematic pick block keys and Minecraft's Pick Block
  (Litematica only acts when a schematic block is aimed at).
- **Right-click a key** with more than one action: a list of its pairs, where you tick the pairs that are
  fine. The key stays a conflict while an unticked pair is left; a tick stops counting once one of the two
  actions moves to another key. Stored as `notConflicts` in `config/keycaps.json`.
- Key labels follow the player's keyboard layout (QWERTY, QWERTZ, AZERTY, …); keyboard shape ANSI, ISO
  or JIS (detected, or set by hand).
- Opens with its own key (Home), also on the pause and title screens, and from other mods through
  `io.github.hiveko.keycaps.KeycapsApi.open(Screen parent)` (call it through reflection to keep Keycaps
  optional).
- Action names on the keys in small text (50% of normal by default; slider on the screen).
- **Tips:** one line under the legend, a different tip each time the map opens; ◀ ▶ (or clicking the tip) go
  through them, and hovering a tip lights up its keys on the keyboard. Keycaps' own tips explain the map
  (`keycaps.tip.1`, `keycaps.tip.2`, … in the language file). A modpack adds its own in
  `config/keycaps/tips.json`, shown before Keycaps' own:
  ```json
  {
    "builtin": true,
    "tips": [
      {"en_us": "{key:iris.keybind.toggleShaders}: shaders on or off.", "hu_hu": "{key:iris.keybind.toggleShaders}: shaderek be/ki."},
      {"en_us": "{key:key.crawl|multi.key.crawl}: crawl.", "mods": ["crawl"]}
    ]
  }
  ```
  Each tip in the game's language, else in `en_us`. `{key:<id>}` is the action's key as the map shows it
  ("Ctrl + F12"; ids as on the map: a key binding's name, `<mod>:<hotkey>` for malilib, the `fixed` ids of
  `situations.json`, `multi.<action>` for Multi Key Bindings' extra bindings); `{key:a|b}` lists the keys of
  all of them ("Z or Y"). A tip is left out while one of its actions has no key (unbound, mod missing,
  switched off) or a mod in `mods` is not loaded; `"builtin": false` leaves out Keycaps' own tips.
- **Tabs and legend say they can be clicked:** each tab's tooltip says what it shows ("Ctrl + key
  combinations. Click to show them, or just hold Ctrl."; for B + … the mod it belongs to), and a hovered
  legend entry is underlined.
- Colour groups: `groups.json` in the jar; a copy in `config/keycaps/groups.json` replaces it. Keyboard
  shape (`keyboardShape`: `auto`, `ansi`, `iso`), text size (`captionSize`, percent), `smartConflicts`
  and `notConflicts`: `config/keycaps.json`, or the buttons, slider and right-click on the screen.

## Languages

English and Hungarian, plus Russian, Ukrainian, German, French, Spanish, Brazilian Portuguese, Italian, Polish,
Czech, Dutch, Turkish, Japanese, Korean, and Chinese (Simplified and Traditional). These fifteen were written
without a native speaker's check; corrections are welcome. Other languages show the English texts. The action
names in the tooltips come from the game and the mods themselves, so they follow the game's language anyway.

The short labels on the keys have to fit a key: they were checked against the game font's character widths, and the
key names (Esc, Ctrl, …) are never wider per key than the English ones, because one long key name would make
every key's name smaller. Each language can also list the words that only make a mod's action name longer
(`keycaps.strip.prefixes`, `keycaps.strip.suffixes`, separated by `|`, such as " umschalten" in German); the
English ones ("Toggle ", "Open ", …) always apply.

## Files

One jar per Minecraft version: `keycaps-*+mc26.4.jar`, `+mc26.3`, `+mc26.2`, `+mc26.1.2`, `+mc1.21.11`,
`+mc1.21.1` (1.21 and 1.21.1). Needs Fabric API.

## Releases

A new version uses the version in `gradle.properties` and its matching changelog section.
For a development replacement, first confirm that the current files have never been published
on Modrinth, including through packs. Supply the existing tag's full commit as `development_sha`.
The release workflow checks all six files, Modrinth file hashes and Vanilla Finest pack indexes
before replacement. If publication status is uncertain, stop. A published version requires a new
version and tag.

## Building

GitHub Actions: *Build* builds every jar; *Release* builds them and publishes a release with the
version's `CHANGELOG.md` section as notes. The workflows use Java 25 and 21 and select the required Gradle and Loom versions through the helper below.

```
bash .github/mc-gradle.sh 26.4 build -Pmc=26.4  # use the same target in both positions
./gradlew -p mc1.21.11 build     # -> mc1.21.11/build/libs
./gradlew -p mc1.21.1 build      # -> mc1.21.1/build/libs
```

The code is written once for 26.x in `platform/mc26/java`; what differs by version is in
`platform/mc<version>/java/io/github/hiveko/keycaps/Compat.java` (key values: scan codes on 26.3 and 26.4, GLFW key
codes before; the extra ISO key's name; showing a screen; key categories; the F3 keys, which are key
mappings from 1.21.9 and hard-coded before; drawing). The 1.21.11 and 1.21.1 builds copy `platform/mc26/java`
with a short list of renames (see their `build.gradle`); the 26.4 build does the same with
`platform/mc26.4/mc26-renames.txt` (screens draw with only the `GuiGraphicsExtractor` there, and the click
sound helper lost its pitch argument).

Client-side only. License: All rights reserved.
