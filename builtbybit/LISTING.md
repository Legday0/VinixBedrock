# BuiltByBit Resource Listing Kit — VinixBedrock

---

## 1. Resource Title (Choose One)

**Recommended (Best SEO & Clarity):**
> **VinixBedrock | True 24-Bit RGB, Java Tab List, Hologram Shadows & Flat GUIs**

**Short & Punchy:**
> **VinixBedrock — True Java Visuals for Bedrock (Geyser)**

**Feature-Focused:**
> **VinixBedrock | Java-Style Tab, 24-Bit RGB Gradients, Flat Glass & Arabic Fix**

---

## 2. Tagline (BuiltByBit Short Description)

> Bring authentic Java Edition 24-bit RGB gradients, Tab List, 3D hologram shadows, flat GUI glass panes, and Arabic shaping to Geyser Bedrock players — automatically.

*(Alternative shorter version — 98 chars)*
> True Java visuals on Bedrock: 24-bit RGB gradients, Java Tab List, hologram shadows & flat GUIs.

---

## 3. Recommended Category & Tags

- **Category:** Plugins → Spigot / Paper Plugins (Crossplay / Utility / Visuals)
- **Supported Versions:** 1.21+ (Paper / Purpur / Paper forks)
- **Tags:** `geyser`, `bedrock`, `floodgate`, `rgb`, `gradients`, `tablist`, `holograms`, `gui`, `crossplay`, `paper`, `packetevents`, `arabic`, `resourcepack`, `visuals`

---

## 4. Full BuiltByBit Resource Description (Ready to Paste)

# VinixBedrock — True Java Edition Visuals on Bedrock

**Stop letting Bedrock players see broken gradients, 3D glass blocks in GUIs, missing Tab Lists, unshaped Arabic text, and flat shadowless holograms.**

**VinixBedrock** is a zero-lag, packet-level visual bridge for **Paper + Geyser + Floodgate** servers. It embeds and automatically syncs a lightweight custom Bedrock resource pack (`VinixMC.mcpack`) and custom item mappings directly to Geyser — transforming the Bedrock experience into a **1:1 Java Edition look and feel** with virtually zero setup.

---

## Key Features

### True 24-Bit RGB & Smooth Gradients Everywhere
- Renders smooth **MiniMessage**, **Hex (`&#RRGGBB` / `{#RRGGBB}` / `§x`)**, and **gradient** colors across Chat, Scoreboards, Tab List, Action Bars, Boss Bars, Titles, Item Tooltips, Signs, Written Books, Dialogs, and Disconnect Screens.
- **Zero-Lag Server RGB Auto-Scanner:** Asynchronously scans your server's plugin configs and custom plugin JARs on startup, expands `<gradient:...>` tags, learns live GUI colors, and dynamically optimizes the synced Geyser pack for your exact server palette — with **0ms impact on server TPS**.

### Authentic Java-Style Tab List on Bedrock
- Adds a full **Java Edition Tab List overlay** for Bedrock players (press **Tab** on PC/Keyboard or tap the **TAB** button on Mobile/Touch).
- Supports up to **80 players (1–4 columns × 20 rows)** with full header & footer, exact LuckPerms / TAB team sort order, dual-layer Java drop shadows, and custom **5-bar ping icons**.

### 3D Hologram Drop Shadows & Vertical Billboards
- Restores crisp **Java Edition 3D drop shadows** on `TextDisplay` holograms and custom-named entities (works great with **FancyHolograms**, DecentHolograms, and vanilla TextDisplays).
- Choose between **`dual`** (crisp 1px Java-style drop shadow) and **`baked`** (static 45° pre-shadowed glyphs) in `config.yml`.
- **Strict Vertical Billboards:** Keeps vertical `TextDisplay` holograms strictly upright on Bedrock instead of tilting awkwardly with the player's pitch.

### Flat 2D Stained Glass Panes in Chest GUIs
- Automatically renders vanilla glass panes and all **16 stained glass panes** as **flat 2D Java-style icons** inside chest/container GUIs instead of bulky 3D blocks.
- Preserves custom names, lore, enchant glint, and tooltips — while keeping real placeable 3D glass panes inside the player's inventory and hotbar.

### Native Arabic Contextual Shaping & BiDi Reordering
- Built-in high-performance **Arabic & Persian contextual shaper** with Lam-Alef ligatures (`لا، لأ، لإ، لآ`) and smart bidirectional token reordering.
- Fixes disconnected/reversed Arabic text across chat, GUIs, scoreboards, holograms, and Bedrock Forms — while preserving embedded numbers, English usernames, and color codes.

### Bedrock Forms RGB & Formatting
- Automatically transforms **Cumulus / Floodgate Forms** (`SimpleForm`, `CustomForm`, `ModalForm`) so titles, descriptions, buttons, dropdowns, and tooltips support RGB colors, emojis, bold fixes, and Arabic shaping.

### Even More Polish Built In
- **Scoreboard Item Sprites & Clean Layout:** Replaces raw `[item/...]` sprite tags with real pixel-art Minecraft item icons (Nether Star, Emerald, Netherite Sword, Clock, Trial Key, Amethyst, etc.), adds drop shadows, and removes Bedrock's red sidebar numbers.
- **Java-Style Chat Screen & Clean Autocomplete:** Replaces Bedrock's dimmed full-screen "Chat and Commands" modal with a sleek Java-style transparent bottom chat bar, hides cluttered namespaced commands (`plugin:cmd`), and strips noisy command descriptions for Bedrock players without affecting Java `/help`.
- **Mojang Emojis & Small Caps:** Crisp rendering of Mojang emojis, small caps, and bold Unicode fixes across chat, holograms, and GUIs.
- **Invisible Item Frames:** Hides invisible `ItemFrame` entities (e.g., **ImageFrame** maps) on Bedrock without hiding real Glow Item Frames.
- **Auto-Sync to Geyser:** Automatically syncs `VinixMC.mcpack` and `vinix_flat_glass.json` to `plugins/Geyser-Spigot/` before Geyser boots!

---

## Requirements

| Requirement | Details |
| :--- | :--- |
| **Server Software** | Paper 1.21+ (or Paper forks such as Purpur) |
| **Java Version** | Java 21+ |
| **Dependencies** | **PacketEvents** (2.x), **Floodgate** (2.x), **Geyser-Spigot** |

---

## Quick Installation

1. Install **PacketEvents**, **Floodgate**, and **Geyser-Spigot** on your Paper server.
2. Drop `VinixBedrock.jar` into your `/plugins/` folder.
3. In `plugins/Geyser-Spigot/config.yml`, make sure `enable-custom-content: true` is enabled (required for flat 2D GUI glass panes).
4. **Restart your server** — VinixBedrock automatically syncs its resource pack and flat-glass mappings into Geyser before Geyser loads.
5. *(First-time install)* If flat glass panes were just synced for the first time, do one quick full restart so Geyser registers the custom mappings.

---

## Commands & Permissions

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/vinixbedrock reload` | Reload `config.yml` settings | `vinixbedrock.admin` |
| `/vinixbedrock status` | View live feature status, RGB cache & Geyser sync state | `vinixbedrock.admin` |
| `/vinixbedrock debug [radius]` | Toggle unified diagnostics & export a full report to `plugins/VinixBedrock/debug/` | `vinixbedrock.admin` |

---

## Configuration (`config.yml`)

```yaml
# VinixBedrock Configuration

# 3D drop shadows on TextDisplay holograms and custom-named entities
hologram-shadows: true

# Shadow style when hologram-shadows is true: dual (crisp 1px shadow) | baked (static 45° shadow)
hologram-shadow-mode: dual

# Keep vertical TextDisplay holograms strictly upright on Bedrock (true = on, false = off)
vertical-billboard: true

# Show the Java-style Tab List overlay on Bedrock (press Tab on PC or tap TAB on mobile)
bedrock-tab-list: true

# Render stained glass panes flat in inventories & chest GUIs like Java Edition
flat-glass-panes: true

# Hide invisible ItemFrames (e.g. ImageFrame) on Bedrock without hiding real Glow Item Frames
invisible-item-frames: true
```

---

## FAQ

**Q: Does this affect Java Edition players?**
A: No! All packet transformations are strictly scoped to Floodgate/Bedrock players. Java players experience zero changes.

**Q: Will this lag my server?**
A: No. Color matching uses an `O(1)` bounded OKLab cache, Arabic shaping uses zero-boxing array lookups, and the server RGB scanner runs asynchronously on a low-priority background thread.

**Q: Do I need to manually upload a resource pack?**
A: On a standard Paper + Geyser-Spigot server, **no** — VinixBedrock automatically syncs `VinixMC.mcpack` and `vinix_flat_glass.json` straight into `plugins/Geyser-Spigot/`.

**Q: Does it work with TAB, LuckPerms, FancyHolograms, and ImageFrame?**
A: Yes! VinixBedrock is built at the packet level, so it automatically enhances holograms, Tab lists, scoreboards, chat plugins, GUI menus, and ImageFrame maps out of the box.

---

## Support & Documentation
- Need help or found a bug? Run `/vinixbedrock debug` and share the generated file from `plugins/VinixBedrock/debug/latest.txt` in our Discord support server!
