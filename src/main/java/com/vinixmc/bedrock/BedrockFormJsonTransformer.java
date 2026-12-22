package com.vinixmc.bedrock;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight zero-dependency JSON string transformer for Bedrock {@code ModalFormRequestPacket}
 * payloads (Cumulus / Floodgate SimpleForm, CustomForm, ModalForm).
 *
 * <p>Transforms only display text fields ({@code title}, {@code content}, {@code text}, {@code button1},
 * {@code button2}, {@code placeholder}, {@code tooltip}) and string items inside {@code options}/{@code steps}
 * arrays—leaving {@code type}, {@code data} (image paths/URLs), and {@code default} input values untouched.</p>
 */
public final class BedrockFormJsonTransformer {

    private static final Set<String> DISPLAY_FIELDS = Set.of(
            "title", "content", "text", "button1", "button2", "placeholder", "tooltip"
    );

    private static final Set<String> DISPLAY_ARRAY_FIELDS = Set.of(
            "options", "steps"
    );

    private static final Pattern AMP_HEX_PATTERN = Pattern.compile("(?i)(?:&#|\\{#|\u00A7#)([0-9a-f]{6})");
    private static final LegacyComponentSerializer LEGACY_HEX = LegacyComponentSerializer.builder()
            .character('\u00A7')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private BedrockFormJsonTransformer() {
    }

    public static String transformFormJson(
            String json, boolean doRgb, boolean doEmojis, boolean doBoldFix, boolean fixArabic
    ) {
        if (json == null || json.isEmpty()) {
            return json;
        }
        int len = json.length();
        StringBuilder out = new StringBuilder(len + 64);
        String lastKey = null;
        String activeArrayKey = null;
        int arrayDepth = 0;
        boolean expectingValue = false;
        boolean modified = false;

        int i = 0;
        while (i < len) {
            char c = json.charAt(i);
            if (c == '"') {
                int endQuote = findClosingQuote(json, i + 1);
                if (endQuote < 0) {
                    out.append(json, i, len);
                    break;
                }
                String rawJsonContent = json.substring(i + 1, endQuote);
                int nextNonWs = skipWs(json, endQuote + 1);
                boolean isKey = (nextNonWs < len && json.charAt(nextNonWs) == ':');

                if (isKey) {
                    lastKey = unescapeJsonString(rawJsonContent);
                    expectingValue = true;
                    out.append(json, i, endQuote + 1);
                } else {
                    boolean shouldTransform = (expectingValue && lastKey != null && DISPLAY_FIELDS.contains(lastKey))
                            || (arrayDepth > 0 && activeArrayKey != null && DISPLAY_ARRAY_FIELDS.contains(activeArrayKey));
                    expectingValue = false;
                    if (shouldTransform && !rawJsonContent.isEmpty()) {
                        String decoded = unescapeJsonString(rawJsonContent);
                        String transformed = transformDisplayString(decoded, doRgb, doEmojis, doBoldFix, fixArabic);
                        if (!transformed.equals(decoded)) {
                            modified = true;
                            out.append('"');
                            escapeJsonString(transformed, out);
                            out.append('"');
                            i = endQuote + 1;
                            continue;
                        }
                    }
                    out.append(json, i, endQuote + 1);
                }
                i = endQuote + 1;
                continue;
            }

            if (c == '[') {
                if (arrayDepth == 0 && expectingValue && lastKey != null) {
                    activeArrayKey = lastKey;
                }
                arrayDepth++;
                expectingValue = false;
            } else if (c == ']') {
                if (arrayDepth > 0) {
                    arrayDepth--;
                    if (arrayDepth == 0) {
                        activeArrayKey = null;
                    }
                }
            } else if (c == ',' || c == '}') {
                expectingValue = false;
            }

            out.append(c);
            i++;
        }

        return modified ? out.toString() : json;
    }

    private static String transformDisplayString(
            String text, boolean doRgb, boolean doEmojis, boolean doBoldFix, boolean fixArabic
    ) {
        String working = text;

        // 1. Convert MiniMessage hex/gradient tags if present (e.g. <#00E5FF> or <gradient:#FF0000:#FFA500>)
        if (doRgb && working.indexOf('<') >= 0 && (working.contains("<#") || working.contains("<gradient:") || working.contains("<color:#"))) {
            try {
                Component parsed = MiniMessage.miniMessage().deserialize(working);
                working = LEGACY_HEX.serialize(parsed);
            } catch (Throwable ignored) {
            }
        }

        // 2. Normalize &#RRGGBB / {#RRGGBB} / §#RRGGBB into Spigot §x§R§R§G§G§B§B
        if (doRgb && (working.contains("&#") || working.contains("{#") || working.contains("\u00A7#"))) {
            Matcher m = AMP_HEX_PATTERN.matcher(working);
            if (m.find()) {
                StringBuilder sb = new StringBuilder(working.length() + 16);
                int last = 0;
                do {
                    sb.append(working, last, m.start());
                    String hex = m.group(1);
                    sb.append("\u00A7x");
                    for (int k = 0; k < 6; k++) {
                        sb.append('\u00A7').append(Character.toLowerCase(hex.charAt(k)));
                    }
                    last = m.end();
                } while (m.find());
                sb.append(working, last, working.length());
                working = sb.toString();
            }
        }

        if (doEmojis) {
            working = EmojiPuaMapper.remap(working, EmojiPuaMapper.EmojiShadowMode.NONE);
        }
        if (fixArabic) {
            working = ArabicShaper.fixArabicForMobile(working);
        }
        if (doRgb && RgbGlyphMapper.containsLegacyHex(working)) {
            working = RgbGlyphMapper.remapLegacyHexInString(working, false, HologramShadowMapper.ShadowMode.NONE, true, true);
        }
        if (doBoldFix && BoldAsciiMapper.containsAnyNonAscii(working)) {
            working = BoldAsciiMapper.remapBoldAscii(working, false);
        }
        return working;
    }

    private static int findClosingQuote(String s, int start) {
        int len = s.length();
        for (int i = start; i < len; i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                return i;
            }
        }
        return -1;
    }

    private static int skipWs(String s, int start) {
        int len = s.length();
        while (start < len && Character.isWhitespace(s.charAt(start))) {
            start++;
        }
        return start;
    }

    private static String unescapeJsonString(String raw) {
        if (raw.indexOf('\\') < 0) {
            return raw;
        }
        int len = raw.length();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < len) {
                char next = raw.charAt(++i);
                switch (next) {
                    case '"', '\\', '/' -> sb.append(next);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (i + 4 < len) {
                            try {
                                sb.append((char) Integer.parseInt(raw.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException e) {
                                sb.append("\\u");
                            }
                        } else {
                            sb.append("\\u");
                        }
                    }
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void escapeJsonString(String s, StringBuilder out) {
        for (int i = 0, len = s.length(); i < len; i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
    }
}
