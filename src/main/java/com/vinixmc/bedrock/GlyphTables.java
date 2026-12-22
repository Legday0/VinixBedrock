package com.vinixmc.bedrock;

/**
 * Shared O(1) glyph lookup tables for Small Caps and BMP symbols.
 * Single source of truth used by BoldAsciiMapper, HologramShadowMapper, and RgbGlyphMapper
 * so codepoint indices stay 100% synchronized with VinixMC.mcpack glyph sheets.
 */
public final class GlyphTables {

    public static final int SMALL_CAPS_COUNT = 26;
    public static final int SHADOW_SYMBOL_COUNT = 49;
    public static final int RGB_SYMBOL_COUNT = 50;

    private static final char[] RGB_SYMBOLS_BY_INDEX = {
            '\u2193', '\u2191', '\u2192', '\u2190', '\u2503', '\u2502', '\u2022', '\u2666',
            '\u2714', '\u2718', '\u2605', '\u2606', '\u2764', '\u2665', '\u2620', '\u2694',
            '\u2691', '\u26CF', '\u231B', '\u26A1', '\u2726', '\u2727', '\u2756', '\u231A',
            '\u23F0', '\u23F1', '\u23F2', '\u23F3', '\u2B50', '\u9B01',
            '\u2460', '\u2461', '\u2462', '\u2463', '\u2464', '\u2465', '\u2466', '\u2467',
            '\u2468', '\u2469', '\u246A', '\u246B', '\u246C', '\u246D', '\u246E', '\u246F',
            '\u2470', '\u2471', '\u2472', '\u2473'
    };

    private GlyphTables() {
    }

    public static char getRgbSymbolChar(int index) {
        return (index >= 0 && index < RGB_SYMBOLS_BY_INDEX.length) ? RGB_SYMBOLS_BY_INDEX[index] : 0;
    }

    /**
     * Maps the 26 Small Caps Unicode letters (ᴀ..ᴢ) to index 0..25, or -1 if not a Small Cap.
     * Exact 1:1 order with BuildHologramShadowSheets.SMALL_CAPS and rgb_palette.txt slots 94..119.
     */
    public static int getSmallCapIndex(char c) {
        if (c < 0x01EB) {
            return -1;
        }
        return switch (c) {
            case '\u1D00' -> 0;  // ᴀ
            case '\u0299' -> 1;  // ʙ
            case '\u1D04' -> 2;  // ᴄ
            case '\u1D05' -> 3;  // ᴅ
            case '\u1D07' -> 4;  // ᴇ
            case '\uA730', '\u0493' -> 5;  // ꜰ / ғ (Cyrillic ghe with stroke used as small-caps f)
            case '\u0262' -> 6;  // ɢ
            case '\u029C' -> 7;  // ʜ
            case '\u026A' -> 8;  // ɪ
            case '\u1D0A' -> 9;  // ᴊ
            case '\u1D0B' -> 10; // ᴋ
            case '\u029F' -> 11; // ʟ
            case '\u1D0D' -> 12; // ᴍ
            case '\u0274' -> 13; // ɴ
            case '\u1D0F' -> 14; // ᴏ
            case '\u1D18' -> 15; // ᴘ
            case '\uA7AF' -> 16; // ꞯ
            case '\u01EB' -> 17; // ǫ
            case '\u0280' -> 18; // ʀ
            case '\uA731', '\u0455' -> 19; // ꜱ / ѕ (Cyrillic dze used as small-caps s)
            case '\u1D1B' -> 20; // ᴛ
            case '\u1D1C' -> 21; // ᴜ
            case '\u1D20' -> 22; // ᴠ
            case '\u1D21' -> 23; // ᴡ
            case '\u028F' -> 24; // ʏ
            case '\u1D22' -> 25; // ᴢ
            default -> -1;
        };
    }

    /**
     * Maps the 28 core BMP icons/symbols shared by both RGB icon sheets and shadowed hologram sheets
     * to index 0..27, or -1 if not one of the core 28.
     */
    private static int getCoreBmpSymbolIndex(char c) {
        return switch (c) {
            case '\u2193' -> 0;  // ↓
            case '\u2191' -> 1;  // ↑
            case '\u2192' -> 2;  // →
            case '\u2190' -> 3;  // ←
            case '\u2503' -> 4;  // ┃
            case '\u2502' -> 5;  // │
            case '\u2022' -> 6;  // •
            case '\u2666' -> 7;  // ♦
            case '\u2714' -> 8;  // ✔
            case '\u2718' -> 9;  // ✘
            case '\u2605' -> 10; // ★
            case '\u2606' -> 11; // ☆
            case '\u2764' -> 12; // ❤
            case '\u2665' -> 13; // ♥
            case '\u2620' -> 14; // ☠
            case '\u2694' -> 15; // ⚔
            case '\u2691' -> 16; // ⚑
            case '\u26CF' -> 17; // ⛏
            case '\u231B' -> 18; // ⌛
            case '\u26A1' -> 19; // ⚡
            case '\u2726' -> 20; // ✦
            case '\u2727' -> 21; // ✧
            case '\u2756' -> 22; // ❖
            case '\u231A' -> 23; // ⌚
            case '\u23F0' -> 24; // ⏰
            case '\u23F1' -> 25; // ⏱
            case '\u23F2' -> 26; // ⏲
            case '\u23F3' -> 27; // ⏳
            default -> -1;
        };
    }

    /**
     * Maps the 49 shadowed BMP symbols (core 28 + circled numbers ①..⑳ + ⭐) to index 0..48, or -1.
     * Exact 1:1 order with BuildHologramShadowSheets.SHADOW_BMP_SYMBOLS.
     */
    public static int getShadowSymbolIndex(char c) {
        if (c < 0x2022 || c > 0x2B50) {
            return -1;
        }
        if (c >= '\u2460' && c <= '\u2473') {
            return 28 + (c - '\u2460'); // ①..⑳ -> 0x1C..0x2F
        }
        if (c == '\u2B50') {
            return 48; // ⭐ -> 0x30
        }
        return getCoreBmpSymbolIndex(c);
    }

    /**
     * Maps the 50 RGB BMP icons/symbols (core 28 + ⭐ + scoreboard aligned '$' U+9B01 + circled numbers ①..⑳)
     * to index 0..49, or -1. Exact 1:1 order with rgb_palette.txt IN/IS/IB slots 0..49.
     */
    public static int getRgbSymbolIndex(char c) {
        if (c == '\u9B01') {
            return 29; // Centered 7px scoreboard '$'
        }
        if (c < 0x2022 || c > 0x2B50) {
            return -1;
        }
        if (c >= '\u2460' && c <= '\u2473') {
            return 30 + (c - '\u2460'); // ①..⑳ -> slots 30..49
        }
        if (c == '\u2B50') {
            return 28; // ⭐
        }
        return getCoreBmpSymbolIndex(c);
    }
}
