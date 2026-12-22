package com.vinixmc.bedrock;

import java.util.ArrayList;
import java.util.List;

/**
 * High-performance Arabic Contextual Shaper + lightweight BiDi reorderer for Bedrock clients.
 *
 * Improvements over naive word-only shaping:
 *  - O(1) zero-boxing array lookup for Arabic letters (U+0621..U+064A) + common Persian/extended forms
 *  - Lam-Alef ligature shaping (لا، لأ، لإ، لآ)
 *  - Bidirectional token reordering within Arabic phrases so embedded numbers, English names,
 *    mirrored brackets (), and inline § color codes read in natural right-to-left order
 *  - Preserves newlines (\n) and multi-column HUD separators (┃, │, |, •, ♦, →, ←)
 */
public final class ArabicShaper {

    private static final int BASE_MIN = 0x0621;
    private static final int BASE_MAX = 0x064A;

    // [isolated, final, initial, medial] (0 = does not connect to next char)
    private static final char[][] BASE_FORMS = new char[BASE_MAX - BASE_MIN + 1][];

    static {
        putBase('\u0621', '\uFE80', (char) 0, (char) 0, (char) 0); // ء
        putBase('\u0622', '\uFE81', '\uFE82', (char) 0, (char) 0); // آ
        putBase('\u0623', '\uFE83', '\uFE84', (char) 0, (char) 0); // أ
        putBase('\u0624', '\uFE85', '\uFE86', (char) 0, (char) 0); // ؤ
        putBase('\u0625', '\uFE87', '\uFE88', (char) 0, (char) 0); // إ
        putBase('\u0626', '\uFE89', '\uFE8A', '\uFE8B', '\uFE8C'); // ئ
        putBase('\u0627', '\uFE8D', '\uFE8E', (char) 0, (char) 0); // ا
        putBase('\u0628', '\uFE8F', '\uFE90', '\uFE91', '\uFE92'); // ب
        putBase('\u0629', '\uFE93', '\uFE94', (char) 0, (char) 0); // ة
        putBase('\u062A', '\uFE95', '\uFE96', '\uFE97', '\uFE98'); // ت
        putBase('\u062B', '\uFE99', '\uFE9A', '\uFE9B', '\uFE9C'); // ث
        putBase('\u062C', '\uFE9D', '\uFE9E', '\uFE9F', '\uFEA0'); // ج
        putBase('\u062D', '\uFEA1', '\uFEA2', '\uFEA3', '\uFEA4'); // ح
        putBase('\u062E', '\uFEA5', '\uFEA6', '\uFEA7', '\uFEA8'); // خ
        putBase('\u062F', '\uFEA9', '\uFEAA', (char) 0, (char) 0); // د
        putBase('\u0630', '\uFEAB', '\uFEAC', (char) 0, (char) 0); // ذ
        putBase('\u0631', '\uFEAD', '\uFEAE', (char) 0, (char) 0); // ر
        putBase('\u0632', '\uFEAF', '\uFEB0', (char) 0, (char) 0); // ز
        putBase('\u0633', '\uFEB1', '\uFEB2', '\uFEB3', '\uFEB4'); // س
        putBase('\u0634', '\uFEB5', '\uFEB6', '\uFEB7', '\uFEB8'); // ش
        putBase('\u0635', '\uFEB9', '\uFEBA', '\uFEBB', '\uFEBC'); // ص
        putBase('\u0636', '\uFEBD', '\uFEBE', '\uFEBF', '\uFEC0'); // ض
        putBase('\u0637', '\uFEC1', '\uFEC2', '\uFEC3', '\uFEC4'); // ط
        putBase('\u0638', '\uFEC5', '\uFEC6', '\uFEC7', '\uFEC8'); // ظ
        putBase('\u0639', '\uFEC9', '\uFECA', '\uFECB', '\uFECC'); // ع
        putBase('\u063A', '\uFECD', '\uFECE', '\uFECF', '\uFED0'); // غ
        putBase('\u0640', '\u0640', '\u0640', '\u0640', '\u0640'); // ـ tatweel
        putBase('\u0641', '\uFED1', '\uFED2', '\uFED3', '\uFED4'); // ف
        putBase('\u0642', '\uFED5', '\uFED6', '\uFED7', '\uFED8'); // ق
        putBase('\u0643', '\uFED9', '\uFEDA', '\uFEDB', '\uFEDC'); // ك
        putBase('\u0644', '\uFEDD', '\uFEDE', '\uFEDF', '\uFEE0'); // ل
        putBase('\u0645', '\uFEE1', '\uFEE2', '\uFEE3', '\uFEE4'); // م
        putBase('\u0646', '\uFEE5', '\uFEE6', '\uFEE7', '\uFEE8'); // ن
        putBase('\u0647', '\uFEE9', '\uFEEA', '\uFEEB', '\uFEEC'); // ه
        putBase('\u0648', '\uFEED', '\uFEEE', (char) 0, (char) 0); // و
        putBase('\u0649', '\uFEEF', '\uFEF0', (char) 0, (char) 0); // ى
        putBase('\u064A', '\uFEF1', '\uFEF2', '\uFEF3', '\uFEF4'); // ي
    }

    private static final char[] EXT_PEH = {'\uFB56', '\uFB57', '\uFB58', '\uFB59'};   // پ
    private static final char[] EXT_TCHEH = {'\uFB7A', '\uFB7B', '\uFB7C', '\uFB7D'}; // چ
    private static final char[] EXT_JEH = {'\uFB8A', '\uFB8B', 0, 0};                 // ژ
    private static final char[] EXT_KEHEH = {'\uFB8E', '\uFB8F', '\uFB90', '\uFB91'}; // ک
    private static final char[] EXT_GAF = {'\uFB92', '\uFB93', '\uFB94', '\uFB95'};   // گ
    private static final char[] EXT_FARSI_YEH = {'\uFBFC', '\uFBFD', '\uFBFE', '\uFBFF'}; // ی

    private static void putBase(char ch, char iso, char fin, char ini, char med) {
        BASE_FORMS[ch - BASE_MIN] = new char[]{iso, fin, ini, med};
    }

    private static char[] getForms(char c) {
        if (c >= BASE_MIN && c <= BASE_MAX) {
            return BASE_FORMS[c - BASE_MIN];
        }
        return switch (c) {
            case '\u067E' -> EXT_PEH;
            case '\u0686' -> EXT_TCHEH;
            case '\u0698' -> EXT_JEH;
            case '\u06A9' -> EXT_KEHEH;
            case '\u06AF' -> EXT_GAF;
            case '\u06CC' -> EXT_FARSI_YEH;
            default -> null;
        };
    }

    private ArabicShaper() {
    }

    public static boolean containsArabic(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (isArabicLetter(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Shapes Arabic contextual forms and applies visual RTL reordering per logical Arabic span,
     * preserving newlines, column separators, embedded LTR runs (numbers/English), and legacy § colors.
     */
    public static String fixArabicForMobile(String input) {
        if (!containsArabic(input)) {
            return input;
        }

        int n = input.length();
        StringBuilder out = new StringBuilder(n + 16);
        StringBuilder activeFmt = new StringBuilder(16);
        int i = 0;

        while (i < n) {
            char c = input.charAt(i);

            if (c == '\u00A7' && i + 1 < n) {
                int step = consumeLegacyCode(input, i, activeFmt);
                out.append(input, i, i + step);
                i += step;
                continue;
            }

            if (isArabicLetter(c)) {
                // Find the full Arabic phrase span on the current line / column segment
                int spanStart = i;
                int lastArabicEnd = i + 1;
                int scan = i;
                while (scan < n) {
                    char ch = input.charAt(scan);
                    if (isSpanBoundary(ch)) {
                        break;
                    }
                    if (ch == '\u00A7' && scan + 1 < n) {
                        scan += legacyCodeLength(input, scan);
                        continue;
                    }
                    if (isArabicLetter(ch) || isArabicDiacritic(ch)) {
                        lastArabicEnd = scan + 1;
                    } else if (ch == '\u061F' || ch == '\u060C' || ch == '\u061B') {
                        // Include trailing Arabic punctuation (؟ ، ؛) directly attached to Arabic text
                        lastArabicEnd = scan + 1;
                    }
                    scan++;
                }

                String span = input.substring(spanStart, lastArabicEnd);
                String startFmt = activeFmt.toString();
                String endFmt = reorderAndShapeSpan(span, startFmt, lastArabicEnd < n, out);

                // Keep activeFmt synced to what the end of the original span had
                activeFmt.setLength(0);
                activeFmt.append(endFmt);

                i = lastArabicEnd;
            } else {
                out.append(c);
                i++;
            }
        }

        return out.toString();
    }

    private enum TokenType {
        RTL,
        LTR,
        NEUTRAL
    }

    private record BiDiToken(TokenType type, String text, String fmt) {
    }

    /**
     * Splits an Arabic phrase span into RTL (Arabic), LTR (English/numbers), and NEUTRAL (spaces/punctuation)
     * tokens while tracking active legacy § formatting, reverses token order for LTR renderers,
     * shapes/reverses Arabic tokens, and mirrors brackets.
     */
    private static String reorderAndShapeSpan(String span, String initialFmt, boolean hasTrailing, StringBuilder out) {
        int len = span.length();
        boolean hasLtrOrColor = false;
        for (int i = 0; i < len; i++) {
            char c = span.charAt(i);
            if (c == '\u00A7' || isLtrChar(c) || isMirrorBracket(c)) {
                hasLtrOrColor = true;
                break;
            }
        }

        // Fast path: pure Arabic + spaces + Arabic punctuation (zero token list allocation)
        if (!hasLtrOrColor) {
            out.append(shapeAndReverse(span));
            return initialFmt;
        }

        List<BiDiToken> tokens = new ArrayList<>(8);
        StringBuilder curFmt = new StringBuilder(initialFmt);
        int i = 0;

        while (i < len) {
            char c = span.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                i += consumeLegacyCode(span, i, curFmt);
                continue;
            }

            if (isArabicLetter(c) || isArabicDiacritic(c)) {
                // Collect contiguous Arabic word even across inline § color codes (e.g. RGB gradients)
                // so contextual joining (initial/medial/final + Lam-Alef) stays unbroken.
                List<Character> letters = new ArrayList<>(8);
                List<String> fmts = new ArrayList<>(8);
                while (i < len) {
                    char ch = span.charAt(i);
                    if (ch == '\u00A7' && i + 1 < len) {
                        // Look ahead past consecutive § codes to see if the Arabic word continues
                        int look = i;
                        while (look < len && span.charAt(look) == '\u00A7' && look + 1 < len) {
                            look += legacyCodeLength(span, look);
                        }
                        if (look < len && (isArabicLetter(span.charAt(look)) || isArabicDiacritic(span.charAt(look)))) {
                            i += consumeLegacyCode(span, i, curFmt);
                            continue;
                        }
                        break;
                    }
                    if (isArabicDiacritic(ch)) {
                        i++;
                    } else if (isArabicLetter(ch)) {
                        letters.add(ch);
                        fmts.add(curFmt.toString());
                        i++;
                    } else {
                        break;
                    }
                }
                int count = letters.size();
                for (int k = 0; k < count; k++) {
                    char curr = letters.get(k);
                    String lFmt = fmts.get(k);
                    char[] forms = getForms(curr);
                    if (forms == null) {
                        tokens.add(new BiDiToken(TokenType.RTL, String.valueOf(curr), lFmt));
                        continue;
                    }
                    char prev = (k > 0) ? letters.get(k - 1) : 0;
                    char next = (k + 1 < count) ? letters.get(k + 1) : 0;
                    if (curr == '\u0644' && next != 0) {
                        char ligIso = 0;
                        char ligFin = 0;
                        switch (next) {
                            case '\u0622' -> { ligIso = '\uFEF5'; ligFin = '\uFEF6'; }
                            case '\u0623' -> { ligIso = '\uFEF7'; ligFin = '\uFEF8'; }
                            case '\u0625' -> { ligIso = '\uFEF9'; ligFin = '\uFEFA'; }
                            case '\u0627' -> { ligIso = '\uFEFB'; ligFin = '\uFEFC'; }
                        }
                        if (ligIso != 0) {
                            boolean prevConnects = connectsToNext(prev);
                            tokens.add(new BiDiToken(TokenType.RTL, String.valueOf(prevConnects ? ligFin : ligIso), lFmt));
                            k++; // skip alef
                            continue;
                        }
                    }
                    boolean prevConnects = connectsToNext(prev);
                    boolean nextConnects = connectsToPrev(next) && forms[2] != 0;
                    char outChar;
                    if (prevConnects && nextConnects && forms[3] != 0) {
                        outChar = forms[3];
                    } else if (prevConnects && forms[1] != 0) {
                        outChar = forms[1];
                    } else if (nextConnects && forms[2] != 0) {
                        outChar = forms[2];
                    } else {
                        outChar = forms[0];
                    }
                    tokens.add(new BiDiToken(TokenType.RTL, String.valueOf(outChar), lFmt));
                }
            } else if (isLtrChar(c)) {
                String tokenFmt = curFmt.toString();
                int start = i;
                while (i < len) {
                    char ch = span.charAt(i);
                    if (ch == '\u00A7') break;
                    if (isLtrChar(ch) || ((ch == '.' || ch == ',' || ch == '_' || ch == '-' || ch == ':' || ch == '/')
                            && i + 1 < len && isLtrChar(span.charAt(i + 1)))) {
                        i++;
                    } else {
                        break;
                    }
                }
                tokens.add(new BiDiToken(TokenType.LTR, span.substring(start, i), tokenFmt));
            } else {
                String tokenFmt = curFmt.toString();
                // Single neutral character (space, bracket, punctuation) so brackets mirror & reorder accurately
                char mirrored = mirrorBracket(c);
                tokens.add(new BiDiToken(TokenType.NEUTRAL, String.valueOf(mirrored), tokenFmt));
                i++;
            }
        }

        // Preserve logical left-to-right order for multi-word LTR phrases (e.g. "Hello World", "100 USD")
        // embedded inside Arabic text by reversing contiguous LTR (+ space + LTR)+ sub-ranges before the
        // outer RTL reversal loop.
        int tSize = tokens.size();
        for (int idx = 0; idx < tSize; idx++) {
            if (tokens.get(idx).type != TokenType.LTR) {
                continue;
            }
            int runEnd = idx;
            int probe = idx + 1;
            while (probe < tSize) {
                BiDiToken pt = tokens.get(probe);
                if (pt.type == TokenType.LTR) {
                    runEnd = probe;
                    probe++;
                } else if (pt.type == TokenType.NEUTRAL && pt.text.equals(" ")) {
                    probe++;
                } else {
                    break;
                }
            }
            if (runEnd > idx) {
                for (int lo = idx, hi = runEnd; lo < hi; lo++, hi--) {
                    BiDiToken tmp = tokens.get(lo);
                    tokens.set(lo, tokens.get(hi));
                    tokens.set(hi, tmp);
                }
            }
            idx = runEnd;
        }

        String lastEmittedFmt = initialFmt;
        for (int t = tokens.size() - 1; t >= 0; t--) {
            BiDiToken tok = tokens.get(t);
            if (tok.type != TokenType.NEUTRAL || !tok.text.equals(" ")) {
                if (!tok.fmt.equals(lastEmittedFmt)) {
                    if (tok.fmt.isEmpty()) {
                        out.append("\u00A7r");
                    } else {
                        out.append(tok.fmt);
                    }
                    lastEmittedFmt = tok.fmt;
                }
            }
            out.append(tok.text);
        }

        String endFmt = curFmt.toString();
        if (hasTrailing && !lastEmittedFmt.equals(endFmt)) {
            out.append(endFmt.isEmpty() ? "\u00A7r" : endFmt);
        }
        return endFmt;
    }

    private static int legacyCodeLength(String s, int idx) {
        if (idx + 13 < s.length()) {
            char c1 = s.charAt(idx + 1);
            if ((c1 == 'x' || c1 == 'X') && s.charAt(idx + 2) == '\u00A7') {
                return 14;
            }
        }
        return 2;
    }

    private static int consumeLegacyCode(String s, int idx, StringBuilder activeFmt) {
        int codeLen = legacyCodeLength(s, idx);
        if (codeLen == 14) {
            activeFmt.setLength(0);
            activeFmt.append(s, idx, idx + 14);
            return 14;
        }
        char code = Character.toLowerCase(s.charAt(idx + 1));
        if (code == 'r') {
            activeFmt.setLength(0);
        } else if (RgbGlyphMapper.isBedrockColorCode(code)) {
            activeFmt.setLength(0);
            activeFmt.append('\u00A7').append(code);
        } else if (code == 'k' || code == 'l' || code == 'm' || code == 'n' || code == 'o') {
            activeFmt.append('\u00A7').append(code);
        }
        return 2;
    }

    private static String shapeAndReverse(String run) {
        int len = run.length();
        StringBuilder shaped = new StringBuilder(len);

        for (int i = 0; i < len; i++) {
            char curr = run.charAt(i);
            if (isArabicDiacritic(curr)) {
                continue;
            }

            char[] forms = getForms(curr);
            if (forms == null) {
                shaped.append(curr);
                continue;
            }

            // Check Lam-Alef ligatures
            if (curr == '\u0644' && i + 1 < len) {
                char next = nextBaseChar(run, i);
                char ligIso = 0;
                char ligFin = 0;
                switch (next) {
                    case '\u0622' -> { ligIso = '\uFEF5'; ligFin = '\uFEF6'; } // لآ
                    case '\u0623' -> { ligIso = '\uFEF7'; ligFin = '\uFEF8'; } // لأ
                    case '\u0625' -> { ligIso = '\uFEF9'; ligFin = '\uFEFA'; } // لإ
                    case '\u0627' -> { ligIso = '\uFEFB'; ligFin = '\uFEFC'; } // لا
                }
                if (ligIso != 0) {
                    boolean prevConnects = connectsToNext(prevBaseChar(run, i));
                    shaped.append(prevConnects ? ligFin : ligIso);
                    // Skip the alef (and any diacritics between lam and alef)
                    while (i + 1 < len && isArabicDiacritic(run.charAt(i + 1))) {
                        i++;
                    }
                    i++;
                    continue;
                }
            }

            boolean prevConnects = connectsToNext(prevBaseChar(run, i));
            boolean nextConnects = connectsToPrev(nextBaseChar(run, i)) && forms[2] != 0;

            char outChar;
            if (prevConnects && nextConnects && forms[3] != 0) {
                outChar = forms[3]; // medial
            } else if (prevConnects && forms[1] != 0) {
                outChar = forms[1]; // final
            } else if (nextConnects && forms[2] != 0) {
                outChar = forms[2]; // initial
            } else {
                outChar = forms[0]; // isolated
            }
            shaped.append(outChar);
        }

        return shaped.reverse().toString();
    }

    private static boolean isSpanBoundary(char c) {
        return c == '\n' || c == '\r' || c == '|' || c == '\u2503' || c == '\u2502'
                || c == '\u2022' || c == '\u2666' || c == '\u2192' || c == '\u2190'
                || c == '\u00AC' || c == '\u00AA' || c == '\u00BA' || c == '\u00B1';
    }

    private static boolean isLtrChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || (c >= '\u0660' && c <= '\u0669') // Arabic-Indic digits ٠..٩
                || (c >= '\u06F0' && c <= '\u06F9') // Extended Arabic-Indic digits ۰..۹
                || c == '%' || c == '$' || c == '+' || c == '#';
    }

    private static boolean isMirrorBracket(char c) {
        return c == '(' || c == ')' || c == '[' || c == ']' || c == '{' || c == '}'
                || c == '<' || c == '>' || c == '\u00AB' || c == '\u00BB';
    }

    private static char mirrorBracket(char c) {
        return switch (c) {
            case '(' -> ')';
            case ')' -> '(';
            case '[' -> ']';
            case ']' -> '[';
            case '{' -> '}';
            case '}' -> '{';
            case '<' -> '>';
            case '>' -> '<';
            case '\u00AB' -> '\u00BB';
            case '\u00BB' -> '\u00AB';
            default -> c;
        };
    }

    private static char prevBaseChar(String s, int idx) {
        for (int i = idx - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (!isArabicDiacritic(c)) {
                return c;
            }
        }
        return 0;
    }

    private static char nextBaseChar(String s, int idx) {
        for (int i = idx + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!isArabicDiacritic(c)) {
                return c;
            }
        }
        return 0;
    }

    private static boolean connectsToNext(char c) {
        char[] f = getForms(c);
        return f != null && f[2] != 0;
    }

    private static boolean connectsToPrev(char c) {
        char[] f = getForms(c);
        return f != null && f[1] != 0;
    }

    private static boolean isArabicLetter(char c) {
        return getForms(c) != null;
    }

    private static boolean isArabicDiacritic(char c) {
        return (c >= '\u064B' && c <= '\u065F') || c == '\u0670';
    }
}
