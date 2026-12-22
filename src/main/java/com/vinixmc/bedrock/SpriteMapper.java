package com.vinixmc.bedrock;

import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.object.SpriteObjectContents;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Maps Java Edition 1.21.9+ {@link ObjectComponent} ({@link SpriteObjectContents}, e.g.
 * {@code <sprite:"minecraft:items":item/emerald>}) to official 16x16 Mojang item glyphs
 * at exact 1.0x Java {@code 8x8} UI px size with native {@code §0} drop shadows:
 * <ul>
 *   <li><b>2D UI ({@code uiMode == true})</b> — {@code font/glyph_9D.png} ({@code U+9D00..U+9D66},
 *       {@code 1024x1024} = {@code 64x64} cell, 4x4 exact integer official Mojang 16x16 sprites
 *       pre-compensated with inverse-{@code smoothstep(0.3, 0.5)}): cancels Bedrock RenderDragon's
 *       2D UI {@code FONT_TYPE__BITMAP_SMOOTH} shader to within &lt;1.4% RGB error while keeping
 *       exact 1.0x Java {@code 8x8} UI px height &amp; advance width and native {@code §0} black
 *       drop shadows in Dual-Layer UI ({@code ui/scoreboards.json}, chat, bossbar).</li>
 *   <li><b>3D World ({@code uiMode == false})</b> — {@code font/glyph_9C.png} (unshadowed),
 *       {@code font/glyph_9E.png} (pure {@code #000000} shadow), and {@code font/glyph_9F.png}
 *       (25% tinted shadow), all {@code 1024x1024} ({@code 64x64} cell, 4x4 exact integer blocks):
 *       3D Nametags &amp; Holograms never trigger {@code BITMAP_SMOOTH}, guaranteeing exact 1x Java
 *       size and exact Mojang colors on PC and Mobile.</li>
 * </ul>
 */
public final class SpriteMapper {

    private static final int[] UI_2D_PAGES = {0x9D00, 0x8600, 0x8A00, 0x8E00};
    private static final int[] WORLD_3D_PAGES = {0x9C00, 0x8700, 0x8B00, 0x8F00};
    private static final int[] WORLD_3D_BLACK_SHADOW_PAGES = {0x9E00, 0x8800, 0x8C00, 0x7E00};
    private static final int[] WORLD_3D_TINTED_SHADOW_PAGES = {0x9F00, 0x8900, 0x8D00, 0x7F00};
    private static final int SCOREBOARD_IMAGE_SPACER_BASE = 0x9B04;
    private static final int SCOREBOARD_IMAGE_SPRITE_COUNT = 8;
    private static final int NETHER_STAR_CELL = 0x46;
    private static final char NETHER_STAR_SCOREBOARD_SPACER = '\u9B0C';
    private static final Map<String, Character> SPRITES = new HashMap<>(1024);

    static {
        try (InputStream in = SpriteMapper.class.getResourceAsStream("/sprite_map.txt")) {
            if (in != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isEmpty() || line.charAt(0) == '#') {
                            continue;
                        }
                        int eq = line.indexOf('=');
                        if (eq <= 0 || eq + 1 >= line.length()) {
                            continue;
                        }
                        String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                        char cp = (char) Integer.parseInt(line.substring(eq + 1).trim(), 16);
                        SPRITES.put(key, cp);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private SpriteMapper() {
    }

    public static int getLoadedCount() {
        return SPRITES.size();
    }

    /**
     * Resolves an Adventure {@link ObjectComponent} to its Bedrock glyph character:
     * {@code glyph_9D.png} for 2D UI ({@code uiMode == true}, exact 1x Java size &amp; colors) or
     * {@code glyph_9C/9E/9F.png} for 3D World ({@code uiMode == false}, exact 1x on PC + Mobile).
     */
    public static char map(ObjectComponent component) {
        return map(component, true);
    }

    public static char map(ObjectComponent component, boolean uiMode) {
        return map(component, uiMode, HologramShadowMapper.ShadowMode.NONE);
    }

    public static char map(
            ObjectComponent component, boolean uiMode, HologramShadowMapper.ShadowMode shadowMode
    ) {
        if (component == null || SPRITES.isEmpty()) {
            return 0;
        }
        if (!(component.contents() instanceof SpriteObjectContents sprite)) {
            return 0;
        }
        if (!"minecraft".equals(sprite.sprite().namespace())) {
            return 0;
        }
        return mapKey(sprite.sprite().value(), uiMode, shadowMode);
    }

    /**
     * Resolves scoreboard icon slots {@code 0x00..0x07} to invisible {@code 8.0} UI px spacer
     * glyphs ({@code U+9B04..U+9B0B}) that trigger native Mojang 16x16 JSON UI {@code "image"}
     * controls in {@code ui/scoreboards.json}, completely immune to {@code BITMAP_SMOOTH}
     * color shifts across all window sizes and GUI scales (1, 2, 3, 4, PC &amp; Mobile).
     */
    public static char mapScoreboardImageSpacer(ObjectComponent component) {
        if (component == null || SPRITES.isEmpty()) {
            return 0;
        }
        if (!(component.contents() instanceof SpriteObjectContents sprite)) {
            return 0;
        }
        if (!"minecraft".equals(sprite.sprite().namespace())) {
            return 0;
        }
        char base = resolveBaseKey(sprite.sprite().value());
        if (base == 0) {
            return 0;
        }
        int slot = base - 0xE200;
        if (slot < 0) {
            return 0;
        }
        if (slot < SCOREBOARD_IMAGE_SPRITE_COUNT) {
            return (char) (SCOREBOARD_IMAGE_SPACER_BASE + slot);
        }
        if (slot == NETHER_STAR_CELL) {
            return NETHER_STAR_SCOREBOARD_SPACER;
        }
        return 0;
    }

    public static char mapKey(String rawKey) {
        return mapKey(rawKey, true, HologramShadowMapper.ShadowMode.NONE);
    }

    public static char mapKey(String rawKey, boolean uiMode) {
        return mapKey(rawKey, uiMode, HologramShadowMapper.ShadowMode.NONE);
    }

    public static char mapKey(String rawKey, boolean uiMode, HologramShadowMapper.ShadowMode shadowMode) {
        char base = resolveBaseKey(rawKey);
        if (base == 0) {
            return 0;
        }
        int slot = base - 0xE200;
        if (slot < 0) {
            return 0;
        }
        int page = slot >>> 8;
        int cell = slot & 0xFF;
        if (page >= UI_2D_PAGES.length) {
            return 0;
        }
        if (uiMode) {
            // 2D UI (Scoreboard, Chat, BossBar, ActionBar): 1024x1024 non-PUA glyph_9D/86/8A/8E.png
            // Exact 8x8 UI px size, crisp 16x16 Mojang art, inverse-smoothstep colors, native §0 shadow!
            return (char) (UI_2D_PAGES[page] | cell);
        }
        // 3D World (Nametags & Holograms): 1024x1024 non-PUA glyph pages (exact 1x size & colors)
        if (shadowMode == HologramShadowMapper.ShadowMode.BLACK) {
            return (char) (WORLD_3D_BLACK_SHADOW_PAGES[page] | cell);
        }
        if (shadowMode == HologramShadowMapper.ShadowMode.TINTED) {
            return (char) (WORLD_3D_TINTED_SHADOW_PAGES[page] | cell);
        }
        return (char) (WORLD_3D_PAGES[page] | cell);
    }

    private static char resolveBaseKey(String rawKey) {
        if (rawKey == null || rawKey.isEmpty() || SPRITES.isEmpty()) {
            return 0;
        }
        String key = rawKey.trim().toLowerCase(Locale.ROOT);
        int colon = key.indexOf(':');
        if (colon >= 0) {
            key = key.substring(colon + 1);
        }
        Character direct = SPRITES.get(key);
        if (direct != null) {
            return direct;
        }
        if (!key.startsWith("item/")) {
            String prefixed = "item/" + key;
            Character found = SPRITES.get(prefixed);
            if (found != null) {
                return found;
            }
            key = prefixed;
        }
        // Handle animated frame / common item aliases cleanly
        if (key.equals("item/clock") || key.startsWith("item/clock_")) {
            Character c = SPRITES.get("item/clock_00");
            return c != null ? c : 0;
        }
        if (key.equals("item/compass") || key.startsWith("item/compass_")) {
            Character c = SPRITES.get("item/compass_00");
            return c != null ? c : 0;
        }
        if (key.equals("item/recovery_compass") || key.startsWith("item/recovery_compass_")) {
            Character c = SPRITES.get("item/recovery_compass_00");
            return c != null ? c : 0;
        }
        if (key.equals("item/crossbow") || key.startsWith("item/crossbow_")) {
            Character c = SPRITES.get("item/crossbow_standby");
            return c != null ? c : 0;
        }
        if (key.equals("item/enchanted_golden_apple")) {
            Character c = SPRITES.get("item/golden_apple");
            return c != null ? c : 0;
        }
        return 0;
    }
}
