package com.vinixmc.bedrock;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Maps Supplementary Unicode emojis (U+1F000..U+1FAFF, which Bedrock's glyph_XX.png
 * engine cannot render natively) to BMP slots matching the official Mojang Java
 * glyph_90..glyph_9A (unshadowed) and glyph_CC..glyph_D6 (shadowed) sheets.
 */
public final class EmojiPuaMapper {

    public enum EmojiShadowMode {
        /** Unshadowed glyph_90..9A for all emojis. */
        NONE,
        /** Baked shadowed glyph_CC..D6 for all emojis (holograms & shadowed entities). */
        BAKED_ALL
    }

    private static final int MIN_CP = 0x1F000;
    private static final int MAX_CP = 0x1FAFF;
    private static final char[] PUA_TABLE = new char[MAX_CP - MIN_CP + 1];
    private static final int NORMAL_EMOJI_BASE = 0x9000;
    private static final int SHADOW_EMOJI_BASE = 0xCC00;
    private static final int EMOJI_SLOT_COUNT = 0x0B00; // 11 sheets * 256

    private static int loadedCount = 0;

    static {
        try (InputStream in = EmojiPuaMapper.class.getResourceAsStream("/emoji_pua_map.txt")) {
            if (in != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isEmpty() || line.charAt(0) == '#') {
                            continue;
                        }
                        int eq = line.indexOf('=');
                        if (eq <= 0) {
                            continue;
                        }
                        int src = Integer.parseInt(line.substring(0, eq).trim(), 16);
                        int dst = Integer.parseInt(line.substring(eq + 1).trim(), 16);
                        if (src >= MIN_CP && src <= MAX_CP && dst <= 0xFFFF) {
                            PUA_TABLE[src - MIN_CP] = (char) dst;
                            loadedCount++;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private EmojiPuaMapper() {
    }

    public static int getLoadedCount() {
        return loadedCount;
    }

    public static String remap(String text) {
        return remap(text, EmojiShadowMode.NONE);
    }

    public static String remap(String text, boolean shadowed) {
        return remap(text, shadowed ? EmojiShadowMode.BAKED_ALL : EmojiShadowMode.NONE);
    }

    public static String remap(String text, EmojiShadowMode mode) {
        if (text == null || text.isEmpty() || loadedCount == 0) {
            return text;
        }

        // Fast-path: only allocate if text contains a high surrogate (U+10000+)
        int len = text.length();
        boolean hasSurrogate = false;
        for (int i = 0; i < len; i++) {
            if (Character.isHighSurrogate(text.charAt(i))) {
                hasSurrogate = true;
                break;
            }
        }
        if (!hasSurrogate) {
            return text;
        }

        boolean bakedShadow = (mode == EmojiShadowMode.BAKED_ALL);
        StringBuilder sb = null;
        int i = 0;
        while (i < len) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);

            if (cp >= MIN_CP && cp <= MAX_CP) {
                char normal = PUA_TABLE[cp - MIN_CP];
                if (normal != 0) {
                    char mapped = normal;
                    if (bakedShadow) {
                        int idx = normal - NORMAL_EMOJI_BASE;
                        if (idx >= 0 && idx < EMOJI_SLOT_COUNT) {
                            mapped = (char) (SHADOW_EMOJI_BASE + idx);
                        }
                    }
                    if (sb == null) {
                        sb = new StringBuilder(len);
                        sb.append(text, 0, i);
                    }
                    sb.append(mapped);
                    i += charCount;
                    // Strip trailing Variation Selector-16 (U+FE0F) if present
                    if (i < len && text.charAt(i) == '\uFE0F') {
                        i++;
                    }
                    continue;
                }
            }

            if (sb != null) {
                sb.append(text, i, i + charCount);
            }
            i += charCount;
        }

        return sb != null ? sb.toString() : text;
    }
}
