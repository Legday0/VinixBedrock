package com.vinixmc.bedrock;

/**
 * Maps bold ASCII characters (0x21..0x7E) to glyph_14.png (U+1421..U+147E) and
 * all 26 bold Small Caps letters (ᴀ..ᴢ) to glyph_14.png (U+1401..U+141A, proportional non-CJK)
 * so Bedrock renders true Mojang Java thick bold even on Unicode lines (Small Caps, →, ♦,
 * emojis, Arabic) where Bedrock's Unicode font renderer otherwise drops §l bold formatting.
 */
public final class BoldAsciiMapper {

    private static final int BOLD_PAGE_BASE = 0x1400;
    private static final int BOLD_SMALL_CAPS_BASE = 0x1401;

    private BoldAsciiMapper() {
    }

    /**
     * Remaps common Java chat symbols (→, ♦, •, ┃, ✔, ✘) to unused CP437 slots patched
     * directly inside default8.png so Bedrock keeps the entire line on default8.png
     * with full native 2px Java drop shadow and native §l bold!
     */
    public static String remapDefault8Symbols(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int len = text.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            char mapped = mapToDefault8(c);
            if (mapped != 0) {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(text, 0, i);
                }
                sb.append(mapped);
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : text;
    }

    private static char mapToDefault8(char c) {
        return switch (c) {
            case '\u2192', '\u2794', '\u279C', '\u27A1', '\u27A4' -> '\u00AC'; // → into default8 slot 0xAA
            case '\u2666' -> '\u00AA'; // ♦ into default8 slot 0xA6
            case '\u2022' -> '\u00BA'; // • into default8 slot 0xA7
            case '\u2503', '\u2502' -> '\u00B1'; // ┃ into default8 slot 0xF1
            case '\u2714', '\u2713' -> '\u00F7'; // ✔ into default8 slot 0xF6
            case '\u2718', '\u2716' -> '\u0192'; // ✘ into default8 slot 0x9F
            default -> 0;
        };
    }

    /**
     * Replaces standalone scoreboard '$' icon (followed by space or end-of-component)
     * with U+9B01 (centered 7px-wide Mojang '$' in glyph_9B.png) so 'Money' aligns
     * pixel-for-pixel with 'Kills', 'Deaths', 'Playtime', 'Rank', and 'Team'.
     */
    public static String alignScoreboardDollar(String text) {
        return alignScoreboardDollar(text, HologramShadowMapper.ShadowMode.NONE);
    }

    public static String alignScoreboardDollar(String text, HologramShadowMapper.ShadowMode shadowMode) {
        if (text == null || text.isEmpty() || text.indexOf('$') < 0) {
            return text;
        }
        char replacement = switch (shadowMode) {
            case BLACK -> '\u9B02';
            case TINTED -> '\u9B03';
            case NONE -> '\u9B01';
        };
        int len = text.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            boolean leftStandalone = (i == 0 || text.charAt(i - 1) == ' ' || (i >= 2 && text.charAt(i - 2) == '\u00A7'));
            boolean rightStandalone = (i + 1 == len || text.charAt(i + 1) == ' ' || text.charAt(i + 1) == '\u00A7');
            if (c == '$' && leftStandalone && rightStandalone) {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(text, 0, i);
                }
                sb.append(replacement);
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : text;
    }

    public static boolean containsAnyNonAscii(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c > 0x7F && c != '\u00A7') {
                return true;
            }
        }
        return false;
    }

    public static boolean containsNonDefault8(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c <= 0x7F || c == '\u00A7') {
                continue;
            }
            // Characters that live inside default8.png (CP437) do NOT trigger glyph_00.png fallback
            if (c == '\u00AC' || c == '\u00AA' || c == '\u00BA' || c == '\u00B1'
                    || c == '\u00F7' || c == '\u0192' || c == '\u00AB' || c == '\u00BB'
                    || mapToDefault8(c) != 0) {
                continue;
            }
            return true;
        }
        return false;
    }

    /**
     * Remaps ASCII characters (0x21..0x7E -> U+1421..U+147E) and all 26 Small Caps
     * Unicode letters (ᴀ..ᴢ -> U+1401..U+141A) inside bold spans (Adventure bold or §l),
     * stripping redundant legacy §l codes so Bedrock never double-bolds baked bold glyphs.
     */
    public static String remapBoldAscii(String text, boolean componentBold) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        boolean hasSection = text.indexOf('\u00A7') >= 0;
        if (!componentBold && !hasSection) {
            return text;
        }

        int len = text.length();
        boolean bold = componentBold;
        StringBuilder sb = null;

        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);

            // Track legacy § formatting codes
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'l') {
                    bold = true;
                    // Bold is baked into glyph_14.png; strip §l to avoid double-bolding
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

            if (bold) {
                char mapped = mapBoldChar(c);
                if (mapped != 0) {
                    if (sb == null) {
                        sb = new StringBuilder(len);
                        sb.append(text, 0, i);
                    }
                    sb.append(mapped);
                    continue;
                }
            }
            if (sb != null) {
                sb.append(c);
            }
        }

        return sb != null ? sb.toString() : text;
    }

    static char mapBoldChar(char c) {
        if (c >= 0x21 && c <= 0x7E) {
            return (char) (BOLD_PAGE_BASE + c);
        }
        int scIdx = GlyphTables.getSmallCapIndex(c);
        if (scIdx >= 0) {
            return (char) (BOLD_SMALL_CAPS_BASE + scIdx);
        }
        return 0;
    }
}
