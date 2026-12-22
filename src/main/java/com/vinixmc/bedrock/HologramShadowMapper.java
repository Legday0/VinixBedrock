package com.vinixmc.bedrock;

/**
 * Maps shadowed 3D hologram / nametag text to proportional non-CJK, non-RTL (LTR)
 * pre-shadowed Mojang glyph sheets in two authentic Java shadow styles — with exact
 * Java letter spacing (0px extra overhang on all wide letters, +0.25px on 1px glyphs
 * i/:/!, full +1.0px on standalone '|') and true 45° down-right Java drop shadows:
 *
 *   1. ShadowMode.TINTED (default Java 25% tinted shadow, 0xFF3F3F3F):
 *      - glyph_1E.png (U+1E00..1EFF, Latin Extended Additional):
 *          0x21..0x7E = shadowed Normal ASCII
 *          0x80..0x99 = shadowed Normal Small Caps
 *          0xA0..0xD0 = 49 shadowed BMP symbols
 *      - glyph_15.png (U+1500..15FF, Canadian Aboriginal Syllabics):
 *          0x21..0x7E = shadowed Bold ASCII
 *          0x80..0x99 = shadowed Bold Small Caps
 *
 *   2. ShadowMode.BLACK (explicit Java <SHADOW:#000000FF> pure jet-black shadow, 0xFF000000):
 *      - glyph_A5.png (U+A500..A5FF, Vai Syllabary):
 *          0x21..0x7E = pure-black shadowed Normal ASCII
 *          0x80..0x99 = pure-black shadowed Normal Small Caps
 *          0xA0..0xD0 = 49 pure-black shadowed BMP symbols
 *      - glyph_14.png (U+1480..14F7, Canadian Aboriginal Syllabics):
 *          0x80..0xDD = pure-black shadowed Bold ASCII (0x80 + (c - 0x21))
 *          0xDE..0xF7 = pure-black shadowed Bold Small Caps (0xDE + i)
 */
public final class HologramShadowMapper {

    public enum ShadowMode {
        NONE,
        TINTED,
        BLACK
    }

    private static final int TINTED_NORMAL_BASE = 0x1E00;
    private static final int TINTED_BOLD_BASE = 0x1500;
    private static final int TINTED_SYMBOL_BASE = 0x1EA0;

    private static final int BLACK_NORMAL_BASE = 0xA500;
    private static final int BLACK_BOLD_ASCII_BASE = 0x1480;
    private static final int BLACK_BOLD_SC_BASE = 0x14DE;
    private static final int BLACK_SYMBOL_BASE = 0xA5A0;

    private HologramShadowMapper() {
    }

    public static String remapSymbolsOnly(String text, ShadowMode mode) {
        if (text == null || text.isEmpty() || mode == null || mode == ShadowMode.NONE) {
            return text;
        }
        int len = text.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            char mapped = mapSymbol(c, mode);
            if (mapped != 0) {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(text, 0, i);
                }
                sb.append(mapped);
                if (i + 1 < len && text.charAt(i + 1) == '\uFE0F') {
                    i++;
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : text;
    }

    public static String remap(String text, boolean componentBold, ShadowMode mode) {
        if (text == null || text.isEmpty() || mode == null || mode == ShadowMode.NONE) {
            return text;
        }

        int len = text.length();
        boolean bold = componentBold;
        StringBuilder sb = null;

        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);

            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'l') {
                    bold = true;
                    // Bold is already baked into the shadowed bold sheet; skip emitting §l
                    if (sb == null) {
                        sb = new StringBuilder(len);
                        sb.append(text, 0, i);
                    }
                    i++;
                    continue;
                } else if (code == 'r' || RgbGlyphMapper.isBedrockColorCode(code) || code == 'x') {
                    bold = false;
                }
                if (sb != null) {
                    sb.append(c).append(text.charAt(i + 1));
                }
                i++;
                continue;
            }

            char mapped = mapChar(c, bold, mode);
            if (mapped != 0) {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(text, 0, i);
                }
                sb.append(mapped);
                if (c >= 0x2022 && i + 1 < len && text.charAt(i + 1) == '\uFE0F') {
                    i++;
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }

        return sb != null ? sb.toString() : text;
    }

    static char mapChar(char c, boolean bold, ShadowMode mode) {
        if (mode == null || mode == ShadowMode.NONE) {
            return 0;
        }
        if (c >= 0x21 && c <= 0x7E) {
            if (mode == ShadowMode.BLACK) {
                return bold ? (char) (BLACK_BOLD_ASCII_BASE + (c - 0x21)) : (char) (BLACK_NORMAL_BASE + c);
            }
            return (char) ((bold ? TINTED_BOLD_BASE : TINTED_NORMAL_BASE) + c);
        }
        int scIdx = GlyphTables.getSmallCapIndex(c);
        if (scIdx >= 0) {
            if (mode == ShadowMode.BLACK) {
                return bold ? (char) (BLACK_BOLD_SC_BASE + scIdx) : (char) (BLACK_NORMAL_BASE + 0x80 + scIdx);
            }
            return (char) ((bold ? TINTED_BOLD_BASE : TINTED_NORMAL_BASE) + 0x80 + scIdx);
        }
        return mapSymbol(c, mode);
    }

    static char mapSymbol(char c, ShadowMode mode) {
        if (mode == null || mode == ShadowMode.NONE) {
            return 0;
        }
        int symIdx = GlyphTables.getShadowSymbolIndex(c);
        if (symIdx < 0) {
            return 0;
        }
        int symBase = (mode == ShadowMode.BLACK) ? BLACK_SYMBOL_BASE : TINTED_SYMBOL_BASE;
        return (char) (symBase + symIdx);
    }
}
