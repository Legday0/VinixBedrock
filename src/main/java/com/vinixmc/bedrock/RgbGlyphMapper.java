package com.vinixmc.bedrock;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Multiplicative True-RGB & Smooth Gradient Renderer for Minecraft Bedrock.
 *
 * Combines 100% PROPORTIONAL non-CJK / non-Hangul / non-Yi / non-PUA / non-RTL basis
 * glyph palettes (69 text + 48 symbol palettes) with Bedrock's 15 classic NamedTextColor
 * multipliers (Â§1..Â§f) + 10 safe Bedrock-native material color multipliers
 * (Â§g, Â§h, Â§i, Â§j, Â§p, Â§q, Â§s, Â§t, Â§u, Â§v â€” excluding Â§m/Â§n so Java strikethrough/underline
 * never collide), unlocking ~500 Normal and ~290 Bold smooth RGB shades with zero extra
 * resource pack size.
 *
 * Uses precomputed OKLab perceptual color matching (optimal for smooth gradients) backed by
 * an O(1) bounded color-match cache + lazy Small Caps / symbol resolution.
 */
public final class RgbGlyphMapper {

    private static final int MAX_CACHE_ENTRIES = 16384;
    private static final char[] HEX_CHARS = "0123456789abcdef".toCharArray();
    private static final double[] SRGB_TO_LINEAR_LUT = new double[256];

    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            SRGB_TO_LINEAR_LUT[i] = c <= 0.04045 ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
        }
    }

    private static final int KIND_NORMAL_94 = 0;
    private static final int KIND_NORMAL_120 = 1;
    private static final int KIND_BOLD_94 = 2;
    private static final int KIND_BOLD_120 = 3;
    private static final int KIND_SHADOW_NORMAL_94 = 4;
    private static final int KIND_SHADOW_NORMAL_120 = 5;
    private static final int KIND_SHADOW_BOLD_94 = 6;
    private static final int KIND_SHADOW_BOLD_120 = 7;
    private static final int KIND_ICON_NORMAL = 8;
    private static final int KIND_ICON_TINTED = 9;
    private static final int KIND_ICON_BLACK = 10;
    private static final int KIND_UI_NORMAL_94 = 11;
    private static final int KIND_UI_NORMAL_120 = 12;
    private static final int KIND_UI_BOLD_94 = 13;
    private static final int KIND_UI_BOLD_120 = 14;
    private static final int KIND_UI_ICON_NORMAL = 15;
    private static final int KIND_MOB_UI_NORMAL_94 = 16;
    private static final int KIND_MOB_UI_NORMAL_120 = 17;
    private static final int KIND_MOB_UI_BOLD_94 = 18;
    private static final int KIND_MOB_UI_BOLD_120 = 19;
    private static final int KIND_MOB_UI_ICON_NORMAL = 20;
    private static final int KIND_BLACK_NORMAL_94 = 21;
    private static final int KIND_BLACK_NORMAL_120 = 22;
    private static final int KIND_BLACK_BOLD_94 = 23;
    private static final int KIND_BLACK_BOLD_120 = 24;
    private static final int KIND_ICON_NORMAL_50 = 25;
    private static final int KIND_ICON_TINTED_50 = 26;
    private static final int KIND_ICON_BLACK_50 = 27;
    private static final int KIND_UI_ICON_NORMAL_50 = 28;
    private static final int KIND_MOB_UI_ICON_NORMAL_50 = 29;
    private static final int KIND_VANILLA_ONLY = 30;
    private static final int KIND_TOOLTIP_NORMAL_94 = 31;
    private static final int KIND_TOOLTIP_NORMAL_120 = 32;
    private static final int KIND_TOOLTIP_BOLD_94 = 33;
    private static final int KIND_TOOLTIP_BOLD_120 = 34;
    private static final int KIND_TOOLTIP_ICON_NORMAL = 35;
    private static final int KIND_TOOLTIP_ICON_NORMAL_50 = 36;
    private static final int KIND_VANILLA_CLASSIC_ONLY = 37;
    private static final int KIND_TOOLTIP_LIN_NORMAL_94 = 38;
    private static final int KIND_TOOLTIP_LIN_NORMAL_120 = 39;
    private static final int KIND_TOOLTIP_LIN_BOLD_94 = 40;
    private static final int KIND_TOOLTIP_LIN_BOLD_120 = 41;
    private static final int KIND_TOOLTIP_LIN_ICON_NORMAL = 42;
    private static final int KIND_TOOLTIP_LIN_ICON_NORMAL_50 = 43;
    private static final int KIND_UI_LIN_NORMAL_94 = 44;
    private static final int KIND_UI_LIN_NORMAL_120 = 45;
    private static final int KIND_UI_LIN_BOLD_94 = 46;
    private static final int KIND_UI_LIN_BOLD_120 = 47;
    private static final int KIND_UI_LIN_ICON_NORMAL = 48;
    private static final int KIND_UI_LIN_ICON_NORMAL_50 = 49;
    private static final int KIND_MOB_TOOLTIP_NORMAL_94 = 50;
    private static final int KIND_MOB_TOOLTIP_NORMAL_120 = 51;
    private static final int KIND_MOB_TOOLTIP_BOLD_94 = 52;
    private static final int KIND_MOB_TOOLTIP_BOLD_120 = 53;
    private static final int KIND_MOB_TOOLTIP_ICON_NORMAL = 54;
    private static final int KIND_MOB_TOOLTIP_ICON_NORMAL_50 = 55;

    // Hue-prioritized & gradient-smooth OKLab metric: decomposes chromaticity error into radial
    // (chroma) and tangential (hue) components, guards soft pastel gradients against oversaturation
    // spikes and opposite-hue/gray bleed (e.g. §h beige or §i iron stealing pale greens/blues),
    // and keeps near-neutral grays & slate-grays (C < 0.042, e.g. #706770 / #94A3B8 / #475569) strictly untinted
    // (avoiding smoothstep blue-purple edge fringes from UN palettes and off-hue dark slate tints).
    private static final float OKLAB_L_WEIGHT = 1.15f;
    private static final float OKLAB_C_WEIGHT = 1.25f;
    private static final float OKLAB_H_WEIGHT = 2.15f;
    private static final float NEUTRAL_CHROMA_SQ = 0.042f * 0.042f;
    private static final float NEUTRAL_L_WEIGHT = 0.45f;
    private static final float NEUTRAL_C_WEIGHT = 4.50f;

    private record Multiplier(char code, NamedTextColor color, int r, int g, int b, boolean material,
                              float okL, float okA, float okB) {
        static Multiplier of(char code, NamedTextColor color, int r, int g, int b, boolean material) {
            float[] lab = toOklab(r, g, b);
            return new Multiplier(code, color, r, g, b, material, lab[0], lab[1], lab[2]);
        }
    }

    // 15 non-black classic Bedrock NamedTextColors (White 'f' first so exact basis matches prefer Â§f on ties)
    // + 10 safe Bedrock-native material color codes (1.19.80+/1.21.50+), excluding Â§m/Â§n (Java formatting)
    private static final int CLASSIC_MULTIPLIER_COUNT = 15;
    private static final Multiplier[] MULTIPLIERS = {
            Multiplier.of('f', NamedTextColor.WHITE,        255, 255, 255, false),
            Multiplier.of('7', NamedTextColor.GRAY,         170, 170, 170, false),
            Multiplier.of('8', NamedTextColor.DARK_GRAY,     85,  85,  85, false),
            Multiplier.of('c', NamedTextColor.RED,          255,  85,  85, false),
            Multiplier.of('4', NamedTextColor.DARK_RED,     170,   0,   0, false),
            Multiplier.of('6', NamedTextColor.GOLD,         255, 170,   0, false),
            Multiplier.of('e', NamedTextColor.YELLOW,       255, 255,  85, false),
            Multiplier.of('a', NamedTextColor.GREEN,         85, 255,  85, false),
            Multiplier.of('2', NamedTextColor.DARK_GREEN,     0, 170,   0, false),
            Multiplier.of('b', NamedTextColor.AQUA,          85, 255, 255, false),
            Multiplier.of('3', NamedTextColor.DARK_AQUA,      0, 170, 170, false),
            Multiplier.of('9', NamedTextColor.BLUE,          85,  85, 255, false),
            Multiplier.of('1', NamedTextColor.DARK_BLUE,      0,   0, 170, false),
            Multiplier.of('d', NamedTextColor.LIGHT_PURPLE, 255,  85, 255, false),
            Multiplier.of('5', NamedTextColor.DARK_PURPLE,  170,   0, 170, false),
            // 10 Bedrock-native material color codes (exact Mojang/bedrock-samples ui/_global_variables.json
            // float [R,G,B] * 255 table; already stripped in VinixMC.mcpack JSON UI shadow layers)
            Multiplier.of('g', null, 240, 207,  23, true), // $coin_color               [0.940, 0.810, 0.090]
            Multiplier.of('h', null, 217, 204, 184, true), // $material_quartz_color    [0.851, 0.800, 0.722]
            Multiplier.of('i', null, 169, 180, 183, true), // $material_iron_color      [0.663, 0.706, 0.718]
            Multiplier.of('j', null, 143, 114, 125, true), // $material_netherite_color [0.561, 0.448, 0.491]
            Multiplier.of('p', null, 255, 191,  30, true), // $material_gold_color      [1.000, 0.750, 0.118]
            Multiplier.of('q', null,  19, 160,  69, true), // $material_emerald_color   [0.075, 0.628, 0.271]
            Multiplier.of('s', null,  95, 236, 255, true), // $material_diamond_color   [0.373, 0.926, 1.000]
            Multiplier.of('t', null,  87, 123, 255, true), // $material_lapis_color     [0.342, 0.483, 1.000]
            Multiplier.of('u', null, 182, 108, 221, true), // $material_amethyst_color  [0.714, 0.424, 0.867]
            Multiplier.of('v', null, 235, 114,  20, true)  // $material_resin_color     [0.922, 0.447, 0.078]
    };

    private static final Multiplier VANILLA_BLACK = Multiplier.of('0', NamedTextColor.BLACK, 0, 0, 0, false);

    /**
     * Exact Bedrock RenderDragon {@code FONT_TYPE__BITMAP_SMOOTH} channel curve:
     * {@code smoothstep(0.3, 0.5, c / 255.0) * 255.0} applied to bitmap glyph RGB on Mobile 2D UI.
     */
    private static int smoothstepByte(int c) {
        double x = c / 255.0;
        if (x <= 0.30) return 0;
        if (x >= 0.50) return 255;
        double t = (x - 0.30) / 0.20;
        return (int) Math.round(t * t * (3.0 - 2.0 * t) * 255.0);
    }

    static int inverseSmoothstepByte(int target) {
        if (target <= 32) return 0;
        // Clamp dominant bright channels (>= 216) to full 255 so F11/Half-screen Linear rendering
        // keeps 100% vivid brightness instead of collapsing 216..254 down to dark gray 115..127!
        if (target >= 216) return 255;
        return inverseSmoothstepRawByte(target);
    }

    private static int inverseSmoothstepRawByte(int target) {
        if (target <= 32) return 0;
        if (target >= 240) return 255;
        int bestX = 102;
        int bestErr = 999;
        for (int x = 76; x <= 128; x++) {
            int err = Math.abs(smoothstepByte(x) - target);
            if (err < bestErr) {
                bestErr = err;
                bestX = x;
            }
        }
        return bestX;
    }

    /**
     * Computes resize-safe inverse-smoothstep PNG pixel RGB for a 2D UI {@code UN/UB} palette.
     * Clamps dark channels ({@code <= 32}) to {@code 0} and dominant bright channels (chromatic max {@code >= 205}
     * or bright channels {@code >= 235}, while keeping subtle near-white pastels like {@code (227,222,255)} distinct
     * from pure white) to {@code 255} so smaller PC windows (Linear shader) stay vivid instead of collapsing to gray.
     */
    static int[] inverseSmoothstepRgb(int r, int g, int b) {
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        int span = max - min;
        boolean chromatic = span >= 30;
        boolean subtlePastel = (max == 255 && span < 40);
        int pr = clampInverseChannel(r, max, chromatic, subtlePastel);
        int pg = clampInverseChannel(g, max, chromatic, subtlePastel);
        int pb = clampInverseChannel(b, max, chromatic, subtlePastel);
        return new int[]{pr, pg, pb};
    }

    private static int clampInverseChannel(int c, int max, boolean chromatic, boolean subtlePastel) {
        if (c <= 32) return 0;
        if (chromatic && c == max && c >= 205) return 255;
        if (c >= 235 && !(subtlePastel && c < max)) return 255;
        return inverseSmoothstepRawByte(c);
    }

    /**
     * Precomputed palette entry storing exact 1.0x OKLab coordinates (PC & 3D World) and
     * Mobile 2D UI {@code smoothstep(0.3, 0.5)} OKLab coordinates for every (entry * multiplier)
     * product, plus a flag for pastel palettes (min(R,G,B) >= 128) which turn pure white in 2D UI.
     */
    private static final class PaletteEntry {
        final int r, g, b;
        final int rawR, rawG, rawB;
        final int smoothR, smoothG, smoothB;
        final char[] glyphs;
        final float[] prodL;
        final float[] prodA;
        final float[] prodB;
        final float[] mobProdL;
        final float[] mobProdA;
        final float[] mobProdB;
        final boolean uiSmoothstepInvariant;
        final boolean preCompensatedUi;

        PaletteEntry(int r, int g, int b, char[] glyphs) {
            this(r, g, b, glyphs, false);
        }

        PaletteEntry(int r, int g, int b, char[] glyphs, boolean preCompensatedUi) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.glyphs = glyphs;
            this.preCompensatedUi = preCompensatedUi;
            int[] raw = preCompensatedUi ? inverseSmoothstepRgb(r, g, b) : new int[]{r, g, b};
            this.rawR = raw[0];
            this.rawG = raw[1];
            this.rawB = raw[2];
            int sr = smoothstepByte(this.rawR);
            int sg = smoothstepByte(this.rawG);
            int sb = smoothstepByte(this.rawB);
            this.smoothR = sr;
            this.smoothG = sg;
            this.smoothB = sb;
            // Bedrock 2D UI executes smoothstep(0.3, 0.5) on Mobile, Console, AND PC Maximized Windowed.
            // Now that ALL glyph cells in VinixMC.mcpack have nearest-opaque Alpha-RGB bleed padding (A=0, R, G, B),
            // bilinear edge filtering never pulls mid-channel RGBs down the smoothstep cliff. We only exclude
            // pure-white-collapsed pastels (sr==255 && sg==255 && sb==255) which carry no tint over vanilla §f.
            this.uiSmoothstepInvariant = !(sr == 255 && sg == 255 && sb == 255)
                    || (sr == 0 && sg == 0 && sb == 0);
            int n = MULTIPLIERS.length;
            this.prodL = new float[n];
            this.prodA = new float[n];
            this.prodB = new float[n];
            this.mobProdL = new float[n];
            this.mobProdA = new float[n];
            this.mobProdB = new float[n];
            for (int m = 0; m < n; m++) {
                Multiplier mult = MULTIPLIERS[m];
                float[] lab = toOklab((rawR * mult.r) / 255, (rawG * mult.g) / 255, (rawB * mult.b) / 255);
                this.prodL[m] = lab[0];
                this.prodA[m] = lab[1];
                this.prodB[m] = lab[2];
                float[] mLab = toOklab((sr * mult.r) / 255, (sg * mult.g) / 255, (sb * mult.b) / 255);
                this.mobProdL[m] = mLab[0];
                this.mobProdA[m] = mLab[1];
                this.mobProdB[m] = mLab[2];
            }
        }
    }

    private record ResolvedMatch(PaletteEntry entry, Multiplier mult, boolean vanilla) {
    }

    private static final ResolvedMatch EMPTY_SENTINEL = new ResolvedMatch(null, MULTIPLIERS[0], true);

    private record ReverseGlyph(int index, boolean icon, boolean bold, int r, int g, int b) {
    }

    private static final ReverseGlyph[] REVERSE_GLYPHS = new ReverseGlyph[65536];

    private static final List<PaletteEntry> NORMAL_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> BOLD_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> STATIC_UI_NORMAL_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> STATIC_UI_BOLD_PALETTE = new ArrayList<>();
    private static volatile List<PaletteEntry> UI_NORMAL_PALETTE = new ArrayList<>();
    private static volatile List<PaletteEntry> UI_BOLD_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> SHADOW_NORMAL_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> SHADOW_BOLD_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> BLACK_NORMAL_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> BLACK_BOLD_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> ICON_NORMAL_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> ICON_SHADOW_PALETTE = new ArrayList<>();
    private static final List<PaletteEntry> ICON_BLACK_PALETTE = new ArrayList<>();
    private static final java.util.Set<Integer> STATIC_USED_CODEPOINTS = new java.util.HashSet<>(16384);

    private static volatile ConcurrentHashMap<Integer, ResolvedMatch> MATCH_CACHE = new ConcurrentHashMap<>(2048);
    private static final LongAdder CACHE_HITS = new LongAdder();
    private static final LongAdder CACHE_MISSES = new LongAdder();
    public enum PcUiMode {
        SMOOTHSTEP,
        LINEAR,
        SAFE
    }

    private static volatile boolean materialMultipliersEnabled = true;
    private static volatile PcUiMode pcUiMode = PcUiMode.SMOOTHSTEP;
    private static volatile ServerRgbOptimizer rgbOptimizer;
    private static volatile java.util.logging.Logger debugLogger;
    private static final java.util.Set<String> DEBUG_SEEN_KEYS = ConcurrentHashMap.newKeySet();
    private static final int MAX_LIVE_UI_AUDIT_ENTRIES = 256;
    private static final ConcurrentHashMap<Long, LiveUiColorRecord> LIVE_UI_AUDIT = new ConcurrentHashMap<>(256);
    private static final ThreadLocal<Boolean> PREWARMING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private record LiveUiColorRecord(
            int targetRgb, boolean bold, boolean mobileUi, boolean classicOnly,
            int linearRgb, int smoothRgb, float deltaOklab, float deltaL,
            float linDeltaOklab, boolean linGrayCollapse, String formula
    ) {
    }

    private static void recordLiveUiColor(
            int r, int g, int b, boolean bold, boolean uiMode, boolean mobileUi, boolean classicOnly, ResolvedMatch match
    ) {
        if (!uiMode || match == null || PREWARMING.get() || LIVE_UI_AUDIT.size() >= MAX_LIVE_UI_AUDIT_ENTRIES) {
            return;
        }
        int rgb = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        long key = ((long) rgb) | (bold ? (1L << 24) : 0L) | (mobileUi ? (1L << 25) : 0L) | (classicOnly ? (1L << 26) : 0L);
        if (LIVE_UI_AUDIT.containsKey(key)) {
            return;
        }
        Multiplier m = match.mult;
        int linR, linG, linB, ssR, ssG, ssB;
        String formula;
        if (match.vanilla || match.entry == null) {
            linR = m.r; linG = m.g; linB = m.b;
            ssR = m.r; ssG = m.g; ssB = m.b;
            formula = "vanilla §" + m.code;
        } else {
            PaletteEntry e = match.entry;
            linR = (e.rawR * m.r) / 255; linG = (e.rawG * m.g) / 255; linB = (e.rawB * m.b) / 255;
            ssR = (e.smoothR * m.r) / 255; ssG = (e.smoothG * m.g) / 255; ssB = (e.smoothB * m.b) / 255;
            String pTag = e.preCompensatedUi ? (bold ? "UB" : "UN") : (bold ? "B" : "N");
            formula = "§" + m.code + "*" + pTag + "(" + e.r + "," + e.g + "," + e.b + ")";
        }
        boolean useSmooth = mobileUi || pcUiMode != PcUiMode.LINEAR;
        int outR = useSmooth ? ssR : linR;
        int outG = useSmooth ? ssG : linG;
        int outB = useSmooth ? ssB : linB;
        float[] tLab = toOklab(r, g, b);
        float[] oLab = toOklab(outR, outG, outB);
        float dL = oLab[0] - tLab[0];
        float da = oLab[1] - tLab[1];
        float db = oLab[2] - tLab[2];
        float dE = (float) Math.sqrt(dL * dL + da * da + db * db);
        float[] lLab = toOklab(linR, linG, linB);
        float lDL = lLab[0] - tLab[0], lDa = lLab[1] - tLab[1], lDb = lLab[2] - tLab[2];
        float linDE = (float) Math.sqrt(lDL * lDL + lDa * lDa + lDb * lDb);
        float tChroma = (float) Math.sqrt(tLab[1] * tLab[1] + tLab[2] * tLab[2]);
        float lChroma = (float) Math.sqrt(lLab[1] * lLab[1] + lLab[2] * lLab[2]);
        boolean linGrayCollapse = (tChroma >= 0.08f && lChroma < 0.035f) || (lDL < -0.20f);
        int linRgb = ((linR & 0xFF) << 16) | ((linG & 0xFF) << 8) | (linB & 0xFF);
        int ssRgb = ((ssR & 0xFF) << 16) | ((ssG & 0xFF) << 8) | (ssB & 0xFF);
        LIVE_UI_AUDIT.putIfAbsent(key, new LiveUiColorRecord(
                rgb, bold, mobileUi, classicOnly, linRgb, ssRgb, dE, dL, linDE, linGrayCollapse, formula));
    }

    /**
     * Records a live 24-bit native JSON UI color (Scoreboard/Tab/Chat {@code \u9B90..\u9B9D}) so
     * {@code [4] MOBILE & 2D-UI COLOR ACCURACY AUDIT} shows every live color sent to Bedrock clients.
     */
    public static void recordLiveUi24BitColor(int r, int g, int b, boolean mobileUi, String label) {
        if (LIVE_UI_AUDIT.size() >= MAX_LIVE_UI_AUDIT_ENTRIES) {
            return;
        }
        int rgb = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        long key = ((long) rgb) | (mobileUi ? (1L << 25) : 0L) | (1L << 27);
        if (LIVE_UI_AUDIT.containsKey(key)) {
            return;
        }
        LIVE_UI_AUDIT.putIfAbsent(key, new LiveUiColorRecord(
                rgb, false, mobileUi, false, rgb, rgb, 0.0f, 0.0f, 0.0f, false,
                "24bit-UI(" + (label != null ? label : "exact") + ")"
        ));
    }

    public static void setDebugLogger(java.util.logging.Logger logger) {
        debugLogger = logger;
        DEBUG_SEEN_KEYS.clear();
    }

    private static void logDebugMatch(
            String kindLabel, int r, int g, int b, boolean bold, int minSlots,
            boolean uiMode, boolean mobileUi, boolean classicOnly, ResolvedMatch match
    ) {
        java.util.logging.Logger log = debugLogger;
        if (log == null || match == null || Boolean.TRUE.equals(PREWARMING.get()) || DEBUG_SEEN_KEYS.size() >= 512) {
            return;
        }
        String key = kindLabel + '|' + ((r << 16) | (g << 8) | b) + '|' + bold + '|' + minSlots
                + '|' + uiMode + '|' + mobileUi + '|' + classicOnly;
        if (!DEBUG_SEEN_KEYS.add(key)) {
            return;
        }
        Multiplier m = match.mult;
        String desc;
        int linR, linG, linB, ssR, ssG, ssB;
        if (match.vanilla || match.entry == null) {
            desc = "vanilla §" + m.code;
            linR = m.r; linG = m.g; linB = m.b;
            ssR = m.r; ssG = m.g; ssB = m.b;
        } else {
            PaletteEntry e = match.entry;
            linR = (e.rawR * m.r) / 255; linG = (e.rawG * m.g) / 255; linB = (e.rawB * m.b) / 255;
            ssR = (e.smoothR * m.r) / 255; ssG = (e.smoothG * m.g) / 255; ssB = (e.smoothB * m.b) / 255;
            String pTag = e.preCompensatedUi ? (bold ? "UB" : "UN") : (bold ? "B" : "N");
            desc = "§" + m.code + " * " + pTag + "(" + e.r + "," + e.g + "," + e.b + ")[" + e.glyphs.length + "]";
        }
        float[] tLab = toOklab(r, g, b);
        float[] effLab = toOklab((mobileUi || (uiMode && pcUiMode != PcUiMode.LINEAR)) ? ssR : linR,
                (mobileUi || (uiMode && pcUiMode != PcUiMode.LINEAR)) ? ssG : linG,
                (mobileUi || (uiMode && pcUiMode != PcUiMode.LINEAR)) ? ssB : linB);
        float dL = tLab[0] - effLab[0], da = tLab[1] - effLab[1], db = tLab[2] - effLab[2];
        float dE = (float) Math.sqrt(dL * dL + da * da + db * db);
        String flag = dE > 0.035f ? " [DRIFT!]" : " [OK]";
        log.info(String.format(java.util.Locale.ROOT,
                "[RgbDebug] %s #%02X%02X%02X bold=%s slots=%d ui=%s mob=%s classic=%s -> %s | linear=#%02X%02X%02X | smoothstep=#%02X%02X%02X | dE=%.3f%s",
                kindLabel, r, g, b, bold, minSlots, uiMode, mobileUi, classicOnly, desc,
                linR, linG, linB, ssR, ssG, ssB, dE, flag));
    }

    static {
        try (InputStream in = RgbGlyphMapper.class.getResourceAsStream("/rgb_palette.txt")) {
            if (in != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isEmpty() || line.charAt(0) == '#') {
                            continue;
                        }
                        String[] parts = line.split(",", 5);
                        if (parts.length != 5) {
                            continue;
                        }
                        String kind = parts[0].trim();
                        int r = Integer.parseInt(parts[1].trim());
                        int g = Integer.parseInt(parts[2].trim());
                        int b = Integer.parseInt(parts[3].trim());
                        String[] hexCodes = parts[4].trim().split(";");
                        char[] glyphs = new char[hexCodes.length];
                        for (int i = 0; i < hexCodes.length; i++) {
                            int cp = Integer.parseInt(hexCodes[i], 16);
                            glyphs[i] = (char) cp;
                            STATIC_USED_CODEPOINTS.add(cp);
                        }
                        boolean preCompUi = kind.equals("UN") || kind.equals("UB");
                        boolean hasCjk = false;
                        if (preCompUi) {
                            for (char ch : glyphs) {
                                if (isCjkOrFullwidthCodepoint(ch & 0xFFFF)) {
                                    hasCjk = true;
                                    break;
                                }
                            }
                        }
                        PaletteEntry entry = new PaletteEntry(r, g, b, glyphs, preCompUi);
                        switch (kind) {
                            case "N" -> {
                                NORMAL_PALETTE.add(entry);
                                if (entry.uiSmoothstepInvariant) {
                                    boolean nHasCjk = false;
                                    for (char ch : glyphs) {
                                        if (isCjkOrFullwidthCodepoint(ch & 0xFFFF)) { nHasCjk = true; break; }
                                    }
                                    if (!nHasCjk) {
                                        STATIC_UI_NORMAL_PALETTE.add(entry);
                                    }
                                }
                                registerReversePalette(entry, false, false);
                            }
                            case "B" -> {
                                BOLD_PALETTE.add(entry);
                                if (entry.uiSmoothstepInvariant) {
                                    boolean bHasCjk = false;
                                    for (char ch : glyphs) {
                                        if (isCjkOrFullwidthCodepoint(ch & 0xFFFF)) { bHasCjk = true; break; }
                                    }
                                    if (!bHasCjk) {
                                        STATIC_UI_BOLD_PALETTE.add(entry);
                                    }
                                }
                                registerReversePalette(entry, false, true);
                            }
                            case "UN" -> {
                                if (!hasCjk) {
                                    STATIC_UI_NORMAL_PALETTE.add(entry);
                                }
                                registerReversePalette(entry, false, false);
                            }
                            case "UB" -> {
                                if (!hasCjk) {
                                    STATIC_UI_BOLD_PALETTE.add(entry);
                                }
                                registerReversePalette(entry, false, true);
                            }
                            case "SN" -> SHADOW_NORMAL_PALETTE.add(entry);
                            case "SB" -> SHADOW_BOLD_PALETTE.add(entry);
                            case "BN" -> BLACK_NORMAL_PALETTE.add(entry);
                            case "BB" -> BLACK_BOLD_PALETTE.add(entry);
                            case "IN" -> {
                                ICON_NORMAL_PALETTE.add(entry);
                                registerReversePalette(entry, true, false);
                            }
                            case "IS" -> ICON_SHADOW_PALETTE.add(entry);
                            case "IB" -> ICON_BLACK_PALETTE.add(entry);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        for (int c = 0x21; c <= 0x7E; c++) {
            int cp = 0x1400 + c;
            if (REVERSE_GLYPHS[cp] == null) {
                REVERSE_GLYPHS[cp] = new ReverseGlyph(c - 0x21, false, true, 255, 255, 255);
            }
        }
        for (int sc = 0; sc < 26; sc++) {
            int cp = 0x1401 + sc;
            if (REVERSE_GLYPHS[cp] == null) {
                REVERSE_GLYPHS[cp] = new ReverseGlyph(94 + sc, false, true, 255, 255, 255);
            }
        }
        UI_NORMAL_PALETTE = List.copyOf(STATIC_UI_NORMAL_PALETTE);
        UI_BOLD_PALETTE = List.copyOf(STATIC_UI_BOLD_PALETTE);
    }

    private static void registerReversePalette(PaletteEntry entry, boolean icon, boolean bold) {
        char[] g = entry.glyphs;
        for (int i = 0; i < g.length; i++) {
            int cp = g[i] & 0xFFFF;
            if (REVERSE_GLYPHS[cp] == null) {
                REVERSE_GLYPHS[cp] = new ReverseGlyph(i, icon, bold, entry.r, entry.g, entry.b);
            }
        }
    }

    private RgbGlyphMapper() {
    }

    public static void setMaterialMultipliersEnabled(boolean enabled) {
        if (materialMultipliersEnabled != enabled) {
            materialMultipliersEnabled = enabled;
            MATCH_CACHE = new ConcurrentHashMap<>(1024);
        }
    }

    public static void setPcUiMode(PcUiMode mode) {
        PcUiMode next = mode != null ? mode : PcUiMode.SMOOTHSTEP;
        if (pcUiMode != next) {
            pcUiMode = next;
            MATCH_CACHE = new ConcurrentHashMap<>(1024);
            DEBUG_SEEN_KEYS.clear();
        }
    }

    public static PcUiMode getPcUiMode() {
        return pcUiMode;
    }

    private static boolean isCornerByte(int c) {
        // Exact mathematical fixed points where smoothstep(0.3, 0.5, c/255) * 255 == c (zero resize shift)
        return c == 0 || c == 98 || c == 255;
    }

    public static boolean isMaterialMultipliersEnabled() {
        return materialMultipliersEnabled;
    }

    public static int getActiveMultiplierCount() {
        return materialMultipliersEnabled ? MULTIPLIERS.length : CLASSIC_MULTIPLIER_COUNT;
    }

    public static int getPaletteCount() {
        return NORMAL_PALETTE.size() + BOLD_PALETTE.size()
                + UI_NORMAL_PALETTE.size() + UI_BOLD_PALETTE.size()
                + SHADOW_NORMAL_PALETTE.size() + SHADOW_BOLD_PALETTE.size()
                + BLACK_NORMAL_PALETTE.size() + BLACK_BOLD_PALETTE.size()
                + ICON_NORMAL_PALETTE.size() + ICON_SHADOW_PALETTE.size() + ICON_BLACK_PALETTE.size();
    }

    public static int getCacheSize() {
        return MATCH_CACHE.size();
    }

    public static long getCacheHits() {
        return CACHE_HITS.sum();
    }

    public static long getCacheMisses() {
        return CACHE_MISSES.sum();
    }

    public static void clearCache() {
        MATCH_CACHE = new ConcurrentHashMap<>(2048);
    }

    public static void setRgbOptimizer(ServerRgbOptimizer optimizer) {
        rgbOptimizer = optimizer;
    }

    public static int getDistinct2dUiShadeCount() {
        java.util.Set<Integer> shades = new java.util.HashSet<>(1024);
        shades.add(0);
        int multCount = materialMultipliersEnabled ? MULTIPLIERS.length : CLASSIC_MULTIPLIER_COUNT;
        for (int m = 0; m < multCount; m++) {
            Multiplier v = MULTIPLIERS[m];
            shades.add((v.r << 16) | (v.g << 8) | v.b);
        }
        List<PaletteEntry> uiPal = UI_NORMAL_PALETTE;
        boolean safeOnly = (pcUiMode == PcUiMode.SAFE);
        for (int i = 0; i < uiPal.size(); i++) {
            PaletteEntry e = uiPal.get(i);
            if (safeOnly && (e.preCompensatedUi || !isCornerByte(e.r) || !isCornerByte(e.g) || !isCornerByte(e.b))) {
                continue;
            }
            int sr = e.smoothR;
            int sg = e.smoothG;
            int sb = e.smoothB;
            for (int m = 0; m < multCount; m++) {
                Multiplier v = MULTIPLIERS[m];
                shades.add((((sr * v.r) / 255) << 16) | (((sg * v.g) / 255) << 8) | ((sb * v.b) / 255));
            }
        }
        return shades.size();
    }

    public static int getDistinct3dWorldShadeCount() {
        java.util.Set<Integer> shades = new java.util.HashSet<>(1024);
        shades.add(0);
        int multCount = materialMultipliersEnabled ? MULTIPLIERS.length : CLASSIC_MULTIPLIER_COUNT;
        for (int m = 0; m < multCount; m++) {
            Multiplier v = MULTIPLIERS[m];
            shades.add((v.r << 16) | (v.g << 8) | v.b);
        }
        for (int i = 0; i < NORMAL_PALETTE.size(); i++) {
            PaletteEntry e = NORMAL_PALETTE.get(i);
            for (int m = 0; m < multCount; m++) {
                Multiplier v = MULTIPLIERS[m];
                shades.add((((e.r * v.r) / 255) << 16) | (((e.g * v.g) / 255) << 8) | ((e.b * v.b) / 255));
            }
        }
        return shades.size();
    }

    static int[] getNormalTemplateCodepoints() {
        if (NORMAL_PALETTE.isEmpty()) return new int[0];
        char[] g = NORMAL_PALETTE.get(0).glyphs;
        int[] out = new int[g.length];
        for (int i = 0; i < g.length; i++) out[i] = g[i] & 0xFFFF;
        return out;
    }

    static int[] getBoldTemplateCodepoints() {
        if (BOLD_PALETTE.isEmpty()) return new int[0];
        char[] g = BOLD_PALETTE.get(0).glyphs;
        int[] out = new int[g.length];
        for (int i = 0; i < g.length; i++) out[i] = g[i] & 0xFFFF;
        return out;
    }

    /**
     * Atomically swaps in server-specific dynamically baked 2D UI palettes on top of the static universal palettes.
     */
    static synchronized int loadDynamicPalettes(List<String> lines) {
        List<PaletteEntry> nextNormal = new ArrayList<>(STATIC_UI_NORMAL_PALETTE);
        List<PaletteEntry> nextBold = new ArrayList<>(STATIC_UI_BOLD_PALETTE);
        int added = 0;
        if (lines != null) {
            for (String line : lines) {
                if (line == null || line.isEmpty() || line.charAt(0) == '#') continue;
                String[] parts = line.split(",", 5);
                if (parts.length != 5) continue;
                String kind = parts[0].trim();
                int r = Integer.parseInt(parts[1].trim());
                int g = Integer.parseInt(parts[2].trim());
                int b = Integer.parseInt(parts[3].trim());
                String[] hexCodes = parts[4].trim().split(";");
                char[] glyphs = new char[hexCodes.length];
                boolean hasCjk = false;
                for (int i = 0; i < hexCodes.length; i++) {
                    char ch = (char) Integer.parseInt(hexCodes[i], 16);
                    if (isCjkOrFullwidthCodepoint(ch)) {
                        hasCjk = true;
                        break;
                    }
                    glyphs[i] = ch;
                }
                if (hasCjk) {
                    continue;
                }
                PaletteEntry entry = new PaletteEntry(r, g, b, glyphs, true);
                if ("UB".equals(kind)) {
                    nextBold.add(entry);
                    for (int i = 0; i < glyphs.length; i++) {
                        REVERSE_GLYPHS[glyphs[i] & 0xFFFF] = new ReverseGlyph(i, false, true, r, g, b);
                    }
                    added++;
                } else if ("UN".equals(kind)) {
                    nextNormal.add(entry);
                    for (int i = 0; i < glyphs.length; i++) {
                        REVERSE_GLYPHS[glyphs[i] & 0xFFFF] = new ReverseGlyph(i, false, false, r, g, b);
                    }
                    added++;
                }
            }
        }
        UI_NORMAL_PALETTE = List.copyOf(nextNormal);
        UI_BOLD_PALETTE = List.copyOf(nextBold);
        MATCH_CACHE = new ConcurrentHashMap<>(2048);
        return added;
    }

    /**
     * Pre-warms O(1) color match cache entries across 2D UI (PC + Mobile, Normal + Bold) and 3D World
     * so live gameplay packets hit the cache immediately with 0.00ms calculation time.
     */
    static void prewarmColors(Iterable<Integer> rgbColors) {
        if (rgbColors == null) return;
        PREWARMING.set(Boolean.TRUE);
        try {
            for (int rgb : rgbColors) {
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (!isCustomRgb(r, g, b)) continue;
                resolveTextMatch(r, g, b, false, HologramShadowMapper.ShadowMode.NONE, 94, true, false, false);
                resolveTextMatch(r, g, b, true, HologramShadowMapper.ShadowMode.NONE, 94, true, false, false);
                resolveTextMatch(r, g, b, false, HologramShadowMapper.ShadowMode.NONE, 94, true, true, false);
                resolveTextMatch(r, g, b, true, HologramShadowMapper.ShadowMode.NONE, 94, true, true, false);
                resolveTextMatch(r, g, b, false, HologramShadowMapper.ShadowMode.NONE, 94, true, false, true);
                resolveTextMatch(r, g, b, true, HologramShadowMapper.ShadowMode.NONE, 94, true, false, true);
                resolveTextMatch(r, g, b, false, HologramShadowMapper.ShadowMode.NONE, 94, false, false, false);
                resolveTextMatch(r, g, b, true, HologramShadowMapper.ShadowMode.NONE, 94, false, false, false);
            }
        } finally {
            PREWARMING.set(Boolean.FALSE);
        }
    }

    static float computeBestUiOklabDistance(int r, int g, int b) {
        return Math.max(
                computeUiPaletteDistance(UI_NORMAL_PALETTE, r, g, b, false),
                computeUiPaletteDistance(UI_NORMAL_PALETTE, r, g, b, true)
        );
    }

    static float computeStaticUiOklabDistance(int r, int g, int b) {
        return Math.max(
                computeUiPaletteDistance(STATIC_UI_NORMAL_PALETTE, r, g, b, false),
                computeUiPaletteDistance(STATIC_UI_NORMAL_PALETTE, r, g, b, true)
        );
    }

    private static float computeUiPaletteDistance(List<PaletteEntry> palette, int r, int g, int b, boolean classicOnly) {
        ResolvedMatch match = findBestMatch(palette, r, g, b, 94, true, true, classicOnly);
        if (match == null) return 1.0f;
        float[] t = toOklab(r, g, b);
        int mr = match.mult.r, mg = match.mult.g, mb = match.mult.b;
        int cr, cg, cb;
        if (match.vanilla || match.entry == null) {
            cr = mr; cg = mg; cb = mb;
        } else {
            PaletteEntry e = match.entry;
            cr = (e.smoothR * mr) / 255;
            cg = (e.smoothG * mg) / 255;
            cb = (e.smoothB * mb) / 255;
        }
        float[] c = toOklab(cr, cg, cb);
        float dL = t[0] - c[0], da = t[1] - c[1], db = t[2] - c[2];
        return (float) Math.sqrt(dL * dL + da * da + db * db);
    }

    /**
     * Returns {@code true} for East-Asian CJK / Yi / Hangul / Fullwidth Unicode blocks that Bedrock's
     * 2D UI renderer ({@code chest_screen}, {@code hover_text}, {@code scoreboard}) lays out with fixed
     * wide monospace pitch and centered narrow glyphs (causing unjustified extra spaces in GUI titles).
     */
    public static boolean isCjkOrFullwidthCodepoint(int cp) {
        return (cp >= 0x2E80 && cp <= 0x9FFF)
                || (cp >= 0xA000 && cp <= 0xA4CF)
                || (cp >= 0xAC00 && cp <= 0xD7AF)
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFF00 && cp <= 0xFFEF);
    }

    /**
     * Audits all active 2D-UI RGB palettes (static + dynamic) and returns the number of entries that
     * contain any CJK/Fullwidth codepoint (must be 0 to prevent wide monospace GUI title spacing).
     */
    public static int countCjkUiPaletteEntries() {
        int bad = 0;
        for (PaletteEntry e : UI_NORMAL_PALETTE) {
            for (char ch : e.glyphs) {
                if (isCjkOrFullwidthCodepoint(ch & 0xFFFF)) { bad++; break; }
            }
        }
        for (PaletteEntry e : UI_BOLD_PALETTE) {
            for (char ch : e.glyphs) {
                if (isCjkOrFullwidthCodepoint(ch & 0xFFFF)) { bad++; break; }
            }
        }
        return bad;
    }

    /**
     * Collects strictly proportional, NON-CJK 120-slot (94 ASCII + 26 Small Caps) groups inside
     * VinixMC.mcpack glyph sheets for server-tailored baking, strictly protecting ALL U+2000..U+27FF
     * and U+2B00..U+2BFF Mojang symbols and ALL CJK/Yi/Hangul/Fullwidth blocks so Bedrock 2D GUI
     * titles and tooltips never render with wide monospace spacing.
     */
    static List<int[]> collectAvailableDynamicSlotGroups(boolean reuseBakedBlackSlots, int maxGroups) {
        List<Integer> pool = new ArrayList<>(1024);
        int[] safePages = {
                0x01, 0x02, 0x03, 0x04, 0x05, 0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10,
                0x12, 0x13, 0x16, 0x17, 0x18, 0x19, 0x1A, 0x1B, 0x1C, 0x1D, 0x1F,
                0x28, 0x29, 0x2A, 0x2C, 0x2D,
                0xA6, 0xA7, 0xA8, 0xA9, 0xAA, 0xAB
        };
        for (int p : safePages) {
            for (int lo = 0; lo < 256; lo++) {
                int cp = (p << 8) | lo;
                if (isCjkOrFullwidthCodepoint(cp)) continue;
                if (STATIC_USED_CODEPOINTS.contains(cp)) continue;
                if (cp <= 0x00FF || (cp >= 0x0391 && cp <= 0x03C9) || (cp >= 0x0400 && cp <= 0x045F)) continue;
                if ((cp >= 0x1400 && cp <= 0x15FF) || (cp >= 0x1E00 && cp <= 0x1EFF) || (cp >= 0xA500 && cp <= 0xA5FF)) continue;
                if ((cp >= 0x2000 && cp <= 0x27FF) || (cp >= 0x2B00 && cp <= 0x2BFF)) continue;
                if (cp >= 0xFB50 || cp == 0x0192 || GlyphTables.getSmallCapIndex((char) cp) >= 0) continue;
                if (GlyphTables.getRgbSymbolIndex((char) cp) >= 0 || GlyphTables.getShadowSymbolIndex((char) cp) >= 0) continue;
                int t = Character.getType(cp);
                if (t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK
                        || t == Character.ENCLOSING_MARK || t == Character.FORMAT
                        || t == Character.CONTROL || t == Character.SPACE_SEPARATOR
                        || t == Character.LINE_SEPARATOR || t == Character.PARAGRAPH_SEPARATOR) continue;
                byte d = Character.getDirectionality(cp);
                if (d == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                        || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) continue;
                pool.add(cp);
            }
        }
        if (reuseBakedBlackSlots) {
            for (PaletteEntry e : BLACK_NORMAL_PALETTE) {
                for (char ch : e.glyphs) {
                    if (!isCjkOrFullwidthCodepoint(ch & 0xFFFF)) pool.add(ch & 0xFFFF);
                }
            }
            for (PaletteEntry e : BLACK_BOLD_PALETTE) {
                for (char ch : e.glyphs) {
                    if (!isCjkOrFullwidthCodepoint(ch & 0xFFFF)) pool.add(ch & 0xFFFF);
                }
            }
        }
        List<int[]> groups = new ArrayList<>();
        for (int i = 0; i + 120 <= pool.size() && groups.size() < maxGroups; i += 120) {
            int[] grp = new int[120];
            for (int k = 0; k < 120; k++) grp[k] = pool.get(i + k);
            groups.add(grp);
        }
        return groups;
    }

    /**
     * Multiplier-aware greedy perceptual optimizer: picks up to {@code maxBases} server-specific basis colors
     * (evaluated across the 15 classic Mojang {@code §1..§f} multipliers so dynamically baked bases work
     * 100% identically in Item Tooltips/Lore AND Chat/Scoreboard/Tab/Chest GUIs!).
     */
    static List<int[]> selectOptimalServerUiBases(List<int[]> weightedCandidates, int maxBases) {
        if (weightedCandidates == null || weightedCandidates.isEmpty() || maxBases <= 0) {
            return List.of();
        }
        int n = weightedCandidates.size();
        float[][] targetLabs = new float[n][];
        float[] curDistSq = new float[n];
        int[] weights = new int[n];
        for (int i = 0; i < n; i++) {
            int[] c = weightedCandidates.get(i);
            targetLabs[i] = toOklab(c[0], c[1], c[2]);
            float err = computeStaticUiOklabDistance(c[0], c[1], c[2]);
            curDistSq[i] = err * err;
            weights[i] = Math.max(1, c[3]);
        }

        // Candidate basis pool: direct exact server colors (so * §f = 100% 1:1 exact!) + un-multiplied inverse candidates
        List<int[]> basisPool = new ArrayList<>(n * 2);
        java.util.Set<Integer> seenBasis = new java.util.HashSet<>(n * 2);
        for (int[] c : weightedCandidates) {
            int key = (c[0] << 16) | (c[1] << 8) | (c[2]);
            if (seenBasis.add(key)) {
                basisPool.add(new int[]{c[0], c[1], c[2]});
            }
            // Also include un-dimmed bright root so one basis * (§7, §8) covers dark & light stops of a gradient!
            int maxCh = Math.max(c[0], Math.max(c[1], c[2]));
            if (maxCh >= 48 && maxCh < 245) {
                int br = Math.min(255, (c[0] * 255) / maxCh);
                int bg = Math.min(255, (c[1] * 255) / maxCh);
                int bb = Math.min(255, (c[2] * 255) / maxCh);
                int bKey = (br << 16) | (bg << 8) | bb;
                if (seenBasis.add(bKey)) {
                    basisPool.add(new int[]{br, bg, bb});
                }
            }
        }

        int multCount = CLASSIC_MULTIPLIER_COUNT;
        List<int[]> selected = new ArrayList<>(Math.min(maxBases, basisPool.size()));

        for (int step = 0; step < maxBases; step++) {
            double curWeightedErr = 0.0;
            for (int i = 0; i < n; i++) {
                curWeightedErr += weights[i] * Math.sqrt(curDistSq[i]);
            }
            if (curWeightedErr / n < 0.004) {
                break; // Already < 0.4% perceptual OKLab delta (100% indistinguishable from Java!)
            }

            int[] bestBase = null;
            double bestScore = curWeightedErr;

            for (int[] cand : basisPool) {
                // Simulate exact post-inverse-smoothstep -> smoothstep RGB in Bedrock 2D UI
                int[] rawCand = inverseSmoothstepRgb(cand[0], cand[1], cand[2]);
                int sr = smoothstepByte(rawCand[0]);
                int sg = smoothstepByte(rawCand[1]);
                int sb = smoothstepByte(rawCand[2]);

                float[][] prods = new float[multCount][];
                for (int m = 0; m < multCount; m++) {
                    Multiplier mu = MULTIPLIERS[m];
                    prods[m] = toOklab((sr * mu.r) / 255, (sg * mu.g) / 255, (sb * mu.b) / 255);
                }

                double score = 0.0;
                for (int i = 0; i < n; i++) {
                    float bestD = curDistSq[i];
                    float[] t = targetLabs[i];
                    for (int m = 0; m < multCount; m++) {
                        float[] p = prods[m];
                        float dL = t[0] - p[0], da = t[1] - p[1], db = t[2] - p[2];
                        float d = dL * dL + da * da + db * db;
                        if (d < bestD) bestD = d;
                    }
                    score += weights[i] * Math.sqrt(bestD);
                }

                if (score < bestScore - 1e-4) {
                    bestScore = score;
                    bestBase = cand;
                }
            }

            if (bestBase == null) {
                break;
            }
            selected.add(bestBase);

            int[] rawBest = inverseSmoothstepRgb(bestBase[0], bestBase[1], bestBase[2]);
            int sr = smoothstepByte(rawBest[0]);
            int sg = smoothstepByte(rawBest[1]);
            int sb = smoothstepByte(rawBest[2]);
            for (int m = 0; m < multCount; m++) {
                Multiplier mu = MULTIPLIERS[m];
                float[] p = toOklab((sr * mu.r) / 255, (sg * mu.g) / 255, (sb * mu.b) / 255);
                for (int i = 0; i < n; i++) {
                    float[] t = targetLabs[i];
                    float dL = t[0] - p[0], da = t[1] - p[1], db = t[2] - p[2];
                    float d = dL * dL + da * da + db * db;
                    if (d < curDistSq[i]) curDistSq[i] = d;
                }
            }
        }
        return selected;
    }

    public static boolean isMaterialColorCode(char code) {
        return code == 'g' || code == 'h' || code == 'i' || code == 'j'
                || code == 'p' || code == 'q' || code == 's' || code == 't'
                || code == 'u' || code == 'v';
    }

    public static boolean isBedrockColorCode(char code) {
        return (code >= '0' && code <= '9')
                || (code >= 'a' && code <= 'f')
                || isMaterialColorCode(code);
    }

    public static boolean isCustomRgb(TextColor color) {
        if (color == null || color instanceof NamedTextColor) {
            return false;
        }
        return isCustomRgb(color.red(), color.green(), color.blue());
    }

    public static boolean isCustomRgb(int r, int g, int b) {
        if (r == 0 && g == 0 && b == 0) {
            return false;
        }
        for (int m = 0; m < CLASSIC_MULTIPLIER_COUNT; m++) {
            Multiplier v = MULTIPLIERS[m];
            if (r == v.r && g == v.g && b == v.b) {
                return false;
            }
        }
        return true;
    }

    public static char findClassicCode(int r, int g, int b) {
        if (r == 0 && g == 0 && b == 0) {
            return '0';
        }
        for (int m = 0; m < CLASSIC_MULTIPLIER_COUNT; m++) {
            Multiplier v = MULTIPLIERS[m];
            if (r == v.r && g == v.g && b == v.b) {
                return v.code;
            }
        }
        return 0;
    }

    public static String prependLegacyHex(String text, TextColor color, boolean bold) {
        if (text == null || color == null) {
            return text;
        }
        int r = color.red();
        int g = color.green();
        int b = color.blue();
        StringBuilder sb = new StringBuilder(16 + text.length());
        sb.append("\u00A7x")
                .append('\u00A7').append(HEX_CHARS[(r >>> 4) & 0xF])
                .append('\u00A7').append(HEX_CHARS[r & 0xF])
                .append('\u00A7').append(HEX_CHARS[(g >>> 4) & 0xF])
                .append('\u00A7').append(HEX_CHARS[g & 0xF])
                .append('\u00A7').append(HEX_CHARS[(b >>> 4) & 0xF])
                .append('\u00A7').append(HEX_CHARS[b & 0xF]);
        if (bold) {
            sb.append("\u00A7l");
        }
        sb.append(text);
        return sb.toString();
    }

    public static boolean containsLegacyHex(String text) {
        if (text == null || text.length() < 14) {
            return false;
        }
        int idx = text.indexOf('\u00A7');
        while (idx >= 0 && idx + 13 < text.length()) {
            char next = text.charAt(idx + 1);
            if ((next == 'x' || next == 'X') && parseLegacyHexAt(text, idx) >= 0) {
                return true;
            }
            idx = text.indexOf('\u00A7', idx + 1);
        }
        return false;
    }

    public static int getSlotIndex(char c) {
        if (c >= 0x21 && c <= 0x7E) {
            return c - 0x21;
        }
        int scIdx = GlyphTables.getSmallCapIndex(c);
        return scIdx >= 0 ? (94 + scIdx) : -1;
    }

    public static int getSymbolIndex(char c) {
        return GlyphTables.getRgbSymbolIndex(c);
    }

    private static List<PaletteEntry> selectPalette(boolean bold, HologramShadowMapper.ShadowMode shadowMode, boolean effUi) {
        if (shadowMode == HologramShadowMapper.ShadowMode.BLACK) {
            if (bold && !BLACK_BOLD_PALETTE.isEmpty()) return BLACK_BOLD_PALETTE;
            if (!BLACK_NORMAL_PALETTE.isEmpty()) return BLACK_NORMAL_PALETTE;
        }
        if (shadowMode != HologramShadowMapper.ShadowMode.NONE) {
            if (bold && !SHADOW_BOLD_PALETTE.isEmpty()) return SHADOW_BOLD_PALETTE;
            if (!SHADOW_NORMAL_PALETTE.isEmpty()) return SHADOW_NORMAL_PALETTE;
        }
        if (effUi) {
            if (bold && !UI_BOLD_PALETTE.isEmpty()) return UI_BOLD_PALETTE;
            if (!UI_NORMAL_PALETTE.isEmpty()) return UI_NORMAL_PALETTE;
        }
        if (bold && !BOLD_PALETTE.isEmpty()) return BOLD_PALETTE;
        return NORMAL_PALETTE;
    }

    private static List<PaletteEntry> selectIconPalette(HologramShadowMapper.ShadowMode shadowMode) {
        if (shadowMode == HologramShadowMapper.ShadowMode.BLACK) {
            if (!ICON_BLACK_PALETTE.isEmpty()) return ICON_BLACK_PALETTE;
            if (!ICON_SHADOW_PALETTE.isEmpty()) return ICON_SHADOW_PALETTE;
        } else if (shadowMode == HologramShadowMapper.ShadowMode.TINTED) {
            if (!ICON_SHADOW_PALETTE.isEmpty()) return ICON_SHADOW_PALETTE;
        }
        return ICON_NORMAL_PALETTE;
    }

    private static float[] toOklab(int r8, int g8, int b8) {
        double r = SRGB_TO_LINEAR_LUT[r8 & 0xFF];
        double g = SRGB_TO_LINEAR_LUT[g8 & 0xFF];
        double b = SRGB_TO_LINEAR_LUT[b8 & 0xFF];
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        return new float[]{
                (float) (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s),
                (float) (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s),
                (float) (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
        };
    }

    static float oklabDistance(int r1, int g1, int b1, int r2, int g2, int b2) {
        float[] a = toOklab(r1, g1, b1);
        float[] b = toOklab(r2, g2, b2);
        float dL = a[0] - b[0], dA = a[1] - b[1], dB = a[2] - b[2];
        return (float) Math.sqrt(dL * dL + dA * dA + dB * dB);
    }

    /**
     * Finds the closest chroma-weighted OKLab perceptual RGB match across all native classic &
     * material Bedrock colors plus all (basisEntry * active multiplier) combinations.
     * Evaluates native Bedrock colors first so exact ties keep native Mojang glyphs.
     */
    private static ResolvedMatch findBestMatch(
            List<PaletteEntry> palette, int r, int g, int b, int minSlots, boolean uiMode, boolean mobileUi, boolean classicOnly
    ) {
        if (palette.isEmpty() && minSlots > 0) {
            return null;
        }
        float[] target = toOklab(r, g, b);
        float tL = target[0], tA = target[1], tB = target[2];
        float tChromaSq = tA * tA + tB * tB;
        boolean nearNeutral = tChromaSq < NEUTRAL_CHROMA_SQ;
        float tChroma = nearNeutral ? 0.0f : (float) Math.sqrt(tChromaSq);
        float uA = tChroma > 1e-5f ? tA / tChroma : 0.0f;
        float uB = tChroma > 1e-5f ? tB / tChroma : 0.0f;
        int multCount = (!classicOnly && materialMultipliersEnabled) ? MULTIPLIERS.length : CLASSIC_MULTIPLIER_COUNT;

        PaletteEntry bestEntry = null;
        Multiplier bestMult = MULTIPLIERS[0];
        boolean bestVanilla = true;
        float bestDist = Float.MAX_VALUE;

        // 1. Evaluate all native Bedrock colors (white glyph * §0..§f + material §g..§v) first
        float blackDist = oklabDistSq(tL, tA, tB, tChroma, uA, uB, nearNeutral,
                VANILLA_BLACK.okL, VANILLA_BLACK.okA, VANILLA_BLACK.okB);
        if (blackDist < bestDist) {
            bestDist = blackDist;
            bestMult = VANILLA_BLACK;
        }
        for (int m = 0; m < multCount; m++) {
            Multiplier v = MULTIPLIERS[m];
            if (nearNeutral && (v.okA * v.okA + v.okB * v.okB) > NEUTRAL_CHROMA_SQ) {
                continue;
            }
            float dist = oklabDistSq(tL, tA, tB, tChroma, uA, uB, nearNeutral, v.okL, v.okA, v.okB);
            if (dist < bestDist) {
                bestDist = dist;
                bestMult = v;
                if (dist == 0.0f) {
                    return new ResolvedMatch(null, bestMult, true);
                }
            }
        }

        // 2. Evaluate all (basis * active multipliers) combinations using precomputed OKLab coords
        for (int i = 0; i < palette.size(); i++) {
            PaletteEntry e = palette.get(i);
            if (e.glyphs.length < minSlots) {
                continue;
            }
            boolean smoothstepUi = mobileUi || (uiMode && pcUiMode != PcUiMode.LINEAR);
            boolean pcLinear2dUi = uiMode && !smoothstepUi;
            if ((smoothstepUi || pcLinear2dUi) && !e.uiSmoothstepInvariant) {
                // Skip pure-white-collapsed or pure-black-collapsed palettes on 2D UI (prevents blow-out in Maximized Windowed too).
                continue;
            }
            if (smoothstepUi && !mobileUi && !e.preCompensatedUi
                    && Math.max(e.r, Math.max(e.g, e.b)) < 180 && !(isCornerByte(e.r) && isCornerByte(e.g) && isCornerByte(e.b))) {
                // Never use dim mid-gray linear bases (like N(112,103,112)) on PC 2D UI — keep full-brightness 255-clamped bases!
                continue;
            }
            if (uiMode && pcUiMode == PcUiMode.SAFE
                    && (e.preCompensatedUi || !isCornerByte(e.r) || !isCornerByte(e.g) || !isCornerByte(e.b))) {
                continue;
            }
            // For near-neutral grays & slate-grays, never use tinted basis glyphs (e.g. N(255,255,98) * §9)
            // — stick strictly to neutral white/gray bases so text matches Java cleanly.
            if (nearNeutral && (Math.abs(e.r - e.g) > 16 || Math.abs(e.r - e.b) > 16 || Math.abs(e.g - e.b) > 16)) {
                continue;
            }
            float[] pL = smoothstepUi ? e.mobProdL : e.prodL;
            float[] pA = smoothstepUi ? e.mobProdA : e.prodA;
            float[] pB = smoothstepUi ? e.mobProdB : e.prodB;
            for (int m = 0; m < multCount; m++) {
                if (nearNeutral && (pA[m] * pA[m] + pB[m] * pB[m]) > NEUTRAL_CHROMA_SQ) {
                    continue;
                }
                float dist = oklabDistSq(tL, tA, tB, tChroma, uA, uB, nearNeutral, pL[m], pA[m], pB[m]);
                if (smoothstepUi && uiMode && !mobileUi) {
                    // On Windows PC 2D UI (SMOOTHSTEP primary for Big/Normal Window, with Linear guard for small windows):
                    // Keep strong Smoothstep accuracy so Lore/Tooltip colors match Java (e.g. #5DB5F1 -> #5AB3FF,
                    // #3498DB -> #3296FF) while rejecting severe dark/gray/hue Linear collapses in small windows
                    // (e.g. #FFC107 / #FFD54F shifting to dark orange-red #FF7000, or #E6AA32 shifting to olive #789500).
                    float linDist = oklabDistSq(tL, tA, tB, tChroma, uA, uB, nearNeutral,
                            e.prodL[m], e.prodA[m], e.prodB[m]);
                    dist = 0.88f * dist + 0.12f * linDist;
                    float linDarkDrop = tL - e.prodL[m];
                    if (linDarkDrop > 0.16f) {
                        float ex = linDarkDrop - 0.16f;
                        dist += 1.80f * ex * ex;
                    }
                    float linChromaSq = e.prodA[m] * e.prodA[m] + e.prodB[m] * e.prodB[m];
                    if (tChroma >= 0.08f && linChromaSq < 0.035f * 0.035f) {
                        dist += 0.05f;
                    }
                } else if (pcLinear2dUi) {
                    float ssDist = oklabDistSq(tL, tA, tB, tChroma, uA, uB, nearNeutral,
                            e.mobProdL[m], e.mobProdA[m], e.mobProdB[m]);
                    float ssWeight = classicOnly ? 0.10f : 0.22f;
                    dist = (1.0f - ssWeight) * dist + ssWeight * ssDist;
                }
                if (dist < bestDist - 1e-6f) {
                    bestDist = dist;
                    bestEntry = e;
                    bestMult = MULTIPLIERS[m];
                    bestVanilla = false;
                    if (dist == 0.0f && !pcLinear2dUi && !(smoothstepUi && uiMode && !mobileUi)) {
                        return new ResolvedMatch(bestEntry, bestMult, false);
                    }
                }
            }
        }

        return new ResolvedMatch(bestEntry, bestMult, bestVanilla);
    }

    private static float oklabDistSq(
            float tL, float tA, float tB, float tChroma, float uA, float uB, boolean nearNeutral,
            float cL, float cA, float cB
    ) {
        float dL = tL - cL;
        float dA = tA - cA;
        float dB = tB - cB;
        if (nearNeutral) {
            return NEUTRAL_L_WEIGHT * dL * dL + NEUTRAL_C_WEIGHT * (dA * dA + dB * dB);
        }
        float dRad = dA * uA + dB * uB;
        float dTan = -dA * uB + dB * uA;
        float cRad = tChroma - dRad;
        float dist = OKLAB_L_WEIGHT * dL * dL + OKLAB_C_WEIGHT * dRad * dRad + OKLAB_H_WEIGHT * dTan * dTan;
        // Never pick a >30°-off-hue tint (e.g. mint green UN(192,236,172) stealing cream yellow #FFF4CC,
        // or warm beige §h stealing cool pale green/blue)
        float absTan = Math.abs(dTan);
        float maxAllowedTan = 0.58f * Math.max(0.0f, cRad);
        if (tChroma >= 0.028f && absTan > maxAllowedTan) {
            float offHue = absTan - maxAllowedTan;
            dist += 6.50f * offHue * offHue;
        }
        // Guard soft pastel gradients against spiking into neon oversaturated colors
        if (tChroma < 0.14f && cRad > tChroma + 0.015f) {
            float over = cRad - (tChroma + 0.015f);
            dist += 1.80f * over * over;
        }
        // Guard colored pastels against collapsing into dead beige/iron/gray (§h / §i / §7)
        if (tChroma >= 0.042f && cRad < 0.55f * tChroma) {
            float def = 0.55f * tChroma - cRad;
            dist += 14.0f * def * def;
        }
        // Never allow near-achromatic beige/gray (§h, §i, §7, §f) to steal clearly chromatic colors (e.g. #FFE680)
        if (tChroma >= 0.075f && (cA * cA + cB * cB) < 0.035f * 0.035f) {
            dist += 0.25f;
        }
        // Guard bright pastels (tL >= 0.86, e.g. #C9E6FA, #FFF4CC) against collapsing into dark muddy gray/beige
        if (tL >= 0.86f && dL > 0.09f) {
            float darkDrop = dL - 0.09f;
            dist += 14.0f * darkDrop * darkDrop;
        }
        return dist;
    }

    private static ResolvedMatch resolveCached(
            int kindId, List<PaletteEntry> palette, int r, int g, int b, int minSlots, boolean uiMode, boolean mobileUi, boolean classicOnly
    ) {
        int key = (kindId << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        ResolvedMatch cached = MATCH_CACHE.get(key);
        if (cached != null) {
            CACHE_HITS.increment();
            ResolvedMatch res = cached == EMPTY_SENTINEL ? null : cached;
            if (uiMode) {
                recordLiveUiColor(r, g, b, false, true, mobileUi, classicOnly, res);
            }
            if (debugLogger != null) {
                logDebugMatch("TEXT", r, g, b, false, minSlots, uiMode, mobileUi, classicOnly, res);
            }
            return res;
        }
        CACHE_MISSES.increment();
        ServerRgbOptimizer opt = rgbOptimizer;
        if (opt != null) {
            opt.recordLiveColor(r, g, b);
        }
        ResolvedMatch computed = findBestMatch(palette, r, g, b, minSlots, uiMode, mobileUi, classicOnly);
        if (MATCH_CACHE.size() >= MAX_CACHE_ENTRIES) {
            MATCH_CACHE.clear();
        }
        MATCH_CACHE.put(key, computed != null ? computed : EMPTY_SENTINEL);
        if (uiMode) {
            recordLiveUiColor(r, g, b, false, true, mobileUi, classicOnly, computed);
        }
        logDebugMatch("TEXT", r, g, b, false, minSlots, uiMode, mobileUi, classicOnly, computed);
        return computed;
    }

    private static ResolvedMatch resolveTextMatch(
            int r, int g, int b, boolean bold, HologramShadowMapper.ShadowMode shadowMode,
            int minSlots, boolean uiMode, boolean mobileUi
    ) {
        return resolveTextMatch(r, g, b, bold, shadowMode, minSlots, uiMode, mobileUi, false);
    }

    private static ResolvedMatch resolveTextMatch(
            int r, int g, int b, boolean bold, HologramShadowMapper.ShadowMode shadowMode,
            int minSlots, boolean uiMode, boolean mobileUi, boolean classicOnly
    ) {
        int kind;
        boolean shadowed = (shadowMode != HologramShadowMapper.ShadowMode.NONE);
        // CRITICAL (verified from live PC screenshots & MCPE-239643):
        //   - Mobile/Console AND Windows PC normal/large/fullscreen windows (GUI Scale >= 3) apply
        //     smoothstep(0.3, 0.5, c) on 2D UI -> pc-ui-mode=smoothstep (default) uses UN/UB palettes.
        //   - Tiny Windows PC windows (GUI Scale <= 2) render 2D UI linearly -> pc-ui-mode=linear.
        //   - pc-ui-mode=safe restricts 2D UI to {0, 255} corners × native § codes (100% resize-immune).
        PcUiMode mode = pcUiMode;
        boolean cleanUi = uiMode && !shadowed;
        boolean effUi = cleanUi && (mode != PcUiMode.LINEAR || mobileUi);
        boolean effMobUi = cleanUi && mobileUi;
        if (shadowMode == HologramShadowMapper.ShadowMode.BLACK) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_BLACK_BOLD_120 : KIND_BLACK_BOLD_94)
                    : (minSlots >= 120 ? KIND_BLACK_NORMAL_120 : KIND_BLACK_NORMAL_94);
        } else if (shadowed) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_SHADOW_BOLD_120 : KIND_SHADOW_BOLD_94)
                    : (minSlots >= 120 ? KIND_SHADOW_NORMAL_120 : KIND_SHADOW_NORMAL_94);
        } else if (effMobUi && classicOnly) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_MOB_TOOLTIP_BOLD_120 : KIND_MOB_TOOLTIP_BOLD_94)
                    : (minSlots >= 120 ? KIND_MOB_TOOLTIP_NORMAL_120 : KIND_MOB_TOOLTIP_NORMAL_94);
        } else if (effUi && classicOnly) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_TOOLTIP_BOLD_120 : KIND_TOOLTIP_BOLD_94)
                    : (minSlots >= 120 ? KIND_TOOLTIP_NORMAL_120 : KIND_TOOLTIP_NORMAL_94);
        } else if (effMobUi) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_MOB_UI_BOLD_120 : KIND_MOB_UI_BOLD_94)
                    : (minSlots >= 120 ? KIND_MOB_UI_NORMAL_120 : KIND_MOB_UI_NORMAL_94);
        } else if (classicOnly) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_TOOLTIP_LIN_BOLD_120 : KIND_TOOLTIP_LIN_BOLD_94)
                    : (minSlots >= 120 ? KIND_TOOLTIP_LIN_NORMAL_120 : KIND_TOOLTIP_LIN_NORMAL_94);
        } else if (effUi) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_UI_BOLD_120 : KIND_UI_BOLD_94)
                    : (minSlots >= 120 ? KIND_UI_NORMAL_120 : KIND_UI_NORMAL_94);
        } else if (cleanUi) {
            kind = bold
                    ? (minSlots >= 120 ? KIND_UI_LIN_BOLD_120 : KIND_UI_LIN_BOLD_94)
                    : (minSlots >= 120 ? KIND_UI_LIN_NORMAL_120 : KIND_UI_LIN_NORMAL_94);
        } else {
            kind = bold
                    ? (minSlots >= 120 ? KIND_BOLD_120 : KIND_BOLD_94)
                    : (minSlots >= 120 ? KIND_NORMAL_120 : KIND_NORMAL_94);
        }
        if (!bold && minSlots < 120) {
            return resolveCached(kind, selectPalette(false, shadowMode, effUi), r, g, b, minSlots, cleanUi, effMobUi, classicOnly);
        }
        int key = (kind << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        ResolvedMatch cached = MATCH_CACHE.get(key);
        if (cached != null) {
            CACHE_HITS.increment();
            ResolvedMatch res = cached == EMPTY_SENTINEL ? null : cached;
            if (effUi) {
                recordLiveUiColor(r, g, b, bold, true, effMobUi, classicOnly, res);
            }
            if (debugLogger != null) {
                logDebugMatch("TEXT", r, g, b, bold, minSlots, effUi, effMobUi, classicOnly, res);
            }
            return res;
        }
        CACHE_MISSES.increment();

        List<PaletteEntry> targetPalette = selectPalette(bold, shadowMode, effUi);
        // Align both Bold (94/120) and Small Caps (120) to Normal ASCII (94) so titles, ASCII words,
        // and Small Caps words (e.g. /ʙᴜʏ) sharing the same hex color stay visually unified.
        ResolvedMatch refMatch = resolveTextMatch(r, g, b, false, shadowMode, 94, uiMode, mobileUi, classicOnly);
        ResolvedMatch computed = alignToReferenceMatch(
                targetPalette, refMatch, r, g, b, minSlots, cleanUi, effMobUi, bold && minSlots < 120, classicOnly
        );

        if (MATCH_CACHE.size() >= MAX_CACHE_ENTRIES) {
            MATCH_CACHE.clear();
        }
        MATCH_CACHE.put(key, computed != null ? computed : EMPTY_SENTINEL);
        if (effUi) {
            recordLiveUiColor(r, g, b, bold, true, effMobUi, classicOnly, computed);
        }
        logDebugMatch("TEXT", r, g, b, bold, minSlots, effUi, effMobUi, classicOnly, computed);
        return computed;
    }

    /**
     * Aligns a secondary palette (Bold or Icon) to the Normal text match for the same RGB so
     * bold titles, icons (①..⑩, ★, →), and normal text/numbers of the same hex color stay visually unified.
     */
    private static ResolvedMatch alignToReferenceMatch(
            List<PaletteEntry> targetPalette, ResolvedMatch refMatch,
            int r, int g, int b, int reqSlots, boolean cleanUi, boolean effMobUi, boolean blendGradientTarget, boolean classicOnly
    ) {
        boolean smoothstepUi = effMobUi || (cleanUi && pcUiMode != PcUiMode.LINEAR);
        if (refMatch != null) {
            if (refMatch.vanilla) {
                return new ResolvedMatch(null, refMatch.mult, true);
            }
            if (refMatch.entry != null) {
                PaletteEntry te = refMatch.entry;
                for (int i = 0; i < targetPalette.size(); i++) {
                    PaletteEntry pe = targetPalette.get(i);
                    if (pe.glyphs.length >= reqSlots
                            && (!cleanUi || pe.uiSmoothstepInvariant)
                            && (!(cleanUi && pcUiMode == PcUiMode.SAFE)
                                    || (!pe.preCompensatedUi && isCornerByte(pe.r) && isCornerByte(pe.g) && isCornerByte(pe.b)))
                            && pe.r == te.r && pe.g == te.g && pe.b == te.b) {
                        return new ResolvedMatch(pe, refMatch.mult, false);
                    }
                }
                int sr = smoothstepUi ? te.smoothR : te.rawR;
                int sg = smoothstepUi ? te.smoothG : te.rawG;
                int sb = smoothstepUi ? te.smoothB : te.rawB;
                int tr = (sr * refMatch.mult.r) / 255;
                int tg = (sg * refMatch.mult.g) / 255;
                int tb = (sb * refMatch.mult.b) / 255;
                if (blendGradientTarget) {
                    tr = (tr + r) >> 1;
                    tg = (tg + g) >> 1;
                    tb = (tb + b) >> 1;
                }
                ResolvedMatch matched = findBestMatch(targetPalette, tr, tg, tb, reqSlots, cleanUi, effMobUi, classicOnly);
                if (matched != null) {
                    return matched;
                }
            }
        }
        return findBestMatch(targetPalette, r, g, b, reqSlots, cleanUi, effMobUi, classicOnly);
    }

    private static ResolvedMatch resolveIconMatch(
            int r, int g, int b, HologramShadowMapper.ShadowMode shadowMode, int minSlots, boolean uiMode, boolean mobileUi, boolean classicOnly
    ) {
        PcUiMode mode = pcUiMode;
        boolean cleanUi = uiMode && shadowMode == HologramShadowMapper.ShadowMode.NONE;
        boolean effUi = cleanUi && (mode != PcUiMode.LINEAR || mobileUi);
        boolean effMobUi = cleanUi && mobileUi;
        boolean need50 = (minSlots >= 30);
        int reqSlots = need50 ? 50 : 1;
        int kind = switch (shadowMode) {
            case BLACK -> need50 ? KIND_ICON_BLACK_50 : KIND_ICON_BLACK;
            case TINTED -> need50 ? KIND_ICON_TINTED_50 : KIND_ICON_TINTED;
            case NONE -> (effMobUi && classicOnly)
                    ? (need50 ? KIND_MOB_TOOLTIP_ICON_NORMAL_50 : KIND_MOB_TOOLTIP_ICON_NORMAL)
                    : ((effUi && classicOnly)
                            ? (need50 ? KIND_TOOLTIP_ICON_NORMAL_50 : KIND_TOOLTIP_ICON_NORMAL)
                            : (effMobUi
                                    ? (need50 ? KIND_MOB_UI_ICON_NORMAL_50 : KIND_MOB_UI_ICON_NORMAL)
                                    : (classicOnly
                                            ? (need50 ? KIND_TOOLTIP_LIN_ICON_NORMAL_50 : KIND_TOOLTIP_LIN_ICON_NORMAL)
                                            : (effUi
                                                    ? (need50 ? KIND_UI_ICON_NORMAL_50 : KIND_UI_ICON_NORMAL)
                                                    : (cleanUi
                                                            ? (need50 ? KIND_UI_LIN_ICON_NORMAL_50 : KIND_UI_LIN_ICON_NORMAL)
                                                            : (need50 ? KIND_ICON_NORMAL_50 : KIND_ICON_NORMAL))))));
        };
        int key = (kind << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        ResolvedMatch cached = MATCH_CACHE.get(key);
        if (cached != null) {
            CACHE_HITS.increment();
            return cached == EMPTY_SENTINEL ? null : cached;
        }
        CACHE_MISSES.increment();

        List<PaletteEntry> iconPalette = selectIconPalette(shadowMode);
        ResolvedMatch computed = null;
        // Prefer an exact baked icon palette match (within +-2/255 per channel, using §f white multiplier)
        // so exact 3D hologram icons (e.g. #E6E632 crate stars & #39390C shadows) render 1:1 with Java
        // instead of snapping to vanilla §e / §8 / §c approximations.
        if (!cleanUi && !effMobUi) {
            for (int i = 0; i < iconPalette.size(); i++) {
                PaletteEntry pe = iconPalette.get(i);
                if (pe.glyphs.length >= reqSlots
                        && Math.abs(pe.r - r) <= 2 && Math.abs(pe.g - g) <= 2 && Math.abs(pe.b - b) <= 2) {
                    computed = new ResolvedMatch(pe, MULTIPLIERS[0], false);
                    break;
                }
            }
        }
        if (computed == null) {
            ResolvedMatch textMatch = resolveTextMatch(r, g, b, false, shadowMode, 94, uiMode, mobileUi, classicOnly);
            computed = alignToReferenceMatch(iconPalette, textMatch, r, g, b, reqSlots, cleanUi, effMobUi, false, classicOnly);
        }

        if (MATCH_CACHE.size() >= MAX_CACHE_ENTRIES) {
            MATCH_CACHE.clear();
        }
        MATCH_CACHE.put(key, computed != null ? computed : EMPTY_SENTINEL);
        logDebugMatch("ICON", r, g, b, false, reqSlots, effUi, effMobUi, classicOnly, computed);
        return computed;
    }

    private static ResolvedMatch resolveVanillaOnly(int r, int g, int b, boolean classicOnly) {
        return resolveCached(
                classicOnly ? KIND_VANILLA_CLASSIC_ONLY : KIND_VANILLA_ONLY,
                List.of(), r, g, b, 0, false, false, classicOnly
        );
    }

    public static String remapLegacyHexInString(String text, boolean inheritedBold) {
        return remapLegacyHexInString(text, inheritedBold, HologramShadowMapper.ShadowMode.NONE, false);
    }

    public static String remapLegacyHexInString(String text, boolean inheritedBold, boolean shadowed) {
        return remapLegacyHexInString(
                text, inheritedBold,
                shadowed ? HologramShadowMapper.ShadowMode.TINTED : HologramShadowMapper.ShadowMode.NONE,
                false
        );
    }

    public static String remapLegacyHexInString(
            String text, boolean inheritedBold, HologramShadowMapper.ShadowMode shadowMode
    ) {
        return remapLegacyHexInString(text, inheritedBold, shadowMode, false);
    }

    public static String remapLegacyHexInString(
            String text, boolean inheritedBold, HologramShadowMapper.ShadowMode shadowMode, boolean uiMode
    ) {
        return remapLegacyHexInString(text, inheritedBold, shadowMode, uiMode, false);
    }

    private static boolean hasSmallCapInHexRun(String text, int start) {
        int len = text.length();
        for (int i = start; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'x' || code == 'r' || isBedrockColorCode(code)) {
                    break;
                }
                i++;
                continue;
            }
            if (GlyphTables.getSmallCapIndex(c) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAnySmallCap(String content) {
        for (int i = 0, len = content.length(); i < len; i++) {
            if (GlyphTables.getSmallCapIndex(content.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    public static String remapLegacyHexInString(
            String text, boolean inheritedBold, HologramShadowMapper.ShadowMode shadowMode, boolean uiMode, boolean mobileUi
    ) {
        return remapLegacyHexInString(text, inheritedBold, shadowMode, uiMode, mobileUi, false);
    }

    public static String remapLegacyHexInString(
            String text, boolean inheritedBold, HologramShadowMapper.ShadowMode shadowMode, boolean uiMode, boolean mobileUi, boolean classicOnly
    ) {
        if (text == null || text.length() < 14 || text.indexOf('\u00A7') < 0 || NORMAL_PALETTE.isEmpty()) {
            return text;
        }
        if (!containsLegacyHex(text)) {
            return text;
        }

        boolean shadowed = (shadowMode != HologramShadowMapper.ShadowMode.NONE);
        int len = text.length();
        StringBuilder sb = new StringBuilder(len + 32);
        boolean bold = inheritedBold;
        boolean inCustomRgb = false;
        int curR = 255, curG = 255, curB = 255;
        ResolvedMatch curAscii = null;
        boolean curAsciiResolved = false;
        ResolvedMatch curSc = null;
        boolean curScResolved = false;
        ResolvedMatch curIcon = null;
        boolean curIconResolved = false;
        ResolvedMatch curIcon50 = null;
        boolean curIcon50Resolved = false;
        boolean curRunHasSmallCaps = false;
        String curRawHex = "";
        boolean italic = false;
        boolean obfuscated = false;
        char lastEmittedColor = 0;
        boolean lastEmittedBold = false;
        boolean lastEmittedItalic = false;
        boolean lastEmittedObfuscated = false;

        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    int rgb = parseLegacyHexAt(text, i);
                    if (rgb >= 0) {
                        int r = (rgb >> 16) & 0xFF;
                        int g = (rgb >> 8) & 0xFF;
                        int b = rgb & 0xFF;
                        bold = false;
                        italic = false;
                        obfuscated = false;
                        curRawHex = text.substring(i, i + 14);
                        if (isCustomRgb(r, g, b)) {
                            inCustomRgb = true;
                            curR = r;
                            curG = g;
                            curB = b;
                            curAscii = null;
                            curAsciiResolved = false;
                            curSc = null;
                            curScResolved = false;
                            curIcon = null;
                            curIconResolved = false;
                            curIcon50 = null;
                            curIcon50Resolved = false;
                            curRunHasSmallCaps = hasSmallCapInHexRun(text, i + 14);
                        } else {
                            inCustomRgb = false;
                            lastEmittedColor = 0;
                            lastEmittedBold = false;
                            lastEmittedItalic = false;
                            lastEmittedObfuscated = false;
                            char classic = findClassicCode(r, g, b);
                            if (classic != 0) {
                                sb.append('\u00A7').append(classic);
                            } else {
                                sb.append(curRawHex);
                            }
                        }
                        i += 14;
                        continue;
                    }
                }

                if (code == 'l') {
                    bold = true;
                    if (inCustomRgb) {
                        curAscii = null;
                        curAsciiResolved = false;
                        curSc = null;
                        curScResolved = false;
                        i += 2;
                        continue;
                    }
                } else if (code == 'o') {
                    italic = true;
                    if (inCustomRgb) {
                        i += 2;
                        continue;
                    }
                } else if (code == 'k') {
                    obfuscated = true;
                    if (inCustomRgb) {
                        i += 2;
                        continue;
                    }
                } else if (code == 'r' || isBedrockColorCode(code)) {
                    bold = false;
                    italic = false;
                    obfuscated = false;
                    inCustomRgb = false;
                    lastEmittedColor = 0;
                    lastEmittedBold = false;
                    lastEmittedItalic = false;
                    lastEmittedObfuscated = false;
                }
                sb.append(c).append(text.charAt(i + 1));
                i += 2;
                continue;
            }

            if (inCustomRgb) {
                int slot = getSlotIndex(c);
                int symIdx = (slot < 0) ? getSymbolIndex(c) : -1;
                ResolvedMatch match = null;
                char mapped = 0;
                if (slot >= 0) {
                    if (slot < 94 && !curRunHasSmallCaps) {
                        if (!curAsciiResolved) {
                            curAscii = resolveTextMatch(curR, curG, curB, bold, shadowMode, 94, uiMode, mobileUi, classicOnly);
                            curAsciiResolved = true;
                        }
                        match = curAscii;
                    } else {
                        if (!curScResolved) {
                            if (curAsciiResolved && curAscii != null
                                    && (curAscii.vanilla || curAscii.entry.glyphs.length >= 120)) {
                                curSc = curAscii;
                            } else {
                                curSc = resolveTextMatch(curR, curG, curB, bold, shadowMode, 120, uiMode, mobileUi, classicOnly);
                            }
                            curScResolved = true;
                        }
                        match = curSc;
                    }
                    if (match != null && !match.vanilla && slot < match.entry.glyphs.length) {
                        mapped = match.entry.glyphs[slot];
                    }
                } else if (symIdx >= 0) {
                    if (symIdx >= 30) {
                        if (!curIcon50Resolved) {
                            curIcon50 = resolveIconMatch(curR, curG, curB, shadowMode, 50, uiMode, mobileUi, classicOnly);
                            curIcon50Resolved = true;
                        }
                        match = curIcon50;
                    } else {
                        if (!curIconResolved) {
                            curIcon = resolveIconMatch(curR, curG, curB, shadowMode, 1, uiMode, mobileUi, classicOnly);
                            curIconResolved = true;
                        }
                        match = curIcon;
                    }
                    if (match != null && !match.vanilla && symIdx < match.entry.glyphs.length) {
                        mapped = match.entry.glyphs[symIdx];
                    }
                }

                if (match != null && (match.vanilla || mapped != 0)) {
                    char wantColor = match.mult.code;
                    boolean wantBold = match.vanilla && bold;
                    if (lastEmittedColor != wantColor || lastEmittedBold != wantBold
                            || lastEmittedItalic != italic || lastEmittedObfuscated != obfuscated) {
                        if ((lastEmittedItalic && !italic) || (lastEmittedObfuscated && !obfuscated)) {
                            sb.append("\u00A7r");
                        }
                        sb.append('\u00A7').append(wantColor);
                        if (wantBold) {
                            sb.append("\u00A7l");
                        }
                        if (italic) {
                            sb.append("\u00A7o");
                        }
                        if (obfuscated) {
                            sb.append("\u00A7k");
                        }
                        lastEmittedColor = wantColor;
                        lastEmittedBold = wantBold;
                        lastEmittedItalic = italic;
                        lastEmittedObfuscated = obfuscated;
                    }
                    if (match.vanilla) {
                        sb.append(c);
                    } else {
                        sb.append(mapped);
                        if (symIdx >= 0 && i + 1 < len && text.charAt(i + 1) == '\uFE0F') {
                            i++;
                        }
                    }
                } else if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                    if (c == '\n') {
                        lastEmittedColor = 0;
                        lastEmittedBold = false;
                        lastEmittedItalic = false;
                        lastEmittedObfuscated = false;
                    }
                    sb.append(c);
                } else {
                    // Use OKLab neutral-gray-aware Bedrock color fallback instead of raw §x hex so Geyser
                    // never maps neutral grays (e.g. #706770) to pinkish §j on unmapped Unicode symbols.
                    ResolvedMatch fallback = resolveVanillaOnly(curR, curG, curB, classicOnly);
                    char wantColor = (fallback != null) ? fallback.mult.code : 'x';
                    if (lastEmittedColor != wantColor || lastEmittedBold != bold
                            || lastEmittedItalic != italic || lastEmittedObfuscated != obfuscated) {
                        if ((lastEmittedItalic && !italic) || (lastEmittedObfuscated && !obfuscated)) {
                            sb.append("\u00A7r");
                        }
                        if (wantColor == 'x') {
                            sb.append(curRawHex);
                        } else {
                            sb.append('\u00A7').append(wantColor);
                        }
                        if (bold) {
                            sb.append("\u00A7l");
                        }
                        if (italic) {
                            sb.append("\u00A7o");
                        }
                        if (obfuscated) {
                            sb.append("\u00A7k");
                        }
                        lastEmittedColor = wantColor;
                        lastEmittedBold = bold;
                        lastEmittedItalic = italic;
                        lastEmittedObfuscated = obfuscated;
                    }
                    sb.append(c);
                }
            } else {
                sb.append(c);
            }
            i++;
        }

        // Never leave a Bedrock material color code (Â§g..Â§v) dangling at the end of a string:
        // Geyser deduplicates adjacent WHITE Adventure components, which would otherwise bleed
        // the material color into the next sibling (e.g. Â§h leaking beige into white "Team ").
        if (isMaterialColorCode(lastEmittedColor)) {
            sb.append("\u00A7f");
        }

        return sb.toString();
    }

    public static Component remapAdventureRgbText(
            String content,
            Style originalStyle,
            TextColor effectiveColor,
            boolean effectiveBold
    ) {
        return remapAdventureRgbText(content, originalStyle, effectiveColor, effectiveBold, HologramShadowMapper.ShadowMode.NONE, false);
    }

    public static Component remapAdventureRgbText(
            String content,
            Style originalStyle,
            TextColor effectiveColor,
            boolean effectiveBold,
            boolean shadowed
    ) {
        return remapAdventureRgbText(
                content, originalStyle, effectiveColor, effectiveBold,
                shadowed ? HologramShadowMapper.ShadowMode.TINTED : HologramShadowMapper.ShadowMode.NONE,
                false
        );
    }

    public static Component remapAdventureRgbText(
            String content,
            Style originalStyle,
            TextColor effectiveColor,
            boolean effectiveBold,
            HologramShadowMapper.ShadowMode shadowMode
    ) {
        return remapAdventureRgbText(content, originalStyle, effectiveColor, effectiveBold, shadowMode, false);
    }

    public static Component remapAdventureRgbText(
            String content,
            Style originalStyle,
            TextColor effectiveColor,
            boolean effectiveBold,
            HologramShadowMapper.ShadowMode shadowMode,
            boolean uiMode
    ) {
        return remapAdventureRgbText(content, originalStyle, effectiveColor, effectiveBold, shadowMode, uiMode, false);
    }

    public static Component remapAdventureRgbText(
            String content,
            Style originalStyle,
            TextColor effectiveColor,
            boolean effectiveBold,
            HologramShadowMapper.ShadowMode shadowMode,
            boolean uiMode,
            boolean mobileUi
    ) {
        return remapAdventureRgbText(content, originalStyle, effectiveColor, effectiveBold, shadowMode, uiMode, mobileUi, false);
    }

    public static Component remapAdventureRgbText(
            String content,
            Style originalStyle,
            TextColor effectiveColor,
            boolean effectiveBold,
            HologramShadowMapper.ShadowMode shadowMode,
            boolean uiMode,
            boolean mobileUi,
            boolean classicOnly
    ) {
        if (content == null || content.isEmpty() || NORMAL_PALETTE.isEmpty()) {
            return null;
        }
        if (!isCustomRgb(effectiveColor)) {
            return null;
        }
        if (originalStyle.font() != null && !"minecraft:default".equals(originalStyle.font().asString())) {
            return null;
        }

        boolean shadowed = (shadowMode != HologramShadowMapper.ShadowMode.NONE);
        boolean styleItalic = originalStyle.decoration(TextDecoration.ITALIC) == TextDecoration.State.TRUE;
        boolean styleObf = originalStyle.decoration(TextDecoration.OBFUSCATED) == TextDecoration.State.TRUE;
        String extraDecorPrefix = (styleItalic ? "\u00A7o" : "") + (styleObf ? "\u00A7k" : "");
        int r = effectiveColor.red(), g = effectiveColor.green(), b = effectiveColor.blue();

        ResolvedMatch asciiMatch = null;
        boolean asciiResolved = false;
        ResolvedMatch scMatch = null;
        boolean scResolved = false;
        ResolvedMatch iconMatch = null;
        boolean iconResolved = false;
        ResolvedMatch icon50Match = null;
        boolean icon50Resolved = false;
        boolean hasSmallCaps = containsAnySmallCap(content);

        int len = content.length();
        List<Component> parts = null;
        StringBuilder run = new StringBuilder(len);
        Style runStyle = null;
        String runPrefix = "";
        boolean anyMapped = false;

        for (int i = 0; i < len; i++) {
            char c = content.charAt(i);
            int slot = getSlotIndex(c);
            int symIdx = (slot < 0) ? getSymbolIndex(c) : -1;

            ResolvedMatch match = null;
            char outChar = c;
            Style charStyle = originalStyle;
            String charPrefix = "";
            boolean mappedThis = false;

            if (slot >= 0) {
                if (slot < 94 && !hasSmallCaps) {
                    if (!asciiResolved) {
                        asciiMatch = resolveTextMatch(r, g, b, effectiveBold, shadowMode, 94, uiMode, mobileUi, classicOnly);
                        asciiResolved = true;
                    }
                    match = asciiMatch;
                } else {
                    if (!scResolved) {
                        if (asciiResolved && asciiMatch != null
                                && (asciiMatch.vanilla || asciiMatch.entry.glyphs.length >= 120)) {
                            scMatch = asciiMatch;
                        } else {
                            scMatch = resolveTextMatch(r, g, b, effectiveBold, shadowMode, 120, uiMode, mobileUi, classicOnly);
                        }
                        scResolved = true;
                    }
                    match = scMatch;
                }
            } else if (symIdx >= 0) {
                if (symIdx >= 30) {
                    if (!icon50Resolved) {
                        icon50Match = resolveIconMatch(r, g, b, shadowMode, 50, uiMode, mobileUi, classicOnly);
                        icon50Resolved = true;
                    }
                    match = icon50Match;
                } else {
                    if (!iconResolved) {
                        iconMatch = resolveIconMatch(r, g, b, shadowMode, 1, uiMode, mobileUi, classicOnly);
                        iconResolved = true;
                    }
                    match = iconMatch;
                }
            }

            if (match != null) {
                if (match.vanilla) {
                    mappedThis = true;
                    char mapped = 0;
                    if (shadowed) {
                        mapped = HologramShadowMapper.mapChar(c, effectiveBold, shadowMode);
                    } else if (effectiveBold) {
                        mapped = BoldAsciiMapper.mapBoldChar(c);
                    }
                    outChar = (mapped != 0) ? mapped : c;
                    boolean clearBold = effectiveBold && (shadowed || outChar != c);
                    if (match.mult.material) {
                        charStyle = originalStyle.color(NamedTextColor.WHITE);
                        if (clearBold) {
                            charStyle = charStyle.decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                            charPrefix = "\u00A7" + match.mult.code + extraDecorPrefix;
                        } else if (effectiveBold) {
                            charPrefix = "\u00A7" + match.mult.code + "\u00A7l" + extraDecorPrefix;
                        } else {
                            charPrefix = "\u00A7" + match.mult.code + extraDecorPrefix;
                        }
                    } else {
                        charStyle = originalStyle.color(match.mult.color);
                        if (clearBold) {
                            charStyle = charStyle.decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                        }
                    }
                    if (symIdx >= 0 && shadowed && i + 1 < len && content.charAt(i + 1) == '\uFE0F') {
                        i++;
                    }
                } else {
                    int idx = (slot >= 0) ? slot : symIdx;
                    if (idx < match.entry.glyphs.length) {
                        outChar = match.entry.glyphs[idx];
                        mappedThis = true;
                        if (match.mult.material) {
                            charStyle = originalStyle.color(NamedTextColor.WHITE);
                            charPrefix = "\u00A7" + match.mult.code + extraDecorPrefix;
                        } else {
                            charStyle = originalStyle.color(match.mult.color);
                        }
                        if (effectiveBold) {
                            charStyle = charStyle.decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                        }
                        if (symIdx >= 0 && i + 1 < len && content.charAt(i + 1) == '\uFE0F') {
                            i++;
                        }
                    }
                }
            } else if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                if (runStyle != null) {
                    charStyle = runStyle;
                    charPrefix = runPrefix;
                } else {
                    // Preserve leading whitespace neutrally without triggering fallback or splitting components
                    run.append(c);
                    continue;
                }
            } else {
                // Fallback for any unmapped Unicode character inside a custom RGB component:
                // resolve via OKLab neutral-gray-aware matcher so Geyser never turns grays into pinkish §j.
                if (shadowed) {
                    char symMapped = HologramShadowMapper.mapSymbol(c, shadowMode);
                    if (symMapped != 0) {
                        outChar = symMapped;
                        if (i + 1 < len && content.charAt(i + 1) == '\uFE0F') {
                            i++;
                        }
                    }
                }
                ResolvedMatch fallback = resolveVanillaOnly(r, g, b, classicOnly);
                if (fallback != null) {
                    mappedThis = true;
                    if (fallback.mult.material) {
                        charStyle = originalStyle.color(NamedTextColor.WHITE);
                        charPrefix = "\u00A7" + fallback.mult.code + (effectiveBold ? "\u00A7l" : "") + extraDecorPrefix;
                    } else {
                        charStyle = originalStyle.color(fallback.mult.color);
                    }
                }
            }

            if (mappedThis) {
                anyMapped = true;
            }

            if (runStyle != null && (!Objects.equals(charStyle, runStyle) || !runPrefix.equals(charPrefix))) {
                if (parts == null) {
                    parts = new ArrayList<>(2);
                }
                // Reset back to Â§f after any material color run (Â§g..Â§v) so Geyser's WHITE deduplication
                // never bleeds the material color into the next sibling Adventure component!
                parts.add(Component.text(runPrefix.isEmpty() ? run.toString() : (runPrefix + run + "\u00A7f"), runStyle));
                run.setLength(0);
            }
            runStyle = charStyle;
            runPrefix = charPrefix;
            run.append(outChar);
        }

        if (!anyMapped) {
            return null;
        }
        String finalText = runPrefix.isEmpty() ? run.toString() : (runPrefix + run + "\u00A7f");
        if (parts == null) {
            return Component.text(finalText, runStyle);
        }
        if (run.length() > 0) {
            parts.add(Component.text(finalText, runStyle));
        }
        return Component.empty().style(originalStyle).children(parts);
    }

    private static int parseLegacyHexAt(String text, int start) {
        if (start + 13 >= text.length()) {
            return -1;
        }
        int val = 0;
        for (int k = 0; k < 6; k++) {
            if (text.charAt(start + 2 + k * 2) != '\u00A7') {
                return -1;
            }
            int hex = Character.digit(text.charAt(start + 3 + k * 2), 16);
            if (hex < 0) {
                return -1;
            }
            val = (val << 4) | hex;
        }
        return val;
    }

    private static Multiplier findMultiplierByCode(char code) {
        if (code == '0') {
            return VANILLA_BLACK;
        }
        for (Multiplier m : MULTIPLIERS) {
            if (m.code == code) {
                return m;
            }
        }
        return null;
    }

    public static String toBlackShadowDebugText(String fgText) {
        if (fgText == null || fgText.isEmpty()) {
            return "";
        }
        int len = fgText.length();
        StringBuilder sb = new StringBuilder(len + 8);
        sb.append("\u00A70");
        int i = 0;
        while (i < len) {
            char c = fgText.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(fgText.charAt(i + 1));
                if (code == 'x' && i + 13 < len && parseLegacyHexAt(fgText, i) >= 0) {
                    sb.append("\u00A70");
                    i += 14;
                    continue;
                }
                if (isBedrockColorCode(code)) {
                    sb.append("\u00A70");
                    i += 2;
                    continue;
                }
                if (code == 'r') {
                    sb.append("\u00A7r\u00A70");
                    i += 2;
                    continue;
                }
                sb.append(c).append(fgText.charAt(i + 1));
                i += 2;
                continue;
            }
            sb.append(c);
            if (c == '\n') {
                sb.append("\u00A70");
            }
            i++;
        }
        return sb.toString();
    }

    public record SingleColorShadow(String text, int r, int g, int b) {
    }

    /**
     * Fast-path for single-color DebugText holograms (e.g. {@code §7§lRTP END}, {@code §4§lRTP NETHER},
     * {@code §e↓ Jump to RTP ↓}): strips inline color codes (preserving {@code §l}/{@code §o}/{@code §k})
     * so Bedrock's 24-bit {@code DebugText.setColor(...)} renders the exact Java 25% shadow RGB
     * (e.g. exact {@code (42, 42, 42)} for gray instead of palette approximation).
     * Returns {@code null} for multi-color lines, baked emojis, sprites, or RGB palette glyphs.
     */
    public static SingleColorShadow extractSingleColorShadow(
            String fgText, int baseR, int baseG, int baseB, int explicitShadowRgb
    ) {
        if (fgText == null || fgText.isEmpty()) {
            return null;
        }
        int len = fgText.length();
        StringBuilder out = new StringBuilder(len);
        int curR = baseR, curG = baseG, curB = baseB;
        int seenRgb = -1;
        boolean curBold = false;
        boolean curItalic = false;
        boolean curObf = false;
        boolean emittedBold = false;
        boolean emittedItalic = false;
        boolean emittedObf = false;

        int i = 0;
        while (i < len) {
            char c = fgText.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(fgText.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    int rgb = parseLegacyHexAt(fgText, i);
                    if (rgb >= 0) {
                        curR = (rgb >> 16) & 0xFF;
                        curG = (rgb >> 8) & 0xFF;
                        curB = rgb & 0xFF;
                        curBold = false;
                        curItalic = false;
                        curObf = false;
                        i += 14;
                        continue;
                    }
                }
                if (code == 'l') {
                    curBold = true;
                    i += 2;
                    continue;
                }
                if (code == 'o') {
                    curItalic = true;
                    i += 2;
                    continue;
                }
                if (code == 'k') {
                    curObf = true;
                    i += 2;
                    continue;
                }
                if (code == 'r') {
                    curR = baseR;
                    curG = baseG;
                    curB = baseB;
                    curBold = false;
                    curItalic = false;
                    curObf = false;
                    i += 2;
                    continue;
                }
                Multiplier m = findMultiplierByCode(code);
                if (m != null) {
                    curR = m.r;
                    curG = m.g;
                    curB = m.b;
                    curBold = false;
                    curItalic = false;
                    curObf = false;
                    i += 2;
                    continue;
                }
                out.append(c).append(fgText.charAt(i + 1));
                i += 2;
                continue;
            }

            if ((c >= 0xCC00 && c <= 0xD6FF)
                    || (c >= 0x9000 && c <= 0x9AFF)
                    || (c >= 0x9C00 && c <= 0x9CFF)
                    || REVERSE_GLYPHS[c & 0xFFFF] != null) {
                return null;
            }

            if (c == '\n') {
                // Bedrock resets formatting after newlines; reset emitted flags so line 2 re-emits §l/§o/§k.
                emittedBold = false;
                emittedItalic = false;
                emittedObf = false;
            } else if (c == ' ') {
                if (emittedBold && !curBold) {
                    return null;
                }
                if (curBold && !emittedBold) {
                    out.append("\u00A7l");
                    emittedBold = true;
                }
            } else if (c != '\n' && c != '\r' && c != '\t') {
                // Only abort if formatting genuinely turned OFF before another visible char
                // (trailing §r or repeated §7§l before next word stays in exact 24-bit fast path!)
                if ((emittedBold && !curBold) || (emittedItalic && !curItalic) || (emittedObf && !curObf)) {
                    return null;
                }
                int curRgb = ((curR & 0xFF) << 16) | ((curG & 0xFF) << 8) | (curB & 0xFF);
                if (seenRgb == -1) {
                    seenRgb = curRgb;
                } else if (seenRgb != curRgb) {
                    return null;
                }
                if (curBold && !emittedBold) {
                    out.append("\u00A7l");
                    emittedBold = true;
                }
                if (curItalic && !emittedItalic) {
                    out.append("\u00A7o");
                    emittedItalic = true;
                }
                if (curObf && !emittedObf) {
                    out.append("\u00A7k");
                    emittedObf = true;
                }
            }
            out.append(c);
            i++;
        }

        if (seenRgb == -1) {
            return null;
        }
        int tr, tg, tb;
        if (explicitShadowRgb >= 0) {
            tr = (explicitShadowRgb >> 16) & 0xFF;
            tg = (explicitShadowRgb >> 8) & 0xFF;
            tb = explicitShadowRgb & 0xFF;
        } else {
            tr = ((seenRgb >> 16) & 0xFF) >> 2;
            tg = ((seenRgb >> 8) & 0xFF) >> 2;
            tb = (seenRgb & 0xFF) >> 2;
        }
        return new SingleColorShadow(out.toString(), tr, tg, tb);
    }

    /**
     * Converts raw {@code §l} bold vanilla ASCII ({@code 0x21..0x7E}), Small Caps, and bold spaces
     * on a dual-shadow foreground string into pure-white baked-bold {@code font/glyph_14.png} glyphs
     * ({@code U+1421..U+147E}, {@code U+1401..U+141A}, {@code U+141F}) without {@code §l}.
     * <p>
     * On Bedrock Edition, {@code default8.png} with raw {@code §l} renders narrower (~6.65px/char)
     * than 64x64 baked-bold {@code glyph_XX.png} shadow sheets (7.00px/char), causing centered
     * shadow lines (such as {@code §f§lCOMMON CRATE}) to stick out left of the first letter and
     * right of the last letter. Baking vanilla bold foreground text to pure-white {@code glyph_14.png}
     * preserves exact color ({@code §f * #FFFFFF = #FFFFFF}, ΔE = 0.000) while guaranteeing 0.000px
     * horizontal shadow alignment against {@code toJavaShadowDebugText()}.
     */
    public static String bakeVanillaBoldForDualShadow(String fgText) {
        if (fgText == null || fgText.isEmpty()) {
            return fgText;
        }
        if (fgText.indexOf("\u00A7l") < 0 && fgText.indexOf("\u00A7L") < 0) {
            return fgText;
        }
        int len = fgText.length();
        StringBuilder out = new StringBuilder(len + 16);
        boolean bold = false;
        boolean emittedBold = false;
        boolean italic = false;
        boolean obfuscated = false;
        String lastColorSeq = "\u00A7f";
        int i = 0;
        while (i < len) {
            char c = fgText.charAt(i);
            if (c == '\n') {
                out.append('\n');
                bold = false;
                emittedBold = false;
                italic = false;
                obfuscated = false;
                lastColorSeq = "\u00A7f";
                i++;
                continue;
            }
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(fgText.charAt(i + 1));
                if (code == 'x' && i + 13 < len && parseLegacyHexAt(fgText, i) >= 0) {
                    lastColorSeq = fgText.substring(i, i + 14);
                    out.append(lastColorSeq);
                    bold = false;
                    emittedBold = false;
                    italic = false;
                    obfuscated = false;
                    i += 14;
                    continue;
                }
                if (code == 'l') {
                    bold = true;
                    i += 2;
                    continue;
                }
                if (code == 'o') {
                    italic = true;
                    out.append("\u00A7o");
                    i += 2;
                    continue;
                }
                if (code == 'k') {
                    obfuscated = true;
                    out.append("\u00A7k");
                    i += 2;
                    continue;
                }
                if (code == 'r') {
                    bold = false;
                    emittedBold = false;
                    italic = false;
                    obfuscated = false;
                    lastColorSeq = "\u00A7f";
                    out.append("\u00A7r");
                    i += 2;
                    continue;
                }
                if (isBedrockColorCode(code)) {
                    lastColorSeq = fgText.substring(i, i + 2);
                    out.append(lastColorSeq);
                    bold = false;
                    emittedBold = false;
                    italic = false;
                    obfuscated = false;
                    i += 2;
                    continue;
                }
                out.append(c).append(fgText.charAt(i + 1));
                i += 2;
                continue;
            }

            if (bold) {
                char baked = 0;
                if (c >= 0x21 && c <= 0x7E) {
                    baked = (char) (0x1421 + (c - 0x21));
                } else if (c == ' ') {
                    baked = '\u141F';
                } else {
                    int scIdx = GlyphTables.getSmallCapIndex(c);
                    if (scIdx >= 0) {
                        baked = (char) (0x1401 + scIdx);
                    }
                }
                if (baked != 0) {
                    if (emittedBold) {
                        out.append(lastColorSeq);
                        if (italic) out.append("\u00A7o");
                        if (obfuscated) out.append("\u00A7k");
                        emittedBold = false;
                    }
                    out.append(baked);
                    i++;
                    continue;
                }
                ReverseGlyph rev = REVERSE_GLYPHS[c & 0xFFFF];
                if (rev != null && rev.bold) {
                    if (emittedBold) {
                        out.append(lastColorSeq);
                        if (italic) out.append("\u00A7o");
                        if (obfuscated) out.append("\u00A7k");
                        emittedBold = false;
                    }
                    out.append(c);
                    i++;
                    continue;
                }
                if (!emittedBold) {
                    out.append("\u00A7l");
                    emittedBold = true;
                }
                out.append(c);
                i++;
                continue;
            }

            out.append(c);
            i++;
        }
        return out.toString();
    }

    public static String toJavaShadowDebugText(String fgText, int baseR, int baseG, int baseB, int explicitShadowRgb) {
        if (fgText == null || fgText.isEmpty()) {
            return "";
        }
        if (explicitShadowRgb >= 0) {
            int sr = (explicitShadowRgb >> 16) & 0xFF;
            int sg = (explicitShadowRgb >> 8) & 0xFF;
            int sb = explicitShadowRgb & 0xFF;
            if (sr < 16 && sg < 16 && sb < 16) {
                return toBlackShadowDebugText(fgText);
            }
        }

        int len = fgText.length();
        StringBuilder out = new StringBuilder(len + 32);
        int multR = baseR, multG = baseG, multB = baseB;
        boolean bold = false;
        boolean italic = false;
        boolean obfuscated = false;
        char lastEmittedColor = 0;
        boolean lastEmittedBold = false;
        boolean lastEmittedItalic = false;
        boolean lastEmittedObf = false;

        int i = 0;
        while (i < len) {
            char c = fgText.charAt(i);
            if (c == '\n') {
                out.append('\n');
                lastEmittedColor = 0;
                lastEmittedBold = false;
                lastEmittedItalic = false;
                lastEmittedObf = false;
                italic = false;
                obfuscated = false;
                i++;
                continue;
            }
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(fgText.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    int rgb = parseLegacyHexAt(fgText, i);
                    if (rgb >= 0) {
                        multR = (rgb >> 16) & 0xFF;
                        multG = (rgb >> 8) & 0xFF;
                        multB = rgb & 0xFF;
                        bold = false;
                        italic = false;
                        obfuscated = false;
                        i += 14;
                        continue;
                    }
                }
                if (code == 'l') {
                    bold = true;
                    i += 2;
                    continue;
                }
                if (code == 'o') {
                    italic = true;
                    i += 2;
                    continue;
                }
                if (code == 'k') {
                    obfuscated = true;
                    i += 2;
                    continue;
                }
                if (code == 'r') {
                    multR = baseR;
                    multG = baseG;
                    multB = baseB;
                    bold = false;
                    italic = false;
                    obfuscated = false;
                    out.append("\u00A7r");
                    lastEmittedColor = 0;
                    lastEmittedBold = false;
                    lastEmittedItalic = false;
                    lastEmittedObf = false;
                    i += 2;
                    continue;
                }
                Multiplier m = findMultiplierByCode(code);
                if (m != null) {
                    multR = m.r;
                    multG = m.g;
                    multB = m.b;
                    bold = false;
                    italic = false;
                    obfuscated = false;
                    i += 2;
                    continue;
                }
                out.append(c).append(fgText.charAt(i + 1));
                i += 2;
                continue;
            }

            if (c == ' ') {
                if (bold != lastEmittedBold) {
                    if (bold) {
                        out.append("\u00A7l");
                        lastEmittedBold = true;
                    } else {
                        char resetCol = lastEmittedColor != 0 ? lastEmittedColor : '8';
                        out.append('\u00A7').append(resetCol);
                        if (italic) out.append("\u00A7o");
                        if (obfuscated) out.append("\u00A7k");
                        lastEmittedColor = resetCol;
                        lastEmittedBold = false;
                        lastEmittedItalic = italic;
                        lastEmittedObf = obfuscated;
                    }
                }
                out.append(' ');
                i++;
                continue;
            }
            if (isInvisibleSpacerChar(c)) {
                if (lastEmittedBold) {
                    char resetCol = lastEmittedColor != 0 ? lastEmittedColor : '8';
                    out.append('\u00A7').append(resetCol);
                    if (italic) out.append("\u00A7o");
                    if (obfuscated) out.append("\u00A7k");
                    lastEmittedColor = resetCol;
                    lastEmittedBold = false;
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                out.append(c);
                i++;
                continue;
            }

            ReverseGlyph rev = REVERSE_GLYPHS[c & 0xFFFF];
            int slot = -1;
            int symIdx = -1;
            boolean charBold = bold;
            int glyphR = 255, glyphG = 255, glyphB = 255;

            if (rev != null) {
                if (rev.icon) {
                    symIdx = rev.index;
                } else {
                    slot = rev.index;
                }
                charBold = bold || rev.bold;
                glyphR = rev.r;
                glyphG = rev.g;
                glyphB = rev.b;
            } else {
                slot = getSlotIndex(c);
                if (slot < 0) {
                    symIdx = getSymbolIndex(c);
                }
            }
            int targetR, targetG, targetB;
            if (explicitShadowRgb >= 0) {
                targetR = (explicitShadowRgb >> 16) & 0xFF;
                targetG = (explicitShadowRgb >> 8) & 0xFF;
                targetB = explicitShadowRgb & 0xFF;
            } else {
                int effR = (glyphR * multR) / 255;
                int effG = (glyphG * multG) / 255;
                int effB = (glyphB * multB) / 255;
                targetR = effR >> 2;
                targetG = effG >> 2;
                targetB = effB >> 2;
            }

            // Chunky circled numbers (U+2460..U+2473 / U+85E0..U+85F3):
            // Emit exact 0.25x darkened CJK shadow glyphs U+9BE0..U+9BF3 (font/glyph_9B.png, RGB=64,64,64)
            // with the foreground multiplier color so both color (#2A2A2A for §7, #401515 for §c, dE=0.00)
            // AND CJK advance width (0.00px drift) match Java Edition 1:1!
            if ((c >= 0x2460 && c <= 0x2473) || (c >= 0x85E0 && c <= 0x85F3)) {
                int cIdx = (c >= 0x85E0) ? (c - 0x85E0) : (c - 0x2460);
                char outGlyph;
                char wantColor;
                if (explicitShadowRgb >= 0) {
                    if (targetR < 16 && targetG < 16 && targetB < 16) {
                        wantColor = '0';
                        outGlyph = (char) (0x85E0 + cIdx);
                    } else if (Math.max(targetR, Math.max(targetG, targetB)) <= 64) {
                        wantColor = findNearestBedrockMultiplierCode(
                                Math.min(255, targetR * 4), Math.min(255, targetG * 4), Math.min(255, targetB * 4));
                        outGlyph = (char) (0x9BE0 + cIdx);
                    } else {
                        wantColor = findNearestBedrockMultiplierCode(targetR, targetG, targetB);
                        outGlyph = (char) (0x85E0 + cIdx);
                    }
                } else {
                    int effR = (glyphR * multR) / 255;
                    int effG = (glyphG * multG) / 255;
                    int effB = (glyphB * multB) / 255;
                    wantColor = findNearestBedrockMultiplierCode(effR, effG, effB);
                    outGlyph = (char) (0x9BE0 + cIdx);
                }
                if (lastEmittedColor != wantColor || lastEmittedBold
                        || lastEmittedItalic != italic || lastEmittedObf != obfuscated) {
                    out.append('\u00A7').append(wantColor);
                    if (italic) out.append("\u00A7o");
                    if (obfuscated) out.append("\u00A7k");
                    lastEmittedColor = wantColor;
                    lastEmittedBold = false;
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                out.append(outGlyph);
                i++;
                continue;
            }

            ResolvedMatch match = null;
            char mapped = 0;
            if (slot >= 0) {
                int minSlots = slot >= 94 ? 120 : 94;
                match = resolveTextMatch(targetR, targetG, targetB, charBold, HologramShadowMapper.ShadowMode.NONE, minSlots, false, false);
                if (match != null && !match.vanilla && slot < match.entry.glyphs.length) {
                    mapped = match.entry.glyphs[slot];
                }
            } else if (symIdx >= 0) {
                int minSlots = symIdx >= 30 ? 50 : 1;
                match = resolveIconMatch(targetR, targetG, targetB, HologramShadowMapper.ShadowMode.NONE, minSlots, false, false, false);
                if (match != null && !match.vanilla && symIdx < match.entry.glyphs.length) {
                    mapped = match.entry.glyphs[symIdx];
                }
            }

            if (match != null && (match.vanilla || mapped != 0)) {
                char wantColor = match.mult.code;
                boolean keepBakedBold = match.vanilla && charBold && slot >= 0 && rev != null && rev.bold;
                boolean wantBold = match.vanilla && charBold && !keepBakedBold;
                if (lastEmittedColor != wantColor || lastEmittedBold != wantBold
                        || lastEmittedItalic != italic || lastEmittedObf != obfuscated) {
                    out.append('\u00A7').append(wantColor);
                    if (wantBold) {
                        out.append("\u00A7l");
                    }
                    if (italic) {
                        out.append("\u00A7o");
                    }
                    if (obfuscated) {
                        out.append("\u00A7k");
                    }
                    lastEmittedColor = wantColor;
                    lastEmittedBold = wantBold;
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                if (keepBakedBold) {
                    out.append(slot < 94 ? (char) (0x1421 + slot) : (char) (0x1401 + (slot - 94)));
                } else if (match.vanilla) {
                    out.append(toRawVanillaChar(c, slot, symIdx));
                } else {
                    out.append(mapped);
                }
            } else if (c >= 0xCC00 && c <= 0xD6FF) {
                // Baked-shadow Mojang emoji (only swapped in when its advance matches 1 or 2 plain 4px spaces,
                // i.e. <=4.5px or >=7.5px; mid-width emojis like 🌲 stay unbaked U+9000..9AFF so the shadow
                // emits the exact same glyph with 0.00px width drift and no §l/§r formatting resets).
                if (lastEmittedBold) {
                    out.append('\u00A7').append('r');
                    lastEmittedBold = false;
                    lastEmittedColor = 0;
                    if (italic) out.append("\u00A7o");
                    if (obfuscated) out.append("\u00A7k");
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                out.append(getBakedEmojiSpacerChar(c));
            } else if (c >= 0x9000 && c <= 0x9AFF) {
                // Mojang emojis (U+9000..U+9AFF, font/glyph_90..9A.png):
                // Use exact 0.25x darkened CJK shadow sheets U+6000..U+6AFF (font/glyph_60..6A.png)
                // with bit-identical alpha bounds (0.00px width drift on PC & Mobile!) and exact
                // Java 25% shadow color (e.g. §4 * 0.25 = #2A0000, §a * 0.25 = #153F15, dE=0.000!).
                char shEmoji = (char) (c - 0x3000);
                char outGlyph;
                char wantColor;
                if (explicitShadowRgb >= 0) {
                    if (targetR < 16 && targetG < 16 && targetB < 16) {
                        wantColor = '0';
                        outGlyph = c;
                    } else if (Math.max(targetR, Math.max(targetG, targetB)) <= 64) {
                        wantColor = findNearestBedrockMultiplierCode(
                                Math.min(255, targetR * 4), Math.min(255, targetG * 4), Math.min(255, targetB * 4));
                        outGlyph = shEmoji;
                    } else {
                        wantColor = findNearestBedrockMultiplierCode(targetR, targetG, targetB);
                        outGlyph = c;
                    }
                } else {
                    int effR = (glyphR * multR) / 255;
                    int effG = (glyphG * multG) / 255;
                    int effB = (glyphB * multB) / 255;
                    wantColor = (effR < 16 && effG < 16 && effB < 16)
                            ? '0'
                            : findNearestBedrockMultiplierCode(effR, effG, effB);
                    outGlyph = shEmoji;
                }
                if (lastEmittedColor != wantColor || lastEmittedBold
                        || lastEmittedItalic != italic || lastEmittedObf != obfuscated) {
                    out.append('\u00A7').append(wantColor);
                    if (italic) out.append("\u00A7o");
                    if (obfuscated) out.append("\u00A7k");
                    lastEmittedColor = wantColor;
                    lastEmittedBold = false;
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                out.append(outGlyph);
            } else if ((c >= 0x9C00 && c <= 0x9CFF)
                    || (c >= 0x8700 && c <= 0x87FF)
                    || (c >= 0x8B00 && c <= 0x8BFF)
                    || (c >= 0x8F00 && c <= 0x8FFF)) {
                boolean pureBlack = explicitShadowRgb >= 0 && targetR < 16 && targetG < 16 && targetB < 16;
                char wantColor = pureBlack ? '0' : 'f';
                char outSprite = (pureBlack || c < 0x9C00) ? c : (char) (c - 0x2000);
                if (lastEmittedColor != wantColor || lastEmittedBold
                        || lastEmittedItalic != italic || lastEmittedObf != obfuscated) {
                    out.append('\u00A7').append(wantColor);
                    if (italic) out.append("\u00A7o");
                    if (obfuscated) out.append("\u00A7k");
                    lastEmittedColor = wantColor;
                    lastEmittedBold = false;
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                out.append(outSprite);
            } else {
                char fallbackCol = resolveShadowFallbackColor(targetR, targetG, targetB);
                if (lastEmittedColor != fallbackCol || lastEmittedBold != bold
                        || lastEmittedItalic != italic || lastEmittedObf != obfuscated) {
                    out.append('\u00A7').append(fallbackCol);
                    if (bold) {
                        out.append("\u00A7l");
                    }
                    if (italic) {
                        out.append("\u00A7o");
                    }
                    if (obfuscated) {
                        out.append("\u00A7k");
                    }
                    lastEmittedColor = fallbackCol;
                    lastEmittedBold = bold;
                    lastEmittedItalic = italic;
                    lastEmittedObf = obfuscated;
                }
                out.append(c);
            }
            i++;
        }
        return out.toString();
    }

    /**
     * Resolves a Bedrock § color code for unbaked glyphs (mid-width emojis like 🌲, Arabic, unmapped symbols)
     * in the shadow layer. Because 0.25x Java shadows (e.g. §a green -> RGB 21,63,21) are much darker than
     * vanilla Bedrock color multipliers, naive OKLab matching collapses colored shadows to achromatic §8 gray.
     * When the target shadow has meaningful chroma, scale its luminance to match dark Bedrock hue codes
     * (§1, §2, §3, §4, §5, §6, §q, §v, §g) so colored emojis keep a matching dark tinted shadow.
     */
    private static char findNearestBedrockMultiplierCode(int r, int g, int b) {
        int multLimit = materialMultipliersEnabled ? MULTIPLIERS.length : CLASSIC_MULTIPLIER_COUNT;
        float[] tLab = toOklab(r, g, b);
        char bestCode = 'f';
        float bestDist = Float.MAX_VALUE;
        for (int m = 0; m < multLimit; m++) {
            Multiplier mult = MULTIPLIERS[m];
            float dL = tLab[0] - mult.okL;
            float da = tLab[1] - mult.okA;
            float db = tLab[2] - mult.okB;
            float d = dL * dL + da * da + db * db;
            if (d < bestDist) {
                bestDist = d;
                bestCode = mult.code;
            }
        }
        return bestCode;
    }

    private static char resolveShadowFallbackColor(int targetR, int targetG, int targetB) {
        if (targetR < 16 && targetG < 16 && targetB < 16) {
            return '0';
        }
        int maxC = Math.max(targetR, Math.max(targetG, targetB));
        int minC = Math.min(targetR, Math.min(targetG, targetB));
        int chroma = maxC - minC;
        if (chroma >= 10 && maxC > 0) {
            float scale = 170.0f / maxC;
            int hr = Math.min(255, Math.round(targetR * scale));
            int hg = Math.min(255, Math.round(targetG * scale));
            int hb = Math.min(255, Math.round(targetB * scale));
            float[] tLab = toOklab(hr, hg, hb);
            int multLimit = materialMultipliersEnabled ? MULTIPLIERS.length : CLASSIC_MULTIPLIER_COUNT;
            char bestCode = 0;
            float bestDist = Float.MAX_VALUE;
            for (int m = 0; m < multLimit; m++) {
                Multiplier mult = MULTIPLIERS[m];
                int mMax = Math.max(mult.r, Math.max(mult.g, mult.b));
                int mMin = Math.min(mult.r, Math.min(mult.g, mult.b));
                if (mMax - mMin < 40) {
                    continue; // skip achromatic white/gray/quartz/iron/netherite
                }
                // Prefer dark/medium hues (§1..§6, §q, §v, §g) over neon bright (§a, §b, §c, §d, §e, §9, §s)
                boolean isBrightNeon = (mult.code == 'a' || mult.code == 'b' || mult.code == 'c'
                        || mult.code == 'd' || mult.code == 'e' || mult.code == '9' || mult.code == 's');
                float dL = tLab[0] - mult.okL;
                float da = tLab[1] - mult.okA;
                float db = tLab[2] - mult.okB;
                float d = dL * dL + da * da + db * db;
                if (isBrightNeon) {
                    d += 0.08f;
                }
                if (d < bestDist) {
                    bestDist = d;
                    bestCode = mult.code;
                }
            }
            if (bestCode != 0) {
                return bestCode;
            }
        }
        ResolvedMatch fallback = resolveVanillaOnly(targetR, targetG, targetB, false);
        return (fallback != null) ? fallback.mult.code : '8';
    }

    /**
     * All baked-shadow Mojang emojis (U+CC00..U+D6FF) have exact 0.25px-precision invisible spacers
     * in {@code font/glyph_9B.png} (U+9B10..U+9B2F, 1.25px..9.00px), so every emoji — including
     * mid-width emojis like 🌲 (6.5px) — can use its exact 0.25x Java baked-shadow glyph with 0.00px drift.
     */
    public static boolean hasExactSpaceWidthForBakedEmoji(char bakedEmoji) {
        return bakedEmoji >= 0xCC00 && bakedEmoji <= 0xD6FF;
    }

    private static volatile byte[] bakedEmojiAdvQuarterPx;
    private static volatile byte[] bakedEmojiSpanQuarterPx;
    private static volatile byte[] bakedEmojiMinX;
    private static volatile byte[] bakedEmojiMaxX;

    /**
     * Exact 13 supplementary emojis ({@code U+1F000..U+1FAFF}) defined in Mojang's official
     * {@code assets/minecraft/font/include/default.json} ({@code minecraft:font/nonlatin_european.png}),
     * which use {@code BitmapProvider$Glyph} ({@code GlyphInfo.getShadowOffset() = 1.0F},
     * {@code getBoldOffset() = 1.0F}). Every other {@code U+1F000..U+1FAFF} emoji in vanilla Java
     * uses {@code UnihexProvider$Glyph$1} ({@code getShadowOffset() = 0.5F}, {@code getBoldOffset() = 0.5F},
     * {@code getOversample() = 2.0F}, {@code getAdvance() = (width / 2) + 1}).
     */
    public static boolean isMojangBitmapEmoji(int javaCodepoint) {
        return switch (javaCodepoint) {
            case 0x1F30A, 0x1F327, 0x1F356, 0x1F3A3, 0x1F3F9,
                 0x1F514, 0x1F525, 0x1F531, 0x1F5E1, 0x1F6E1,
                 0x1F9EA, 0x1FA93, 0x1FAA3 -> true;
            default -> false;
        };
    }

    /**
     * Returns Mojang Java Edition's exact {@code GlyphInfo.getShadowOffset()} in Minecraft font pixels
     * for a Bedrock foreground character ({@code 0.5F} for Mojang {@code UnihexProvider} emojis,
     * {@code 1.0F} for Mojang {@code BitmapProvider} glyphs).
     */
    public static float getMojangExpectedShadowOffsetPx(char bedrockFgChar) {
        if (bedrockFgChar >= 0x9000 && bedrockFgChar <= 0x9AFF) {
            int javaCp = 0x1F000 + (bedrockFgChar - 0x9000);
            return isMojangBitmapEmoji(javaCp) ? 1.0f : 0.5f;
        }
        if (bedrockFgChar >= 0xCC00 && bedrockFgChar <= 0xD6FF) {
            int javaCp = 0x1F000 + (bedrockFgChar - 0xCC00);
            return isMojangBitmapEmoji(javaCp) ? 1.0f : 0.5f;
        }
        return 1.0f;
    }

    // Lazily populated (debug-only, 0ms gameplay overhead) packed 64x64 cell bboxes for glyph_90..9A (FG) & glyph_60..6A (SH)
    // Layout per entry: (minX & 0xFF) | ((maxX & 0xFF) << 8) | ((minY & 0xFF) << 16) | ((maxY & 0xFF) << 24); 0 = empty/missing.
    private static volatile int[] mojangFgEmojiBbox;
    private static volatile int[] mojangShEmojiBbox;

    private static synchronized void ensureMojangEmojiCellMetrics() {
        if (mojangFgEmojiBbox != null && mojangShEmojiBbox != null) {
            return;
        }
        int[] fg = new int[0x0B00];
        int[] sh = new int[0x0B00];
        try (InputStream res = RgbGlyphMapper.class.getResourceAsStream("/VinixMC.mcpack")) {
            if (res != null) {
                try (ZipInputStream zis = new ZipInputStream(res)) {
                    ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        String name = entry.getName();
                        if (name == null || !name.startsWith("font/glyph_") || !name.endsWith(".png") || name.length() != 17) {
                            continue;
                        }
                        int page;
                        try {
                            page = Integer.parseInt(name.substring(11, 13), 16);
                        } catch (NumberFormatException ignored) {
                            continue;
                        }
                        int[] target;
                        int baseIdx;
                        if (page >= 0x90 && page <= 0x9A) {
                            target = fg;
                            baseIdx = (page - 0x90) << 8;
                        } else if (page >= 0x60 && page <= 0x6A) {
                            target = sh;
                            baseIdx = (page - 0x60) << 8;
                        } else {
                            continue;
                        }
                        BufferedImage img = ImageIO.read(new ByteArrayInputStream(zis.readAllBytes()));
                        if (img == null) continue;
                        int cell = img.getWidth() / 16;
                        if (cell <= 0 || img.getHeight() < cell * 16) continue;
                        for (int ci = 0; ci < 256; ci++) {
                            int gx = (ci & 0x0F) * cell;
                            int gy = (ci >> 4) * cell;
                            int minX = cell, maxX = -1, minY = cell, maxY = -1;
                            for (int y = 0; y < cell; y++) {
                                for (int x = 0; x < cell; x++) {
                                    int a = (img.getRGB(gx + x, gy + y) >>> 24) & 0xFF;
                                    if (a >= 128) {
                                        if (x < minX) minX = x;
                                        if (x > maxX) maxX = x;
                                        if (y < minY) minY = y;
                                        if (y > maxY) maxY = y;
                                    }
                                }
                            }
                            if (maxX >= minX && maxY >= minY) {
                                target[baseIdx + ci] = (minX & 0xFF)
                                        | ((maxX & 0xFF) << 8)
                                        | ((minY & 0xFF) << 16)
                                        | ((maxY & 0xFF) << 24);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        mojangFgEmojiBbox = fg;
        mojangShEmojiBbox = sh;
    }

    public record MojangEmojiAuditEntry(
            int javaCp,
            char bedrockFg,
            char bedrockSh,
            boolean mojangBitmap,
            int gridW,
            int gridH,
            int fgMinX, int fgMaxX, int fgMinY, int fgMaxY,
            float mojangAdvPx,
            float mojangShadowOffPx,
            float bedrockShadowOffX,
            float bedrockShadowOffY,
            float intraCellDxPx,
            float intraCellDyPx,
            int fgRgb,
            int javaShRgb,
            int bedShRgb,
            boolean pass
    ) {
    }

    /**
     * Audits every Mojang emoji in a dual-layer hologram against Mojang Java Edition's official
     * font engine ({@code net.minecraft.client.gui.font.providers.UnihexProvider$Glyph$1} vs
     * {@code BitmapProvider$Glyph} &amp; {@code BakedSheetGlyph.renderChar}):
     * <ul>
     *   <li>{@code UnihexProvider} (2,803 emojis in {@code U+1F000..1FAFF}, e.g. {@code U+1F9ED} compass):
     *       {@code getShadowOffset() = 0.50F} px ({@code 1.0} Unifont texel), {@code getOversample() = 2.0F},
     *       {@code getAdvance() = (width / 2) + 1}.</li>
     *   <li>{@code BitmapProvider} (13 emojis in {@code nonlatin_european.png}, e.g. {@code U+1F525} fire):
     *       {@code getShadowOffset() = 1.00F} px ({@code 1.0} bitmap pixel), {@code getOversample() = 1.0F}.</li>
     * </ul>
     * Measures the real pixel bounding boxes inside {@code VinixMC.mcpack} ({@code glyph_90..9A.png} vs
     * {@code glyph_60..6A.png}) and combines them with the live Bedrock entity shadow offset
     * {@code (entityPlaneR, entityPlaneD)} to detect 2.0x shadow over-shift or geometry/color mismatches.
     */
    /**
     * Returns {@code true} if {@code fgText} contains at least one Mojang {@code UnihexProvider}
     * emoji ({@code U+9000..U+9AFF} whose Java codepoint {@code U+1F000..U+1FAFF} is NOT one of the
     * 13 {@code nonlatin_european.png} {@code BitmapProvider} emojis) that requires a dedicated
     * {@code +0.50px} shadow layer for 1:1 Mojang Java parity.
     */
    public static boolean hasMojangUnihexEmoji(String fgText) {
        if (fgText == null || fgText.isEmpty()) return false;
        for (int i = 0, len = fgText.length(); i < len; i++) {
            char c = fgText.charAt(i);
            if (c >= 0x9000 && c <= 0x9AFF) {
                if (!isMojangBitmapEmoji(0x1F000 + (c - 0x9000))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the exact {@code font/glyph_9B.png} invisible CJK spacer ({@code U+9B10..U+9B2F},
     * 1.25px..9.00px in 0.25px steps) matching the measured opaque span width
     * {@code (maxX - minX + 1) / 8.0 + 1.0} of a Mojang emoji ({@code U+9000..U+9AFF} or
     * {@code U+6000..U+6AFF}). Because both the emoji and the spacer live in the same CJK block
     * with identical trimmed span widths, horizontal line alignment is 0.00px on PC and Mobile.
     */
    public static char getEmojiExactSpanSpacerChar(char emojiChar) {
        int idx;
        if (emojiChar >= 0x9000 && emojiChar <= 0x9AFF) {
            idx = emojiChar - 0x9000;
        } else if (emojiChar >= 0x6000 && emojiChar <= 0x6AFF) {
            idx = emojiChar - 0x6000;
        } else {
            return '\u9B2F';
        }
        ensureMojangEmojiCellMetrics();
        int box = (mojangFgEmojiBbox != null && idx < mojangFgEmojiBbox.length) ? mojangFgEmojiBbox[idx] : 0;
        float spanAdv;
        if (box != 0) {
            int minX = box & 0xFF;
            int maxX = (box >>> 8) & 0xFF;
            spanAdv = (maxX - minX + 1) * 0.125f + 1.0f;
        } else {
            spanAdv = 8.0f;
        }
        int spIdx = Math.max(0, Math.min(31, Math.round((spanAdv - 1.25f) * 4.0f)));
        return (char) (0x9B10 + spIdx);
    }

    /**
     * Splits a full dual-layer shadow string into two Mojang-exact shadow layers:
     * <ul>
     *   <li>{@code [0]} — {@code BitmapProvider} {@code +1.00px} shadow layer: every {@code UnihexProvider}
     *       shadow emoji ({@code U+6000..U+6AFF}, not in the 13 {@code BitmapProvider} emojis) is replaced
     *       by its exact-width CJK invisible spacer ({@code U+9B10..U+9B2F}).</li>
     *   <li>{@code [1]} — {@code UnihexProvider} {@code +0.50px} shadow layer: keeps ONLY the
     *       {@code UnihexProvider} shadow emojis (with their color codes) and replaces every other
     *       visible character on those lines with exact-width invisible spacers so line centering
     *       and vertical height match Layer 1 &amp; Layer 2 to 0.00px.</li>
     * </ul>
     */
    public static String[] splitUnihexShadowLayers(String fullShadowText) {
        if (fullShadowText == null || fullShadowText.isEmpty()) {
            return null;
        }
        String[] lines = fullShadowText.split("\n", -1);
        StringBuilder bmpOut = new StringBuilder(fullShadowText.length() + 16);
        StringBuilder uniOut = new StringBuilder(fullShadowText.length() + 16);
        boolean anyUnihex = false;

        for (int li = 0; li < lines.length; li++) {
            if (li > 0) {
                bmpOut.append('\n');
                uniOut.append('\n');
            }
            String line = lines[li];
            boolean lineHasUnihex = false;
            for (int i = 0, len = line.length(); i < len; i++) {
                char c = line.charAt(i);
                if (c >= 0x6000 && c <= 0x6AFF && !isMojangBitmapEmoji(0x1F000 + (c - 0x6000))) {
                    lineHasUnihex = true;
                    break;
                }
            }
            if (!lineHasUnihex) {
                bmpOut.append(line);
                // Keep exact line count & vertical height with a single non-breaking space
                uniOut.append('\u00A0');
                continue;
            }
            anyUnihex = true;
            boolean bold = false;
            String curColor = "";
            int len = line.length();
            for (int i = 0; i < len; i++) {
                char c = line.charAt(i);
                if (c == '\u00A7' && i + 1 < len) {
                    char code = Character.toLowerCase(line.charAt(i + 1));
                    if (code == 'x' && i + 13 < len) {
                        String seq = line.substring(i, i + 14);
                        bmpOut.append(seq);
                        curColor = seq;
                        bold = false;
                        i += 13;
                        continue;
                    }
                    String seq = line.substring(i, i + 2);
                    bmpOut.append(seq);
                    if (code == 'l') {
                        bold = true;
                    } else if (code == 'r') {
                        bold = false;
                        curColor = seq;
                    } else if (isBedrockColorCode(code)) {
                        bold = false;
                        curColor = seq;
                    }
                    i++;
                    continue;
                }
                if (c >= 0x6000 && c <= 0x6AFF && !isMojangBitmapEmoji(0x1F000 + (c - 0x6000))) {
                    // Hide on +1.00px Bitmap layer with exact-span CJK spacer; show on +0.50px Unihex layer
                    bmpOut.append(getEmojiExactSpanSpacerChar(c));
                    if (!curColor.isEmpty()) {
                        uniOut.append(curColor);
                    }
                    uniOut.append(c);
                } else {
                    bmpOut.append(c);
                    if (c == ' ' || c == '\u00A0') {
                        uniOut.append(bold ? '\u141F' : ' ');
                    } else if (c == '\r' || c == '\u200B' || c == '\u200C' || c == '\u200D'
                            || c == '\uFEFF' || c == '\uFE0F' || (c >= '\u2060' && c <= '\u2064')) {
                        // zero-width: skip on unihex layer
                    } else {
                        uniOut.append(exactInvisibleSpacerForShadowWidth(measureAuditCharWidthPx(c, bold)));
                    }
                }
            }
        }
        return anyUnihex ? new String[]{bmpOut.toString(), uniOut.toString()} : null;
    }

    private static char exactInvisibleSpacerForShadowWidth(float widthPx) {
        if (Math.abs(widthPx - 2.0f) < 0.05f) return '\u141C';
        if (Math.abs(widthPx - 3.0f) < 0.05f) return '\u141D';
        if (Math.abs(widthPx - 3.5f) < 0.05f) return '\u1E7F';
        if (Math.abs(widthPx - 4.0f) < 0.05f) return '\u141E';
        if (Math.abs(widthPx - 5.0f) < 0.05f) return '\u141F';
        if (Math.abs(widthPx - 6.0f) < 0.05f) return '\u1420';
        if (Math.abs(widthPx - 7.0f) < 0.05f) return '\u147F';
        if (Math.abs(widthPx - 8.0f) < 0.05f) return '\u1400';
        if (Math.abs(widthPx - 8.5f) < 0.05f) return '\uA57F';
        int idx = Math.max(0, Math.min(31, Math.round((widthPx - 1.25f) * 4.0f)));
        return (char) (0x9B10 + idx);
    }

    public static String auditMojangFontShadowSpec(
            String fgText, String shText,
            float entityPlaneR, float entityPlaneD,
            int fgBaseR, int fgBaseG, int fgBaseB,
            int shBaseR, int shBaseG, int shBaseB,
            int explicitShadowRgb,
            java.util.Map<Integer, MojangEmojiAuditEntry> outEntries
    ) {
        return auditMojangFontShadowSpec(
                fgText, shText, entityPlaneR, entityPlaneD,
                null, 0f, 0f,
                fgBaseR, fgBaseG, fgBaseB, shBaseR, shBaseG, shBaseB,
                explicitShadowRgb, outEntries
        );
    }

    public static String auditMojangFontShadowSpec(
            String fgText, String shText,
            float entityPlaneR, float entityPlaneD,
            String unihexShText, float unihexPlaneR, float unihexPlaneD,
            int fgBaseR, int fgBaseG, int fgBaseB,
            int shBaseR, int shBaseG, int shBaseB,
            int explicitShadowRgb,
            java.util.Map<Integer, MojangEmojiAuditEntry> outEntries
    ) {
        if (fgText == null || shText == null || fgText.isEmpty() || shText.isEmpty()) {
            return null;
        }
        String[] fgLines = fgText.split("\n", -1);
        String[] shLines = shText.split("\n", -1);
        String[] uhLines = (unihexShText != null && !unihexShText.isEmpty()) ? unihexShText.split("\n", -1) : null;
        int lineCount = Math.min(fgLines.length, shLines.length);

        List<String> failures = null;
        for (int li = 0; li < lineCount; li++) {
            List<int[]> fgToks = extractColoredVisibleTokens(fgLines[li]);
            List<int[]> shToks = extractColoredVisibleTokens(shLines[li]);
            List<int[]> uhToks = (uhLines != null && li < uhLines.length) ? extractColoredVisibleTokens(uhLines[li]) : null;
            int n = Math.min(fgToks.size(), shToks.size());
            for (int k = 0; k < n; k++) {
                int[] ft = fgToks.get(k);
                int[] st = shToks.get(k);
                char fc = (char) ft[0];
                char sc = (char) st[0];
                int emojiIdx;
                boolean bakedFg = false;
                if (fc >= 0x9000 && fc <= 0x9AFF) {
                    emojiIdx = fc - 0x9000;
                } else if (fc >= 0xCC00 && fc <= 0xD6FF) {
                    emojiIdx = fc - 0xCC00;
                    bakedFg = true;
                } else {
                    continue;
                }
                ensureMojangEmojiCellMetrics();
                int javaCp = 0x1F000 + emojiIdx;
                boolean isBitmap = isMojangBitmapEmoji(javaCp);
                float expOff = isBitmap ? 1.0f : 0.5f;

                int fgBox = (mojangFgEmojiBbox != null && emojiIdx < mojangFgEmojiBbox.length) ? mojangFgEmojiBbox[emojiIdx] : 0;
                int fgMinX = fgBox & 0xFF, fgMaxX = (fgBox >>> 8) & 0xFF;
                int fgMinY = (fgBox >>> 16) & 0xFF, fgMaxY = (fgBox >>> 24) & 0xFF;
                int fgCellW = fgBox != 0 ? (fgMaxX - fgMinX + 1) : 64;
                int fgCellH = fgBox != 0 ? (fgMaxY - fgMinY + 1) : 64;

                int gridDiv = isBitmap ? 8 : 4;
                int gridW = Math.max(1, Math.round(fgCellW / (float) gridDiv));
                int gridH = Math.max(1, Math.round(fgCellH / (float) gridDiv));
                float mojangAdv = isBitmap ? (gridW + 1.0f) : ((gridW / 2) + 1.0f);

                // If this UnihexProvider emoji is hidden on the +1.00px shadow layer (spacer) and rendered on
                // the dedicated +0.50px unihexShadow layer, audit it against the unihexShadow layer!
                boolean onUnihexLayer = !isBitmap && isInvisibleSpacerChar(sc)
                        && uhToks != null && k < uhToks.size()
                        && uhToks.get(k)[0] >= 0x6000 && uhToks.get(k)[0] <= 0x6AFF;
                int[] effSt = onUnihexLayer ? uhToks.get(k) : st;
                char effSc = (char) effSt[0];
                float basePlaneR = onUnihexLayer ? unihexPlaneR : entityPlaneR;
                float basePlaneD = onUnihexLayer ? unihexPlaneD : entityPlaneD;

                float intraDxPx = 0f;
                float intraDyPx = 0f;
                float actOffX;
                float actOffY;
                if (bakedFg && isInvisibleSpacerChar(sc)) {
                    actOffX = 0.5f;
                    actOffY = 0.5f;
                } else {
                    int shBox = (effSc >= 0x6000 && effSc <= 0x6AFF && mojangShEmojiBbox != null)
                            ? mojangShEmojiBbox[effSc - 0x6000]
                            : fgBox;
                    if (fgBox != 0 && shBox != 0) {
                        int shMinX = shBox & 0xFF;
                        int shMinY = (shBox >>> 16) & 0xFF;
                        intraDxPx = (shMinX - fgMinX) / 8.0f;
                        intraDyPx = (shMinY - fgMinY) / 8.0f;
                    }
                    actOffX = basePlaneR + intraDxPx;
                    actOffY = basePlaneD + intraDyPx;
                }

                // Compute exact FG & SH RGB for Mojang 1:1 color verification
                int[] fgTex = resolveGlyphTextureRgb(fc);
                int fgR = (ft[1] * fgTex[0] * fgBaseR) / (255 * 255);
                int fgG = (ft[2] * fgTex[1] * fgBaseG) / (255 * 255);
                int fgB = (ft[3] * fgTex[2] * fgBaseB) / (255 * 255);
                int expShR = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 16) & 0xFF) : (fgR / 4);
                int expShG = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 8) & 0xFF) : (fgG / 4);
                int expShB = explicitShadowRgb >= 0 ? (explicitShadowRgb & 0xFF) : (fgB / 4);
                int[] shTex = resolveGlyphTextureRgb(effSc);
                int actShR = (effSt[1] * shTex[0] * shBaseR) / (255 * 255);
                int actShG = (effSt[2] * shTex[1] * shBaseG) / (255 * 255);
                int actShB = (effSt[3] * shTex[2] * shBaseB) / (255 * 255);
                int fgRgb = (fgR << 16) | (fgG << 8) | fgB;
                int javaShRgb = (expShR << 16) | (expShG << 8) | expShB;
                int bedShRgb = (actShR << 16) | (actShG << 8) | actShB;

                boolean pass = Math.abs(actOffX - expOff) <= 0.08f && Math.abs(actOffY - expOff) <= 0.08f;
                if (outEntries != null) {
                    outEntries.putIfAbsent(javaCp, new MojangEmojiAuditEntry(
                            javaCp, fc, effSc, isBitmap, gridW, gridH,
                            fgMinX, fgMaxX, fgMinY, fgMaxY,
                            mojangAdv, expOff, actOffX, actOffY, intraDxPx, intraDyPx,
                            fgRgb, javaShRgb, bedShRgb, pass
                    ));
                }
                if (!pass) {
                    if (failures == null) failures = new ArrayList<>(4);
                    float ratio = Math.max(Math.abs(actOffX), Math.abs(actOffY)) / expOff;
                    float javaTex = isBitmap ? expOff : (expOff * 2.0f);
                    float bedTex = isBitmap ? actOffX : (actOffX * 2.0f);
                    float javaPct = 100.0f * javaTex / Math.max(1, gridW);
                    float bedPct = 100.0f * bedTex / Math.max(1, gridW);
                    failures.add(String.format(java.util.Locale.ROOT,
                            "L%d:%sShadowOff(Java U+%05X->Bed U+%04X/U+%04X %dx%dtex: Mojang=%+.2fpx[%.1ftex,%.1f%%] vs Bedrock=(%+.2f,%+.2f)px[%.1ftex,%.1f%%] %.2fx!)",
                            li + 1, isBitmap ? "Bitmap" : "Unihex",
                            javaCp, (int) fc, (int) effSc, gridW, gridH,
                            expOff, javaTex, javaPct, actOffX, actOffY, bedTex, bedPct, ratio));
                }
            }
        }
        return failures == null ? null : String.join(" ; ", failures);
    }

    /**
     * Returns the exact {@code font/glyph_9B.png} invisible spacer ({@code U+9B2F}, full 64px cell)
     * matching Bedrock's fixed full-cell Hangul advance width for {@code U+CC00..U+D6FF} baked emojis,
     * guaranteeing 0.00px horizontal shadow drift on lines containing baked emojis.
     */
    public static char getBakedEmojiSpacerChar(char bakedEmoji) {
        return '\u9B2F';
    }

    public static float getBakedEmojiAdvPx(char bakedEmoji) {
        int idx = bakedEmoji - 0xCC00;
        if (idx < 0 || idx >= 0x0B00) {
            return 8.0f;
        }
        byte[] table = bakedEmojiAdvQuarterPx;
        if (table == null) {
            table = loadBakedEmojiAdvQuarterPx();
        }
        int quarterPx = table[idx] & 0xFF;
        return quarterPx > 0 ? (quarterPx * 0.25f) : 8.0f;
    }

    public static float getBakedEmojiSpanAdvPx(char bakedEmoji) {
        int idx = bakedEmoji - 0xCC00;
        if (idx < 0 || idx >= 0x0B00) {
            return 8.0f;
        }
        if (bakedEmojiSpanQuarterPx == null) {
            loadBakedEmojiAdvQuarterPx();
        }
        int quarterPx = bakedEmojiSpanQuarterPx[idx] & 0xFF;
        return quarterPx > 0 ? (quarterPx * 0.25f) : 8.0f;
    }

    public static String describeBakedEmojiBounds(char bakedEmoji) {
        int idx = bakedEmoji - 0xCC00;
        if (idx < 0 || idx >= 0x0B00) {
            return "n/a";
        }
        if (bakedEmojiMinX == null) {
            loadBakedEmojiAdvQuarterPx();
        }
        int lo = bakedEmojiMinX[idx] & 0xFF;
        int hi = bakedEmojiMaxX[idx] & 0xFF;
        return String.format(java.util.Locale.ROOT, "cols=%d..%d,fullAdv=%.2fpx,spanAdv=%.2fpx",
                lo, hi, getBakedEmojiAdvPx(bakedEmoji), getBakedEmojiSpanAdvPx(bakedEmoji));
    }

    private static synchronized byte[] loadBakedEmojiAdvQuarterPx() {
        if (bakedEmojiAdvQuarterPx != null) {
            return bakedEmojiAdvQuarterPx;
        }
        byte[] table = new byte[0x0B00];
        byte[] spanTable = new byte[0x0B00];
        byte[] minTable = new byte[0x0B00];
        byte[] maxTable = new byte[0x0B00];
        try (InputStream res = RgbGlyphMapper.class.getResourceAsStream("/VinixMC.mcpack")) {
            if (res != null) {
                try (ZipInputStream zis = new ZipInputStream(res)) {
                    ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        String name = entry.getName();
                        if (name == null || !name.startsWith("font/glyph_") || !name.endsWith(".png") || name.length() != 17) {
                            continue;
                        }
                        int page;
                        try {
                            page = Integer.parseInt(name.substring(11, 13), 16);
                        } catch (NumberFormatException ignored) {
                            continue;
                        }
                        if (page < 0xCC || page > 0xD6) {
                            continue;
                        }
                        byte[] pngBytes = zis.readAllBytes();
                        BufferedImage img = ImageIO.read(new ByteArrayInputStream(pngBytes));
                        if (img == null) {
                            continue;
                        }
                        int cell = img.getWidth() / 16;
                        if (cell <= 0 || img.getHeight() < cell * 16) {
                            continue;
                        }
                        int baseIdx = (page - 0xCC) << 8;
                        for (int ci = 0; ci < 256; ci++) {
                            int gx = (ci & 0x0F) * cell;
                            int gy = (ci >> 4) * cell;
                            int minX = cell;
                            int maxX = -1;
                            for (int y = 0; y < cell; y++) {
                                for (int x = 0; x < cell; x++) {
                                    if (((img.getRGB(gx + x, gy + y) >>> 24) & 0xFF) > 20) {
                                        if (x < minX) minX = x;
                                        if (x > maxX) maxX = x;
                                    }
                                }
                            }
                            if (maxX >= 0) {
                                // Full-bound advance (0..maxX) and trimmed-span advance (minX..maxX)
                                float advPx = ((maxX + 1) * 8.0f) / (float) cell + 1.0f;
                                float spanAdvPx = ((maxX - minX + 1) * 8.0f) / (float) cell + 1.0f;
                                table[baseIdx + ci] = (byte) Math.min(36, Math.round(advPx * 4.0f));
                                spanTable[baseIdx + ci] = (byte) Math.min(36, Math.round(spanAdvPx * 4.0f));
                                minTable[baseIdx + ci] = (byte) Math.min(255, minX);
                                maxTable[baseIdx + ci] = (byte) Math.min(255, maxX);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        bakedEmojiSpanQuarterPx = spanTable;
        bakedEmojiMinX = minTable;
        bakedEmojiMaxX = maxTable;
        bakedEmojiAdvQuarterPx = table;
        return table;
    }

    private static char toRawVanillaChar(char original, int slot, int symIdx) {
        if (slot >= 0 && slot < 94) {
            return (char) (0x21 + slot);
        }
        if (slot >= 94 && slot < 120) {
            return SMALL_CAPS_CHARS[slot - 94];
        }
        if (symIdx >= 0) {
            char sym = GlyphTables.getRgbSymbolChar(symIdx);
            if (sym != 0) {
                return sym;
            }
        }
        return original;
    }

    private static final char[] SMALL_CAPS_CHARS = {
            '\u1D00', '\u0299', '\u1D04', '\u1D05', '\u1D07', '\uA730', '\u0262', '\u029C',
            '\u026A', '\u1D0A', '\u1D0B', '\u029F', '\u1D0D', '\u0274', '\u1D0F', '\u1D18',
            '\uA7AF', '\u01EB', '\u0280', '\uA731', '\u1D1B', '\u1D1C', '\u1D20', '\u1D21',
            '\u028F', '\u1D22'
    };

    /**
     * Measures the rendered Bedrock pixel width of each {@code \n}-separated line for Java 1:1
     * shadow/layer alignment auditing (using exact measured {@code VinixMC.mcpack} advances).
     */
    public static float[] measureAuditLineWidthsPx(String text) {
        if (text == null || text.isEmpty()) {
            return new float[0];
        }
        String[] lines = text.split("\n", -1);
        float[] widths = new float[lines.length];
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            float curW = 0f;
            boolean bold = false;
            int len = line.length();
            for (int i = 0; i < len; i++) {
                char c = line.charAt(i);
                if (c == '\u00A7' && i + 1 < len) {
                    char code = Character.toLowerCase(line.charAt(i + 1));
                    if (code == 'x' && i + 13 < len) {
                        bold = false;
                        i += 13;
                        continue;
                    }
                    if (code == 'l') {
                        bold = true;
                    } else if (code == 'r' || isBedrockColorCode(code)) {
                        bold = false;
                    }
                    i++;
                    continue;
                }
                curW += measureAuditCharWidthPx(c, bold);
            }
            widths[li] = curW;
        }
        return widths;
    }

    /**
     * Lazy, thread-safe per-page cache of REAL Bedrock glyph advances measured directly from
     * {@code VinixMC.mcpack}'s {@code font/glyph_XX.png} pixel bounding boxes:
     * {@code advance = (maxX - minX + 1) * (8.0f / cellW) + 1.0f}.
     * Stored in 1/8px units (0 = empty/missing cell, >0 = advance * 8).
     */
    private static final java.util.concurrent.ConcurrentHashMap<Integer, short[]> PACK_GLYPH_ADV_EIGHTHS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final short[] MISSING_GLYPH_PAGE = new short[0];

    public static float measurePackGlyphAdvancePx(char c) {
        int cp = c & 0xFFFF;
        int page = (cp >> 8) & 0xFF;
        short[] pageData = PACK_GLYPH_ADV_EIGHTHS.get(page);
        if (pageData == null) {
            pageData = loadPackGlyphPageAdvances(page);
            PACK_GLYPH_ADV_EIGHTHS.putIfAbsent(page, pageData);
        }
        if (pageData.length != 256) {
            return -1f;
        }
        int eighths = pageData[cp & 0xFF] & 0xFFFF;
        return eighths > 0 ? (eighths * 0.125f) : -1f;
    }

    private static short[] loadPackGlyphPageAdvances(int page) {
        String entryName = String.format(java.util.Locale.ROOT, "font/glyph_%02X.png", page);
        try (InputStream res = RgbGlyphMapper.class.getResourceAsStream("/VinixMC.mcpack")) {
            if (res == null) {
                return MISSING_GLYPH_PAGE;
            }
            try (ZipInputStream zis = new ZipInputStream(res)) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (!entryName.equals(entry.getName())) {
                        continue;
                    }
                    byte[] pngBytes = zis.readAllBytes();
                    BufferedImage img = ImageIO.read(new ByteArrayInputStream(pngBytes));
                    if (img == null || img.getWidth() < 16 || img.getHeight() < 16) {
                        return MISSING_GLYPH_PAGE;
                    }
                    int cw = img.getWidth() / 16;
                    int ch = img.getHeight() / 16;
                    short[] adv = new short[256];
                    for (int cell = 0; cell < 256; cell++) {
                        int ox = (cell & 15) * cw;
                        int oy = (cell >> 4) * ch;
                        int minX = cw;
                        int maxX = -1;
                        for (int y = 0; y < ch; y++) {
                            int py = oy + y;
                            for (int x = 0; x < cw; x++) {
                                if (((img.getRGB(ox + x, py) >>> 24) & 0xFF) > 0) {
                                    if (x < minX) minX = x;
                                    if (x > maxX) maxX = x;
                                }
                            }
                        }
                        if (maxX >= minX) {
                            float advPx = (maxX - minX + 1) * (8.0f / cw) + 1.0f;
                            adv[cell] = (short) Math.max(1, Math.round(advPx * 8.0f));
                        }
                    }
                    return adv;
                }
            }
        } catch (Throwable ignored) {
        }
        return MISSING_GLYPH_PAGE;
    }

    private static float measureAuditCharWidthPx(char c, boolean bold) {
        if (c == '\r' || c == '\u200B' || c == '\u200C' || c == '\u200D'
                || c == '\uFEFF' || c == '\uFE0F' || (c >= '\u2060' && c <= '\u2064')) {
            return 0f;
        }
        if (c == '\u00A0' || c == ' ') {
            return bold ? 5.0f : 4.0f;
        }
        // Vanilla ASCII (default8.png): exact Mojang/Bedrock advance
        if (c >= 0x21 && c <= 0x7E) {
            return asciiAdvancePx(c, bold);
        }
        // Hangul baked emojis (U+CC00..U+D6FF): use real measured advance from VinixMC.mcpack
        if (c >= 0xCC00 && c <= 0xD6FF) {
            return getBakedEmojiAdvPx(c);
        }
        // ALL other non-ASCII glyphs (symbols, sprites, spacers, SmallCaps, baked-bold glyph_12/13/14,
        // RGB palettes, Mojang emojis): measure the REAL pixel span directly from VinixMC.mcpack PNGs
        // so hardcoded width tables can NEVER mask a real glyph/spacer mismatch!
        float realPackAdv = measurePackGlyphAdvancePx(c);
        if (realPackAdv > 0f) {
            return bold ? (realPackAdv + 1.0f) : realPackAdv;
        }
        return measureBedrockCharWidthPx(c, bold);
    }

    private static float measureAuditSymbolWidthPx(char sym, boolean bold) {
        if (sym == '\u2022') return 3.0f;
        if (sym == '\u2503' || sym == '\u2502') return 3.5f;
        if (sym == '\u2193' || sym == '\u2191' || sym == '\u26A1' || sym == '\u2666' || sym == '\u2665') return 6.0f;
        if (sym == '\u2714' || sym == '\u2718') return 7.0f;
        if (sym == '\u2190' || sym == '\u2192' || sym == '\u2B50' || sym == '\u2605'
                || sym == '\u2606' || sym == '\u2764' || sym == '\u2620' || sym == '\u2694') return 8.0f;
        if (sym == '\u2726' || sym == '\u2727') return 8.5f;
        return bold ? 8.0f : 7.0f;
    }

    /**
     * Measures the maximum rendered Bedrock pixel width across all {@code \n}-separated lines
     * of a {@code DebugText} string (accounting for Mojang default8 ASCII widths, {@code §l} bold,
     * RGB palette glyphs via {@code REVERSE_GLYPHS}, shadowed hologram sheets, baked/unbaked emojis,
     * sprites, and invisible spacers).
     */
    public static float measureMaxBedrockLineWidthPx(String text) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        float maxW = 0f;
        float curW = 0f;
        boolean bold = false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                if (curW > maxW) maxW = curW;
                curW = 0f;
                bold = false;
                continue;
            }
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    bold = false;
                    i += 13;
                    continue;
                }
                if (code == 'l') {
                    bold = true;
                } else if (code == 'r' || isBedrockColorCode(code)) {
                    bold = false;
                }
                i++;
                continue;
            }
            curW += measureBedrockCharWidthPx(c, bold);
        }
        if (curW > maxW) maxW = curW;
        return maxW;
    }

    private static float measureBedrockCharWidthPx(char c, boolean bold) {
        if (c == '\r' || c == '\u200B' || c == '\u200C' || c == '\u200D'
                || c == '\uFEFF' || c == '\uFE0F' || (c >= '\u2060' && c <= '\u2064')) {
            return 0f;
        }
        if (c == 0x141B) {
            return 1.125f;
        }
        if (c >= 0x9B10 && c <= 0x9B2F) {
            return 1.25f + (c - 0x9B10) * 0.25f;
        }
        ReverseGlyph rev = REVERSE_GLYPHS[c & 0xFFFF];
        if (rev != null) {
            boolean effBold = rev.bold() || bold;
            if (rev.icon()) {
                char sym = GlyphTables.getRgbSymbolChar(rev.index());
                if (sym != 0) {
                    return measureAuditSymbolWidthPx(sym, effBold);
                }
                return rev.index() >= 30 ? 8.0f : 7.0f;
            }
            if (rev.index() >= 0 && rev.index() < 94) {
                return asciiAdvancePx((char) (0x21 + rev.index()), effBold);
            }
            if (rev.index() >= 94 && rev.index() < 120) {
                return smallCapAdvancePx(rev.index() - 94, effBold);
            }
            return effBold ? 7.0f : 6.0f;
        }
        if (c >= 0xCC00 && c <= 0xD6FF) {
            return getBakedEmojiAdvPx(c);
        }
        if (c >= 0x9000 && c <= 0x9AFF) {
            return getBakedEmojiAdvPx((char) (0xCC00 + (c - 0x9000)));
        }
        if (c >= 0x6000 && c <= 0x6AFF) {
            return getBakedEmojiAdvPx((char) (0xCC00 + (c - 0x6000)));
        }
        if ((c >= 0x9C00 && c <= 0x9CFF)
                || (c >= 0x8700 && c <= 0x87FF)
                || (c >= 0x8B00 && c <= 0x8BFF)
                || (c >= 0x8F00 && c <= 0x8FFF)
                || (c >= 0x85E0 && c <= 0x85F3)) {
            return 8.0f;
        }
        // Shadowed normal ASCII / Small Caps / Symbols (glyph_1E, glyph_A5)
        if ((c >= 0x1E21 && c <= 0x1E7E) || (c >= 0xA521 && c <= 0xA57E)) {
            return asciiAdvancePx((char) (c & 0xFF), bold);
        }
        if ((c >= 0x1E80 && c <= 0x1E99) || (c >= 0xA580 && c <= 0xA599)) {
            return smallCapAdvancePx((c & 0xFF) - 0x80, bold);
        }
        if ((c >= 0x1EA0 && c <= 0x1ED0) || (c >= 0xA5A0 && c <= 0xA5D0)) {
            return ((c & 0xFF) - 0xA0) >= 28 ? 8.0f : 7.0f;
        }
        // Shadowed bold ASCII / Small Caps (glyph_15, glyph_14)
        if (c >= 0x1521 && c <= 0x157E) {
            return asciiAdvancePx((char) (c & 0xFF), true);
        }
        if (c >= 0x1580 && c <= 0x1599) {
            return smallCapAdvancePx((c & 0xFF) - 0x80, true);
        }
        if (c >= 0x1480 && c <= 0x14DD) {
            return asciiAdvancePx((char) (0x21 + (c - 0x1480)), true);
        }
        if (c >= 0x14DE && c <= 0x14F7) {
            return smallCapAdvancePx(c - 0x14DE, true);
        }
        if (c >= 0x1421 && c <= 0x147E) {
            return asciiAdvancePx((char) (c - 0x1400), true);
        }
        if (c >= 0x1401 && c <= 0x141A) {
            return smallCapAdvancePx(c - 0x1401, true);
        }
        if (c >= 0x20 && c <= 0x7E) {
            return asciiAdvancePx(c, bold);
        }
        int scIdx = GlyphTables.getSmallCapIndex(c);
        if (scIdx >= 0) {
            return smallCapAdvancePx(scIdx, bold);
        }
        if (c >= 0x2460 && c <= 0x2473) {
            return 8.0f;
        }
        if (c >= 0x4E00 && c <= 0x9FFF) {
            return 8.0f;
        }
        return bold ? 7.0f : 6.0f;
    }

    private static float asciiAdvancePx(char c, boolean bold) {
        float w = switch (c) {
            case '!', ',', '.', ':', ';', 'i', '|' -> 2.0f;
            case '\'', 'l', '`' -> 3.0f;
            case ' ', 'I', '[', ']', 't' -> 4.0f;
            case '"', '(', ')', '*', '<', '>', 'f', 'k', '{', '}' -> 5.0f;
            case '@', '~' -> 7.0f;
            default -> 6.0f;
        };
        return bold ? (w + 1.0f) : w;
    }

    private static float smallCapAdvancePx(int scIdx, boolean bold) {
        // Small caps I (index 8) is 4px, others are 5..6px (most are 6px like uppercase)
        float w = (scIdx == 8) ? 4.0f : 6.0f;
        return bold ? (w + 1.0f) : w;
    }

    /**
     * Builds a completely invisible Bedrock text line of exact {@code targetWidthPx} width
     * (0.25px precision) using {@code font/glyph_9B.png} spacers ({@code U+9B10..U+9B2F}, 1.25px..9.00px).
     */
    public static String buildInvisibleSpacerLine(float targetWidthPx) {
        if (targetWidthPx <= 0f) {
            return "";
        }
        if (targetWidthPx <= 1.25f) {
            return "\u9B10";
        }
        int estChars = (int) (targetWidthPx / 9.0f) + 3;
        StringBuilder sb = new StringBuilder(estChars);
        float rem = targetWidthPx;
        while (rem > 9.0f) {
            if (rem < 10.25f) {
                // Split into 4.00px + (rem - 4.00px) so remainder stays in [5.00, 6.25]
                sb.append('\u9B1B');
                rem -= 4.0f;
                break;
            }
            sb.append('\u9B2F');
            rem -= 9.0f;
        }
        if (rem > 0f) {
            int idx = Math.max(0, Math.min(31, Math.round((rem - 1.25f) * 4.0f)));
            sb.append((char) (0x9B10 + idx));
        }
        return sb.toString();
    }

    public record ColorAudit(
            int targetRgb,
            int renderedRgb,
            float deltaOklab,
            String formula
    ) {
    }

    public record UiColorComparison(
            int targetRgb, int smoothRgb, int linearRgb,
            float smoothDe, float linearDe, boolean linGrayCollapse, String formula
    ) {
    }

    /**
     * Evaluates how a single 24-bit Java RGB color renders on Bedrock 2D UI or Item Lore/Tooltip
     * ({@code classicOnly=true}) in BOTH Big/Normal Window ({@code smoothstep}) and Small Window ({@code linear}).
     */
    public static UiColorComparison inspectUiOrLoreColor(int rgb, boolean bold, boolean mobileUi, boolean classicOnly) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        ResolvedMatch match = resolveTextMatch(r, g, b, bold, HologramShadowMapper.ShadowMode.NONE, 94, true, mobileUi, classicOnly);
        if (match == null || match.mult == null) {
            return new UiColorComparison(rgb & 0xFFFFFF, rgb & 0xFFFFFF, rgb & 0xFFFFFF, 0f, 0f, false, "unresolved");
        }
        Multiplier m = match.mult;
        int linR, linG, linB, ssR, ssG, ssB;
        String desc;
        if (match.vanilla || match.entry == null) {
            desc = "vanilla §" + m.code;
            linR = m.r; linG = m.g; linB = m.b;
            ssR = m.r; ssG = m.g; ssB = m.b;
        } else {
            PaletteEntry e = match.entry;
            linR = (e.rawR * m.r) / 255; linG = (e.rawG * m.g) / 255; linB = (e.rawB * m.b) / 255;
            ssR = (e.smoothR * m.r) / 255; ssG = (e.smoothG * m.g) / 255; ssB = (e.smoothB * m.b) / 255;
            String pTag = e.preCompensatedUi ? (bold ? "UB" : "UN") : (bold ? "B" : "N");
            desc = "§" + m.code + "*" + pTag + "(" + e.r + "," + e.g + "," + e.b + ")";
        }
        float[] tLab = toOklab(r, g, b);
        float[] sLab = toOklab(ssR, ssG, ssB);
        float[] lLab = toOklab(linR, linG, linB);
        float sDe = (float) Math.sqrt((tLab[0] - sLab[0]) * (tLab[0] - sLab[0])
                + (tLab[1] - sLab[1]) * (tLab[1] - sLab[1])
                + (tLab[2] - sLab[2]) * (tLab[2] - sLab[2]));
        float lDe = (float) Math.sqrt((tLab[0] - lLab[0]) * (tLab[0] - lLab[0])
                + (tLab[1] - lLab[1]) * (tLab[1] - lLab[1])
                + (tLab[2] - lLab[2]) * (tLab[2] - lLab[2]));
        float tChroma = (float) Math.sqrt(tLab[1] * tLab[1] + tLab[2] * tLab[2]);
        float lChroma = (float) Math.sqrt(lLab[1] * lLab[1] + lLab[2] * lLab[2]);
        boolean linGray = (tChroma >= 0.08f && lChroma < 0.035f) || (lLab[0] - tLab[0] < -0.20f);
        int ssRgb = ((ssR & 0xFF) << 16) | ((ssG & 0xFF) << 8) | (ssB & 0xFF);
        int linRgb = ((linR & 0xFF) << 16) | ((linG & 0xFF) << 8) | (linB & 0xFF);
        return new UiColorComparison(rgb & 0xFFFFFF, ssRgb, linRgb, sDe, lDe, linGray, desc);
    }

    /**
     * Extracts every distinct custom 24-bit RGB color (Adventure {@link TextColor} or legacy {@code §x§R§R§G§G§B§B})
     * from a Paper/Adventure {@link Component} tree (used for GUI title &amp; Item Lore auditing).
     */
    public static void extractCustomRgbColors(Component comp, java.util.Set<Integer> out) {
        if (comp == null || out == null) {
            return;
        }
        TextColor col = comp.color();
        if (isCustomRgb(col)) {
            out.add(((col.red() & 0xFF) << 16) | ((col.green() & 0xFF) << 8) | (col.blue() & 0xFF));
        }
        if (comp instanceof net.kyori.adventure.text.TextComponent tc) {
            String s = tc.content();
            for (int i = 0, len = s.length(); i + 13 < len; i++) {
                if (s.charAt(i) == '\u00A7' && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
                    int val = 0;
                    boolean ok = true;
                    for (int k = 0; k < 6; k++) {
                        if (s.charAt(i + 2 + k * 2) != '\u00A7') { ok = false; break; }
                        int d = Character.digit(s.charAt(i + 3 + k * 2), 16);
                        if (d < 0) { ok = false; break; }
                        val = (val << 4) | d;
                    }
                    if (ok && isCustomRgb((val >> 16) & 0xFF, (val >> 8) & 0xFF, val & 0xFF)) {
                        out.add(val & 0xFFFFFF);
                        i += 13;
                    }
                }
            }
        }
        for (Component child : comp.children()) {
            extractCustomRgbColors(child, out);
        }
    }

    /**
     * Audits how {@link RgbGlyphMapper} resolves a single 24-bit Java RGB color for either
     * 3D world holograms ({@code uiMode=false}) or 2D UI ({@code uiMode=true}).
     */
    public static ColorAudit inspectColorMatch(int rgb, boolean bold, boolean uiMode, boolean mobileUi) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        ResolvedMatch match = resolveTextMatch(r, g, b, bold, HologramShadowMapper.ShadowMode.NONE, 94, uiMode, mobileUi, false);
        if (match == null || match.mult == null) {
            return new ColorAudit(rgb & 0xFFFFFF, rgb & 0xFFFFFF, 0f, "unresolved");
        }
        Multiplier m = match.mult;
        String desc;
        int linR, linG, linB, ssR, ssG, ssB;
        if (match.vanilla || match.entry == null) {
            desc = "vanilla §" + m.code;
            linR = m.r; linG = m.g; linB = m.b;
            ssR = m.r; ssG = m.g; ssB = m.b;
        } else {
            PaletteEntry e = match.entry;
            linR = (e.rawR * m.r) / 255; linG = (e.rawG * m.g) / 255; linB = (e.rawB * m.b) / 255;
            ssR = (e.smoothR * m.r) / 255; ssG = (e.smoothG * m.g) / 255; ssB = (e.smoothB * m.b) / 255;
            String pTag = e.preCompensatedUi ? (bold ? "UB" : "UN") : (bold ? "B" : "N");
            desc = "§" + m.code + "*" + pTag + "(" + e.r + "," + e.g + "," + e.b + ")";
        }
        boolean useSmooth = mobileUi || (uiMode && pcUiMode != PcUiMode.LINEAR);
        int outR = useSmooth ? ssR : linR;
        int outG = useSmooth ? ssG : linG;
        int outB = useSmooth ? ssB : linB;
        float[] tLab = toOklab(r, g, b);
        float[] oLab = toOklab(outR, outG, outB);
        float dL = tLab[0] - oLab[0], da = tLab[1] - oLab[1], db = tLab[2] - oLab[2];
        float dE = (float) Math.sqrt(dL * dL + da * da + db * db);
        int outRgb = ((outR & 0xFF) << 16) | ((outG & 0xFF) << 8) | (outB & 0xFF);
        return new ColorAudit(rgb & 0xFFFFFF, outRgb, dE, desc);
    }

    /**
     * Audits a linear RGB gradient between {@code startRgb} and {@code endRgb} across {@code sampleText}
     * for 3D hologram rendering, returning per-character lines and summary statistics.
     */
    public static List<String> auditLinearGradient(int startRgb, int endRgb, String sampleText, boolean bold, boolean uiMode) {
        List<String> lines = new ArrayList<>();
        if (sampleText == null || sampleText.isEmpty()) {
            return lines;
        }
        int sr = (startRgb >> 16) & 0xFF, sg = (startRgb >> 8) & 0xFF, sb = startRgb & 0xFF;
        int er = (endRgb >> 16) & 0xFF, eg = (endRgb >> 8) & 0xFF, eb = endRgb & 0xFF;
        int n = sampleText.length();
        float sumDe = 0f, maxDe = 0f;
        char worstChar = '?';
        int count = 0;
        for (int i = 0; i < n; i++) {
            char c = sampleText.charAt(i);
            if (Character.isWhitespace(c)) continue;
            float t = (n <= 1) ? 0f : (i / (float) (n - 1));
            int r = Math.round(sr + (er - sr) * t);
            int g = Math.round(sg + (eg - sg) * t);
            int b = Math.round(sb + (eb - sb) * t);
            int rgb = (r << 16) | (g << 8) | b;
            ColorAudit a = inspectColorMatch(rgb, bold, uiMode, false);
            sumDe += a.deltaOklab();
            if (a.deltaOklab() > maxDe) {
                maxDe = a.deltaOklab();
                worstChar = c;
            }
            count++;
            String flag = a.deltaOklab() > 0.035f ? " [DRIFT!]" : (a.deltaOklab() > 0.020f ? " [SLIGHT]" : " [OK]");
            lines.add(String.format(java.util.Locale.ROOT,
                    "  '%c' Java=#%06X -> Bedrock(%s)=#%06X [%s] dE=%.4f%s",
                    c, a.targetRgb(), uiMode ? "2D" : "3D", a.renderedRgb(), a.formula(), a.deltaOklab(), flag));
        }
        float avgDe = count > 0 ? (sumDe / count) : 0f;
        lines.add(0, String.format(java.util.Locale.ROOT,
                "[HoloGradDebug] Gradient #%06X->#%06X \"%s\" (%s, bold=%s): chars=%d avgDE=%.4f maxDE=%.4f (worst='%c')",
                startRgb & 0xFFFFFF, endRgb & 0xFFFFFF, sampleText, uiMode ? "2D-UI" : "3D-Holo", bold, count, avgDe, maxDe, worstChar));
        return lines;
    }

    /**
     * Per-glyph Java 1:1 shadow color simulator: computes the exact rendered foreground RGB and
     * actual Bedrock shadow RGB for EVERY visible character (ASCII, SmallCaps, Baked Bold,
     * Emojis U+9000..9AFF, Symbols, Circled Numbers, RGB palettes), comparing against Java's exact
     * 25% shadow (or explicit ShadowColor) in OKLab. Catches bright/double-blob emoji shadows
     * (e.g. §4 #AA0000 instead of #2A0000) and any mis-colored shadow glyph.
     */
    public static String auditShadowColorsPerGlyph(
            String fgText, String shText,
            int fgBaseR, int fgBaseG, int fgBaseB,
            int shBaseR, int shBaseG, int shBaseB,
            int explicitShadowRgb
    ) {
        if (fgText == null || shText == null || fgText.isEmpty() || shText.isEmpty()) {
            return null;
        }
        String[] fgLines = fgText.split("\n", -1);
        String[] shLines = shText.split("\n", -1);
        int lineCount = Math.min(fgLines.length, shLines.length);

        List<String> failures = null;
        int fgCurR = 255, fgCurG = 255, fgCurB = 255;
        int shCurR = 255, shCurG = 255, shCurB = 255;
        char shCurCode = 'f';

        for (int li = 0; li < lineCount; li++) {
            String fl = fgLines[li];
            String sl = shLines[li];
            // Bedrock resets formatting codes after newline
            fgCurR = 255; fgCurG = 255; fgCurB = 255;
            shCurR = 255; shCurG = 255; shCurB = 255;
            shCurCode = 'f';

            // Collect visible (char, multR, multG, multB, code) tokens for this line
            List<int[]> fgToks = extractColoredVisibleTokens(fl);
            List<int[]> shToks = extractColoredVisibleTokens(sl);
            int n = Math.min(fgToks.size(), shToks.size());

            float worstDe = 0f;
            String worstMsg = null;
            for (int k = 0; k < n; k++) {
                int[] ft = fgToks.get(k);
                int[] st = shToks.get(k);
                char fc = (char) ft[0];
                char sc = (char) st[0];

                // Skip spaces and invisible spacers (width alignment handles spacers)
                if (fc == ' ' || fc == '\u00A0' || sc == ' ' || sc == '\u00A0'
                        || isInvisibleSpacerChar(sc) || isInvisibleSpacerChar(fc)) {
                    continue;
                }
                // Skip full-color 3D item sprites (multi-color pixel art) unless pure black shadow fails
                if ((fc >= 0x9C00 && fc <= 0x9CFF) || (fc >= 0x8700 && fc <= 0x8FFF)) {
                    continue;
                }

                // 1. Compute FG rendered RGB = (fgMult * fgTex * fgBase) / 255^2
                int[] fgTex = resolveGlyphTextureRgb(fc);
                int fgR = (ft[1] * fgTex[0] * fgBaseR) / (255 * 255);
                int fgG = (ft[2] * fgTex[1] * fgBaseG) / (255 * 255);
                int fgB = (ft[3] * fgTex[2] * fgBaseB) / (255 * 255);

                // 2. Expected Java shadow RGB
                int expR, expG, expB;
                if (explicitShadowRgb >= 0) {
                    expR = (explicitShadowRgb >> 16) & 0xFF;
                    expG = (explicitShadowRgb >> 8) & 0xFF;
                    expB = explicitShadowRgb & 0xFF;
                } else {
                    expR = fgR / 4;
                    expG = fgG / 4;
                    expB = fgB / 4;
                }

                // 3. Actual Bedrock shadow RGB = (shMult * shTex * shBase) / 255^2
                int[] shTex = resolveGlyphTextureRgb(sc);
                int actR = (st[1] * shTex[0] * shBaseR) / (255 * 255);
                int actG = (st[2] * shTex[1] * shBaseG) / (255 * 255);
                int actB = (st[3] * shTex[2] * shBaseB) / (255 * 255);

                float[] expLab = toOklab(expR, expG, expB);
                float[] actLab = toOklab(actR, actG, actB);
                float dL = actLab[0] - expLab[0];
                float da = actLab[1] - expLab[1];
                float db = actLab[2] - expLab[2];
                float dE = (float) Math.sqrt(dL * dL + da * da + db * db);

                boolean tooBright = dL > 0.085f;
                if ((dE > 0.095f || tooBright) && dE > worstDe) {
                    worstDe = dE;
                    String kind = ((sc >= 0x9000 && sc <= 0x9AFF) || (sc >= 0x6000 && sc <= 0x6AFF)) ? "emoji"
                            : ((sc >= 0x85E0 && sc <= 0x85F3) || (sc >= 0x9BE0 && sc <= 0x9BF3)) ? "circled"
                            : (sc >= 0x21 && sc <= 0x7E) ? "ascii"
                            : "glyph";
                    float expLuma = Math.max(1f, 0.299f * expR + 0.587f * expG + 0.114f * expB);
                    float actLuma = 0.299f * actR + 0.587f * actG + 0.114f * actB;
                    float ratio = actLuma / expLuma;
                    worstMsg = String.format(java.util.Locale.ROOT,
                            "L%d:%sShadow%s(U+%04X FG=#%02X%02X%02X expSH=#%02X%02X%02X actSH=#%02X%02X%02X[§%c] dE=%.3f %.1fxLuma)",
                            li + 1, kind, tooBright ? "TooBright" : "Mismatch",
                            (int) sc, fgR, fgG, fgB, expR, expG, expB, actR, actG, actB,
                            (char) st[4], dE, ratio);
                }
            }
            if (worstMsg != null) {
                if (failures == null) failures = new ArrayList<>(4);
                failures.add(worstMsg);
            }
        }
        return failures == null ? null : String.join(" ; ", failures);
    }

    private static boolean isInvisibleSpacerChar(char c) {
        return (c >= 0x9B10 && c <= 0x9B2F)
                || c == '\u1400' || (c >= '\u141B' && c <= '\u1420')
                || c == '\u147F' || c == '\u1E7F' || c == '\uA57F';
    }

    private static int[] resolveGlyphTextureRgb(char c) {
        ReverseGlyph rev = REVERSE_GLYPHS[c & 0xFFFF];
        if (rev != null) {
            return new int[]{rev.r, rev.g, rev.b};
        }
        // 0.25x darkened CJK shadow sheets: circled numbers (U+9BE0..U+9BF3 in glyph_9B.png)
        // and Mojang emoji shadows (U+6000..U+6AFF in glyph_60..6A.png), exact RGB(64,64,64)
        if ((c >= 0x9BE0 && c <= 0x9BF3) || (c >= 0x6000 && c <= 0x6AFF)) {
            return new int[]{64, 64, 64};
        }
        // Vanilla default8 ASCII, baked bold glyph_14, Mojang emojis glyph_90..9A, symbols: white/100% base texture
        return new int[]{255, 255, 255};
    }

    private static List<int[]> extractColoredVisibleTokens(String line) {
        List<int[]> out = new ArrayList<>(line.length());
        int curR = 255, curG = 255, curB = 255;
        char curCode = 'f';
        int len = line.length();
        for (int i = 0; i < len; i++) {
            char c = line.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(line.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    int rgb = parseLegacyHexAt(line, i);
                    if (rgb >= 0) {
                        curR = (rgb >> 16) & 0xFF;
                        curG = (rgb >> 8) & 0xFF;
                        curB = rgb & 0xFF;
                        curCode = 'x';
                        i += 13;
                        continue;
                    }
                }
                if (code == 'r') {
                    curR = 255; curG = 255; curB = 255; curCode = 'f';
                } else if (code == '0') {
                    curR = 0; curG = 0; curB = 0; curCode = '0';
                } else if (code != 'l' && code != 'o' && code != 'k') {
                    Multiplier m = findMultiplierByCode(code);
                    if (m != null) {
                        curR = m.r; curG = m.g; curB = m.b; curCode = code;
                    }
                }
                i++;
                continue;
            }
            if (c == '\r' || c == '\u200B' || c == '\u200C' || c == '\u200D'
                    || c == '\uFEFF' || c == '\uFE0F' || (c >= '\u2060' && c <= '\u2064')) {
                continue;
            }
            out.add(new int[]{c, curR, curG, curB, curCode});
        }
        return out;
    }

    /**
     * Deep forensic shadow-alignment audit that catches real Bedrock (especially Mobile) horizontal
     * drift bugs missed by naive total-width comparison:
     * <ul>
     *   <li>Real per-emoji pixel width vs spacer width (full-bound AND trimmed-span {@code minX..maxX})</li>
     *   <li>Cross-block CJK spacer ({@code U+9B2F}, {@code maxAlpha=2}) paired against Hangul baked emoji
     *       ({@code U+CC00..U+D6FF}), which shifts centered shadow lines right on Bedrock Mobile</li>
     *   <li>Total line width drift across every {@code \n}-separated line</li>
     * </ul>
     */
    public static String auditShadowLineAlignmentForensic(String fgText, String shText, boolean mobileDevice) {
        if (fgText == null || shText == null) {
            return null;
        }
        String[] fgLines = fgText.split("\n", -1);
        String[] shLines = shText.split("\n", -1);
        if (fgLines.length != shLines.length) {
            return "lineCount(" + fgLines.length + "!=" + shLines.length + ")";
        }
        float[] fgWidths = measureAuditLineWidthsPx(fgText);
        float[] shWidths = measureAuditLineWidthsPx(shText);
        List<String> issues = null;
        for (int li = 0; li < fgLines.length; li++) {
            float fw = li < fgWidths.length ? fgWidths[li] : 0f;
            float sw = li < shWidths.length ? shWidths[li] : 0f;
            float diff = sw - fw;
            String fgVis = stripFormattingAndZeroWidth(fgLines[li]);
            String shVis = stripFormattingAndZeroWidth(shLines[li]);

            // 1) Check for raw §l bold on vanilla default8.png paired against baked-bold glyph_XX.png:
            //    Bedrock default8.png + §l renders ~0.35px/char narrower than 64x64 baked-bold glyphs,
            //    pushing shadows LEFT on the first letters and RIGHT on the last letters (e.g. §f§lCOMMON CRATE).
            int rawBoldVsBaked = countRawBoldVsBakedBoldMismatches(fgLines[li], shLines[li]);
            if (rawBoldVsBaked > 0) {
                float estWidthDrift = rawBoldVsBaked * 0.35f;
                if (issues == null) issues = new ArrayList<>(4);
                issues.add(String.format(java.util.Locale.ROOT,
                        "L%d:rawBoldVsBakedBold(%dch,estWidthDrift=%+.2fpx,leftEdge=%+.2fpx,rightEdge=%+.2fpx)",
                        li + 1, rawBoldVsBaked, estWidthDrift, -estWidthDrift * 0.5f, estWidthDrift * 0.5f));
                continue;
            }

            // 2) Check per-line leading/inline baked emoji vs shadow spacer pairing
            int pairLimit = Math.min(fgVis.length(), shVis.length());
            String emojiDetail = null;
            for (int k = 0; k < pairLimit; k++) {
                char fc = fgVis.charAt(k);
                char sc = shVis.charAt(k);
                if (fc >= 0xCC00 && fc <= 0xD6FF) {
                    float fullAdv = getBakedEmojiAdvPx(fc);
                    float spanAdv = getBakedEmojiSpanAdvPx(fc);
                    float spAdv = measureAuditCharWidthPx(sc, false);
                    boolean cjkLowAlphaSpacer = (sc >= 0x9B10 && sc <= 0x9B2F);
                    float fullDiff = spAdv - fullAdv;
                    float spanDiff = spAdv - spanAdv;
                    // On Bedrock Mobile, U+9B2F (CJK, maxAlpha=2) renders wider than U+CC00..U+D6FF (Hangul)
                    // AND trimmed-span/full-bound mismatches shift every following character by +delta/2!
                    if (Math.abs(fullDiff) > 0.10f || Math.abs(spanDiff) > 0.10f || cjkLowAlphaSpacer) {
                        float estShiftR = (Math.max(Math.abs(fullDiff), Math.abs(spanDiff)) > 0.10f)
                                ? (spanDiff * 0.5f)
                                : (cjkLowAlphaSpacer ? 1.0f : 0f);
                        emojiDetail = String.format(java.util.Locale.ROOT,
                                "L%d:emoji(U+%04X,%s) vs spacer(U+%04X,adv=%.2fpx%s) -> estRightDrift=%+.2fpx",
                                li + 1, (int) fc, describeBakedEmojiBounds(fc), (int) sc, spAdv,
                                cjkLowAlphaSpacer ? ",CJK-a2-RISK" : "",
                                estShiftR);
                        break;
                    }
                }
            }
            if (emojiDetail != null) {
                if (issues == null) issues = new ArrayList<>(4);
                issues.add(emojiDetail);
            } else if (Math.abs(diff) > 0.05f) {
                if (issues == null) issues = new ArrayList<>(4);
                issues.add(String.format(java.util.Locale.ROOT,
                        "L%d:drift=%+.2fpx(fg=%.2f,sh=%.2f,estRightShift=%+.2fpx)",
                        li + 1, diff, fw, sw, diff * 0.5f));
            } else {
                // 3) Check per-glyph cumulative horizontal drift (catches local mid-line shifts even when
                //    opposite errors cancel out in total line width!)
                String midDrift = checkPerGlyphCumulativeDrift(fgLines[li], shLines[li], li + 1);
                if (midDrift != null) {
                    if (issues == null) issues = new ArrayList<>(4);
                    issues.add(midDrift);
                }
            }
        }
        return issues == null ? null : String.join(" ; ", issues);
    }

    private static int countRawBoldVsBakedBoldMismatches(String fgLine, String shLine) {
        List<int[]> fChars = extractStyledCharEntries(fgLine);
        List<int[]> sChars = extractStyledCharEntries(shLine);
        int n = Math.min(fChars.size(), sChars.size());
        int mismatches = 0;
        for (int i = 0; i < n; i++) {
            char fc = (char) fChars.get(i)[0];
            boolean fRawBold = fChars.get(i)[1] != 0;
            char sc = (char) sChars.get(i)[0];
            boolean sRawBold = sChars.get(i)[1] != 0;
            boolean fIsVanillaAscii = (fc >= 0x21 && fc <= 0x7E) || GlyphTables.getSmallCapIndex(fc) >= 0;
            boolean sIsVanillaAscii = (sc >= 0x21 && sc <= 0x7E) || GlyphTables.getSmallCapIndex(sc) >= 0;
            boolean fBakedBold = isBakedBoldPackGlyph(fc);
            boolean sBakedBold = isBakedBoldPackGlyph(sc);
            if ((fRawBold && fIsVanillaAscii && !sRawBold && sBakedBold)
                    || (sRawBold && sIsVanillaAscii && !fRawBold && fBakedBold)) {
                mismatches++;
            }
        }
        return mismatches;
    }

    private static boolean isBakedBoldPackGlyph(char c) {
        if (c >= 0x1401 && c <= 0x147E && !isInvisibleSpacerChar(c)) {
            return true;
        }
        if (c >= 0x12FA && c <= 0x1313) {
            return true;
        }
        ReverseGlyph rev = REVERSE_GLYPHS[c & 0xFFFF];
        return rev != null && rev.bold;
    }

    private static String checkPerGlyphCumulativeDrift(String fgLine, String shLine, int lineNo) {
        List<int[]> fChars = extractStyledCharEntries(fgLine);
        List<int[]> sChars = extractStyledCharEntries(shLine);
        if (fChars.size() != sChars.size()) {
            return null;
        }
        float fX = 0f, sX = 0f;
        float worstAbs = 0f;
        float worstSigned = 0f;
        char worstFc = 0, worstSc = 0;
        float worstFw = 0f, worstSw = 0f;
        int worstIdx = -1;
        for (int i = 0; i < fChars.size(); i++) {
            char fc = (char) fChars.get(i)[0];
            boolean fb = fChars.get(i)[1] != 0;
            char sc = (char) sChars.get(i)[0];
            boolean sb = sChars.get(i)[1] != 0;
            float fw = measureAuditCharWidthPx(fc, fb);
            float sw = measureAuditCharWidthPx(sc, sb);
            fX += fw;
            sX += sw;
            float d = sX - fX;
            if (Math.abs(d) > worstAbs) {
                worstAbs = Math.abs(d);
                worstSigned = d;
                worstFc = fc;
                worstSc = sc;
                worstFw = fw;
                worstSw = sw;
                worstIdx = i;
            }
        }
        if (worstAbs > 0.10f) {
            return String.format(java.util.Locale.ROOT,
                    "L%d:midDrift=%+.2fpx@pos%d(FG:U+%04X[%.2fpx] vs SH:U+%04X[%.2fpx])",
                    lineNo, worstSigned, worstIdx, (int) worstFc, worstFw, (int) worstSc, worstSw);
        }
        return null;
    }

    private static List<int[]> extractStyledCharEntries(String line) {
        List<int[]> out = new ArrayList<>(line.length());
        boolean bold = false;
        int len = line.length();
        for (int i = 0; i < len; i++) {
            char c = line.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(line.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    bold = false;
                    i += 13;
                    continue;
                }
                if (code == 'l') {
                    bold = true;
                } else if (code == 'r' || isBedrockColorCode(code)) {
                    bold = false;
                }
                i++;
                continue;
            }
            if (c == '\r' || c == '\u200B' || c == '\u200C' || c == '\u200D'
                    || c == '\uFEFF' || c == '\uFE0F' || (c >= '\u2060' && c <= '\u2064')) {
                continue;
            }
            out.add(new int[]{c, bold ? 1 : 0});
        }
        return out;
    }

    private static String stripFormattingAndZeroWidth(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(s.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    i += 13;
                } else {
                    i++;
                }
                continue;
            }
            if (c == '\r' || c == '\u200B' || c == '\u200C' || c == '\u200D'
                    || c == '\uFEFF' || c == '\uFE0F' || (c >= '\u2060' && c <= '\u2064')) {
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Dumps live 2D-UI RGB color accuracy for PC and Mobile sessions (Scoreboard, Tab, Chat, Tooltips),
     * highlighting smoothstep darkening/hue-drift issues on mobile devices.
     */
    public static int dumpLiveUiColorAudit(java.util.function.Consumer<String> sink) {
        if (LIVE_UI_AUDIT.isEmpty()) {
            sink.accept("[UiColorAudit] No live 2D-UI RGB colors recorded yet (open Scoreboard/Tab/Chat on Bedrock and re-run).");
            return 0;
        }
        List<LiveUiColorRecord> all = new ArrayList<>(LIVE_UI_AUDIT.values());
        all.sort((a, b) -> Float.compare(b.deltaOklab(), a.deltaOklab()));

        int mobCount = 0, pcCount = 0, loreCount = 0, warnCount = 0, failCount = 0, darkCollapseCount = 0, linGrayCount = 0;
        float sumMobDe = 0f, maxMobDe = 0f, sumPcDe = 0f, maxPcDe = 0f, maxLoreDe = 0f;
        for (LiveUiColorRecord r : all) {
            if (r.classicOnly()) {
                loreCount++;
                if (r.deltaOklab() > maxLoreDe) maxLoreDe = r.deltaOklab();
            }
            if (r.mobileUi()) {
                mobCount++;
                sumMobDe += r.deltaOklab();
                if (r.deltaOklab() > maxMobDe) maxMobDe = r.deltaOklab();
            } else {
                pcCount++;
                sumPcDe += r.deltaOklab();
                if (r.deltaOklab() > maxPcDe) maxPcDe = r.deltaOklab();
            }
            boolean darkCollapse = r.deltaL() < -0.10f;
            boolean linGray = !r.mobileUi() && r.linGrayCollapse();
            if (darkCollapse) darkCollapseCount++;
            if (linGray) linGrayCount++;
            if (r.deltaOklab() >= 0.10f || darkCollapse || linGray) failCount++;
            else if (r.deltaOklab() >= 0.045f) warnCount++;
        }
        String status = failCount > 0 ? ("[FAIL: " + failCount + " COLOR ISSUE(S)]")
                : (warnCount > 0 ? ("[WARN: " + warnCount + " SLIGHT DRIFT]") : "[PASS]");
        sink.accept(String.format(java.util.Locale.ROOT,
                "[UiColorAudit-Summary] %s | total=%d (lore=%d maxDE=%.4f | mob=%d avgDE=%.4f maxDE=%.4f | pc=%d avgDE=%.4f maxDE=%.4f) warn=%d fail=%d dark=%d linGray=%d",
                status, all.size(), loreCount, maxLoreDe,
                mobCount, mobCount > 0 ? (sumMobDe / mobCount) : 0f, maxMobDe,
                pcCount, pcCount > 0 ? (sumPcDe / pcCount) : 0f, maxPcDe,
                warnCount, failCount, darkCollapseCount, linGrayCount));

        int limit = Math.min(all.size(), 40);
        for (int i = 0; i < limit; i++) {
            LiveUiColorRecord r = all.get(i);
            boolean darkCollapse = r.deltaL() < -0.10f;
            boolean linGray = !r.mobileUi() && r.linGrayCollapse();
            String tag = (r.deltaOklab() >= 0.10f || darkCollapse || linGray)
                    ? (linGray ? "[FAIL-LIN-GRAY]" : (darkCollapse ? "[FAIL-DARK]" : "[FAIL]"))
                    : (r.deltaOklab() >= 0.045f ? "[WARN]" : (r.deltaOklab() < 0.018f ? "[EXACT]" : "[OK]"));
            String kind = r.classicOnly() ? "LORE" : "2D-UI";
            sink.accept(String.format(java.util.Locale.ROOT,
                    "  %s [%s] mob=%s bold=%s Java=#%06X -> [%s] big(ss)=#%06X(dE=%.4f,dL=%+.3f) small(lin)=#%06X(dE=%.4f)",
                    tag, kind, r.mobileUi(), r.bold(), r.targetRgb(),
                    r.formula(), r.smoothRgb(), r.deltaOklab(), r.deltaL(), r.linearRgb(), r.linDeltaOklab()));
        }
        return all.size();
    }

    /**
     * Collects distinct live 2D-UI / Lore RGB colors whose Smoothstep error exceeds {@code threshold}
     * or that collapse to gray in Small Window Linear mode, so {@code /vinixbedrock debug} can auto-optimize them.
     */
    public static List<Integer> collectDriftingLiveUiColors(float threshold) {
        if (LIVE_UI_AUDIT.isEmpty()) {
            return List.of();
        }
        java.util.LinkedHashSet<Integer> drifting = new java.util.LinkedHashSet<>();
        for (LiveUiColorRecord r : LIVE_UI_AUDIT.values()) {
            if (r.deltaOklab() >= threshold || r.deltaL() < -0.10f || (!r.mobileUi() && r.linGrayCollapse())) {
                int rgb = r.targetRgb() & 0xFFFFFF;
                if (isCustomRgb((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF)) {
                    drifting.add(rgb);
                }
            }
        }
        return new ArrayList<>(drifting);
    }

    /**
     * Clears recorded live UI audit records so a subsequent debug check reflects fresh matches after cache/pack refresh.
     */
    public static void clearLiveUiAudit() {
        LIVE_UI_AUDIT.clear();
    }

    /**
     * Forensic result of comparing an original Java Adventure {@link Component} against the
     * actual rendered Bedrock {@code DebugText} foreground (and optional shadow) strings.
     */
    public record JavaColorAuditResult(
            int comparedChars,
            float avgFgDe,
            float maxFgDe,
            float avgShDe,
            float maxShDe,
            String error
    ) {
        public static final JavaColorAuditResult EMPTY = new JavaColorAuditResult(0, 0f, 0f, 0f, 0f, null);
    }

    /**
     * Compares every visible glyph of the original Java {@link Component} (true 24-bit Java FG RGB
     * and expected 25% / explicit Java SH RGB) against the ACTUAL rendered Bedrock {@code fgText}
     * (and optional {@code shText}) evaluated as {@code baseColor * inlineSectionColor * glyphTextureRgb}.
     * Catches vanilla Geyser {@code §u}/{@code §p} color fallbacks, double-darkened symbol shadows,
     * and any foreground/shadow color mismatch across ALL hologram types.
     */
    public static JavaColorAuditResult auditJavaComponentVsBedrockRendered(
            Component rawComp,
            String fgText, int fgBaseR, int fgBaseG, int fgBaseB,
            String shText, int shBaseR, int shBaseG, int shBaseB,
            int explicitShadowRgb
    ) {
        if (rawComp == null || fgText == null || fgText.isEmpty()) {
            return JavaColorAuditResult.EMPTY;
        }
        List<List<int[]>> javaLines = extractJavaVisibleColorLines(rawComp);
        if (javaLines.isEmpty()) {
            return JavaColorAuditResult.EMPTY;
        }
        String[] fgLines = fgText.split("\n", -1);
        String[] shLines = shText != null ? shText.split("\n", -1) : null;
        if (javaLines.size() != fgLines.length) {
            // Line-wrapped by Geyser lineWidth: compare flattened visible streams so wrapped text is still audited
            return auditJavaFlattenedVsBedrock(javaLines, fgLines, fgBaseR, fgBaseG, fgBaseB,
                    shLines, shBaseR, shBaseG, shBaseB, explicitShadowRgb);
        }

        int compared = 0;
        float sumFgDe = 0f, maxFgDe = 0f, sumShDe = 0f, maxShDe = 0f;
        int shCompared = 0;
        List<String> failures = null;

        for (int li = 0; li < javaLines.size(); li++) {
            List<int[]> jToks = javaLines.get(li);
            List<int[]> rawFg = extractColoredVisibleTokens(fgLines[li]);
            List<int[]> rawSh = (shLines != null && li < shLines.length)
                    ? extractColoredVisibleTokens(shLines[li]) : null;
            List<int[]> fToks = new ArrayList<>(rawFg.size());
            List<int[]> sToks = rawSh != null ? new ArrayList<>(rawSh.size()) : null;
            if (rawSh != null && rawFg.size() == rawSh.size()) {
                for (int idx = 0; idx < rawFg.size(); idx++) {
                    char fc = (char) rawFg.get(idx)[0];
                    if (fc == ' ' || fc == '\u00A0' || fc == '\r' || fc == '\t' || isInvisibleSpacerChar(fc)) {
                        continue;
                    }
                    fToks.add(rawFg.get(idx));
                    sToks.add(rawSh.get(idx));
                }
            } else {
                fToks.addAll(filterVisibleAuditTokens(rawFg));
                if (rawSh != null) {
                    sToks.addAll(filterNonSpaceTokensKeepingSpacers(rawSh));
                }
            }
            int n = Math.min(jToks.size(), fToks.size());
            float lineWorstFg = 0f, lineWorstSh = 0f;
            String lineFgMsg = null, lineShMsg = null;

            for (int k = 0; k < n; k++) {
                int[] jt = jToks.get(k);
                int[] ft = fToks.get(k);
                char fc = (char) ft[0];
                if (isFullColorSpriteGlyph(fc)) continue;

                int jRgb = jt[1];
                int jR = (jRgb >> 16) & 0xFF, jG = (jRgb >> 8) & 0xFF, jB = jRgb & 0xFF;

                int[] fgTex = resolveGlyphTextureRgb(fc);
                int actFgR = (ft[1] * fgTex[0] * fgBaseR) / (255 * 255);
                int actFgG = (ft[2] * fgTex[1] * fgBaseG) / (255 * 255);
                int actFgB = (ft[3] * fgTex[2] * fgBaseB) / (255 * 255);
                float fgDe = oklabDistance(jR, jG, jB, actFgR, actFgG, actFgB);
                compared++;
                sumFgDe += fgDe;
                if (fgDe > maxFgDe) maxFgDe = fgDe;
                if (fgDe > 0.065f && fgDe > lineWorstFg) {
                    lineWorstFg = fgDe;
                    lineFgMsg = String.format(java.util.Locale.ROOT,
                            "L%d:FG('%s' Java=#%02X%02X%02X vs Bed=#%02X%02X%02X[§%c,U+%04X] dE=%.3f!)",
                            li + 1, formatAuditCp(jt[0]), jR, jG, jB, actFgR, actFgG, actFgB,
                            (char) ft[4], (int) fc, fgDe);
                }

                if (sToks != null && k < sToks.size()) {
                    int[] st = sToks.get(k);
                    char sc = (char) st[0];
                    if (!isInvisibleSpacerChar(sc) && !isFullColorSpriteGlyph(sc)) {
                        int expShR = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 16) & 0xFF) : (jR / 4);
                        int expShG = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 8) & 0xFF) : (jG / 4);
                        int expShB = explicitShadowRgb >= 0 ? (explicitShadowRgb & 0xFF) : (jB / 4);
                        int[] shTex = resolveGlyphTextureRgb(sc);
                        int actShR = (st[1] * shTex[0] * shBaseR) / (255 * 255);
                        int actShG = (st[2] * shTex[1] * shBaseG) / (255 * 255);
                        int actShB = (st[3] * shTex[2] * shBaseB) / (255 * 255);
                        float shDe = oklabDistance(expShR, expShG, expShB, actShR, actShG, actShB);
                        shCompared++;
                        sumShDe += shDe;
                        if (shDe > maxShDe) maxShDe = shDe;
                        if (shDe > 0.075f && shDe > lineWorstSh) {
                            lineWorstSh = shDe;
                            lineShMsg = String.format(java.util.Locale.ROOT,
                                    "L%d:SH('%s' JavaSH=#%02X%02X%02X vs BedSH=#%02X%02X%02X[§%c,U+%04X] dE=%.3f!)",
                                    li + 1, formatAuditCp(jt[0]), expShR, expShG, expShB, actShR, actShG, actShB,
                                    (char) st[4], (int) sc, shDe);
                        }
                    }
                }
            }
            if (lineFgMsg != null) {
                if (failures == null) failures = new ArrayList<>(4);
                failures.add(lineFgMsg);
            }
            if (lineShMsg != null) {
                if (failures == null) failures = new ArrayList<>(4);
                failures.add(lineShMsg);
            }
        }
        return new JavaColorAuditResult(
                compared,
                compared > 0 ? (sumFgDe / compared) : 0f,
                maxFgDe,
                shCompared > 0 ? (sumShDe / shCompared) : 0f,
                maxShDe,
                failures == null ? null : String.join(" ; ", failures)
        );
    }

    /**
     * Multi-layer 24-bit {@code ActiveGradient} equivalent of {@link #auditJavaComponentVsBedrockRendered}:
     * evaluates the actual non-spacer FG layer's {@code setColor()} and SH layer's rendered RGB against
     * the original Java 24-bit {@link Component}.
     */
    public static JavaColorAuditResult auditJavaComponentVsBedrockLayers(
            Component rawComp,
            String[] fgLayerTexts, int[] fgLayerRgbs,
            String[] shLayerTexts, int[] shLayerRgbs,
            int explicitShadowRgb
    ) {
        if (rawComp == null || fgLayerTexts == null || fgLayerTexts.length == 0) {
            return JavaColorAuditResult.EMPTY;
        }
        List<List<int[]>> javaLines = extractJavaVisibleColorLines(rawComp);
        if (javaLines.isEmpty()) {
            return JavaColorAuditResult.EMPTY;
        }
        int numFg = fgLayerTexts.length;
        String[][] fgLinesByLayer = new String[numFg][];
        for (int m = 0; m < numFg; m++) {
            fgLinesByLayer[m] = fgLayerTexts[m] != null ? fgLayerTexts[m].split("\n", -1) : new String[0];
        }
        int numSh = shLayerTexts != null ? shLayerTexts.length : 0;
        String[][] shLinesByLayer = new String[numSh][];
        for (int m = 0; m < numSh; m++) {
            shLinesByLayer[m] = shLayerTexts[m] != null ? shLayerTexts[m].split("\n", -1) : new String[0];
        }

        int lineCount = Math.min(javaLines.size(), fgLinesByLayer[0].length);
        int compared = 0, shCompared = 0;
        float sumFgDe = 0f, maxFgDe = 0f, sumShDe = 0f, maxShDe = 0f;
        List<String> failures = null;

        for (int li = 0; li < lineCount; li++) {
            List<int[]> jToks = javaLines.get(li);
            List<int[]>[] fgLayerToks = new List[numFg];
            for (int m = 0; m < numFg; m++) {
                fgLayerToks[m] = li < fgLinesByLayer[m].length
                        ? filterNonSpaceTokensKeepingSpacers(extractColoredVisibleTokens(fgLinesByLayer[m][li]))
                        : java.util.Collections.emptyList();
            }
            List<int[]>[] shLayerToks = new List[numSh];
            for (int m = 0; m < numSh; m++) {
                shLayerToks[m] = li < shLinesByLayer[m].length
                        ? filterNonSpaceTokensKeepingSpacers(extractColoredVisibleTokens(shLinesByLayer[m][li]))
                        : java.util.Collections.emptyList();
            }
            // Build visible-character column indices (skipping columns where EVERY FG layer has an invisible spacer,
            // such as bold-space U+141F spacers that correspond to whitespace skipped in jToks).
            int maxCols = 0;
            for (int m = 0; m < numFg; m++) {
                if (fgLayerToks[m].size() > maxCols) maxCols = fgLayerToks[m].size();
            }
            int[] visCols = new int[maxCols];
            int visColCount = 0;
            for (int c = 0; c < maxCols; c++) {
                boolean hasVisible = false;
                for (int m = 0; m < numFg; m++) {
                    if (c < fgLayerToks[m].size() && !isInvisibleSpacerChar((char) fgLayerToks[m].get(c)[0])) {
                        hasVisible = true;
                        break;
                    }
                }
                if (hasVisible) visCols[visColCount++] = c;
            }
            float lineWorstFg = 0f, lineWorstSh = 0f;
            String lineFgMsg = null, lineShMsg = null;

            int cmpCount = Math.min(jToks.size(), visColCount);
            for (int k = 0; k < cmpCount; k++) {
                int[] jt = jToks.get(k);
                if (jt[0] == 0x9C00) continue; // full-color 3D ObjectComponent sprite
                int col = visCols[k];
                int jRgb = jt[1];
                int jR = (jRgb >> 16) & 0xFF, jG = (jRgb >> 8) & 0xFF, jB = jRgb & 0xFF;

                // Find active non-spacer FG glyph across layers at visible column col
                for (int m = 0; m < numFg; m++) {
                    if (col >= fgLayerToks[m].size()) continue;
                    int[] ft = fgLayerToks[m].get(col);
                    char fc = (char) ft[0];
                    if (isInvisibleSpacerChar(fc)) continue;
                    if (isFullColorSpriteGlyph(fc)) break;
                    int base = (fgLayerRgbs != null && m < fgLayerRgbs.length) ? fgLayerRgbs[m] : 0xFFFFFF;
                    int bR = (base >> 16) & 0xFF, bG = (base >> 8) & 0xFF, bB = base & 0xFF;
                    int[] tex = resolveGlyphTextureRgb(fc);
                    int actR = (ft[1] * tex[0] * bR) / (255 * 255);
                    int actG = (ft[2] * tex[1] * bG) / (255 * 255);
                    int actB = (ft[3] * tex[2] * bB) / (255 * 255);
                    float fgDe = oklabDistance(jR, jG, jB, actR, actG, actB);
                    compared++;
                    sumFgDe += fgDe;
                    if (fgDe > maxFgDe) maxFgDe = fgDe;
                    if (fgDe > 0.065f && fgDe > lineWorstFg) {
                        lineWorstFg = fgDe;
                        lineFgMsg = String.format(java.util.Locale.ROOT,
                                "L%d:FG%d('%s' Java=#%02X%02X%02X vs Bed=#%02X%02X%02X dE=%.3f!)",
                                li + 1, m, formatAuditCp(jt[0]), jR, jG, jB, actR, actG, actB, fgDe);
                    }
                    break;
                }

                // Find active non-spacer SH glyph across shadow layers at visible column col
                for (int m = 0; m < numSh; m++) {
                    if (col >= shLayerToks[m].size()) continue;
                    int[] st = shLayerToks[m].get(col);
                    char sc = (char) st[0];
                    if (isInvisibleSpacerChar(sc)) continue;
                    if (isFullColorSpriteGlyph(sc)) break;
                    int expShR = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 16) & 0xFF) : (jR / 4);
                    int expShG = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 8) & 0xFF) : (jG / 4);
                    int expShB = explicitShadowRgb >= 0 ? (explicitShadowRgb & 0xFF) : (jB / 4);
                    int base = (shLayerRgbs != null && m < shLayerRgbs.length) ? shLayerRgbs[m] : 0xFFFFFF;
                    int bR = (base >> 16) & 0xFF, bG = (base >> 8) & 0xFF, bB = base & 0xFF;
                    int[] tex = resolveGlyphTextureRgb(sc);
                    int actR = (st[1] * tex[0] * bR) / (255 * 255);
                    int actG = (st[2] * tex[1] * bG) / (255 * 255);
                    int actB = (st[3] * tex[2] * bB) / (255 * 255);
                    float shDe = oklabDistance(expShR, expShG, expShB, actR, actG, actB);
                    shCompared++;
                    sumShDe += shDe;
                    if (shDe > maxShDe) maxShDe = shDe;
                    if (shDe > 0.085f && shDe > lineWorstSh) {
                        lineWorstSh = shDe;
                        lineShMsg = String.format(java.util.Locale.ROOT,
                                "L%d:SH%d('%s' JavaSH=#%02X%02X%02X vs BedSH=#%02X%02X%02X dE=%.3f!)",
                                li + 1, m, formatAuditCp(jt[0]), expShR, expShG, expShB, actR, actG, actB, shDe);
                    }
                    break;
                }
            }
            if (lineFgMsg != null) {
                if (failures == null) failures = new ArrayList<>(4);
                failures.add(lineFgMsg);
            }
            if (lineShMsg != null) {
                if (failures == null) failures = new ArrayList<>(4);
                failures.add(lineShMsg);
            }
        }
        return new JavaColorAuditResult(
                compared,
                compared > 0 ? (sumFgDe / compared) : 0f,
                maxFgDe,
                shCompared > 0 ? (sumShDe / shCompared) : 0f,
                maxShDe,
                failures == null ? null : String.join(" ; ", failures)
        );
    }

    private static JavaColorAuditResult auditJavaFlattenedVsBedrock(
            List<List<int[]>> javaLines,
            String[] fgLines, int fgBaseR, int fgBaseG, int fgBaseB,
            String[] shLines, int shBaseR, int shBaseG, int shBaseB,
            int explicitShadowRgb
    ) {
        List<int[]> jFlat = new ArrayList<>();
        for (List<int[]> line : javaLines) jFlat.addAll(line);
        List<int[]> fFlat = new ArrayList<>();
        List<int[]> sFlat = shLines != null ? new ArrayList<>() : null;
        for (int li = 0; li < fgLines.length; li++) {
            List<int[]> rawFg = extractColoredVisibleTokens(fgLines[li]);
            List<int[]> rawSh = (shLines != null && li < shLines.length)
                    ? extractColoredVisibleTokens(shLines[li]) : null;
            if (rawSh != null && rawFg.size() == rawSh.size()) {
                for (int idx = 0; idx < rawFg.size(); idx++) {
                    char fc = (char) rawFg.get(idx)[0];
                    if (fc == ' ' || fc == '\u00A0' || fc == '\r' || fc == '\t' || isInvisibleSpacerChar(fc)) {
                        continue;
                    }
                    fFlat.add(rawFg.get(idx));
                    sFlat.add(rawSh.get(idx));
                }
            } else {
                fFlat.addAll(filterVisibleAuditTokens(rawFg));
                if (rawSh != null) {
                    sFlat.addAll(filterNonSpaceTokensKeepingSpacers(rawSh));
                }
            }
        }
        int n = Math.min(jFlat.size(), fFlat.size());
        int compared = 0, shCompared = 0;
        float sumFgDe = 0f, maxFgDe = 0f, sumShDe = 0f, maxShDe = 0f;
        String worstFgMsg = null, worstShMsg = null;
        for (int k = 0; k < n; k++) {
            int[] jt = jFlat.get(k);
            int[] ft = fFlat.get(k);
            char fc = (char) ft[0];
            if (isFullColorSpriteGlyph(fc)) continue;
            int jRgb = jt[1];
            int jR = (jRgb >> 16) & 0xFF, jG = (jRgb >> 8) & 0xFF, jB = jRgb & 0xFF;
            int[] fgTex = resolveGlyphTextureRgb(fc);
            int actFgR = (ft[1] * fgTex[0] * fgBaseR) / (255 * 255);
            int actFgG = (ft[2] * fgTex[1] * fgBaseG) / (255 * 255);
            int actFgB = (ft[3] * fgTex[2] * fgBaseB) / (255 * 255);
            float fgDe = oklabDistance(jR, jG, jB, actFgR, actFgG, actFgB);
            compared++;
            sumFgDe += fgDe;
            if (fgDe > maxFgDe) {
                maxFgDe = fgDe;
                if (fgDe > 0.065f) {
                    worstFgMsg = String.format(java.util.Locale.ROOT,
                            "FG('%s' Java=#%02X%02X%02X vs Bed=#%02X%02X%02X[§%c,U+%04X] dE=%.3f!)",
                            formatAuditCp(jt[0]), jR, jG, jB, actFgR, actFgG, actFgB, (char) ft[4], (int) fc, fgDe);
                }
            }
            if (sFlat != null && k < sFlat.size()) {
                int[] st = sFlat.get(k);
                char sc = (char) st[0];
                if (!isInvisibleSpacerChar(sc) && !isFullColorSpriteGlyph(sc)) {
                    int expShR = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 16) & 0xFF) : (jR / 4);
                    int expShG = explicitShadowRgb >= 0 ? ((explicitShadowRgb >> 8) & 0xFF) : (jG / 4);
                    int expShB = explicitShadowRgb >= 0 ? (explicitShadowRgb & 0xFF) : (jB / 4);
                    int[] shTex = resolveGlyphTextureRgb(sc);
                    int actShR = (st[1] * shTex[0] * shBaseR) / (255 * 255);
                    int actShG = (st[2] * shTex[1] * shBaseG) / (255 * 255);
                    int actShB = (st[3] * shTex[2] * shBaseB) / (255 * 255);
                    float shDe = oklabDistance(expShR, expShG, expShB, actShR, actShG, actShB);
                    shCompared++;
                    sumShDe += shDe;
                    if (shDe > maxShDe) {
                        maxShDe = shDe;
                        if (shDe > 0.075f) {
                            worstShMsg = String.format(java.util.Locale.ROOT,
                                    "SH('%s' JavaSH=#%02X%02X%02X vs BedSH=#%02X%02X%02X[§%c,U+%04X] dE=%.3f!)",
                                    formatAuditCp(jt[0]), expShR, expShG, expShB, actShR, actShG, actShB, (char) st[4], (int) sc, shDe);
                        }
                    }
                }
            }
        }
        String err = null;
        if (worstFgMsg != null && worstShMsg != null) err = worstFgMsg + " ; " + worstShMsg;
        else if (worstFgMsg != null) err = worstFgMsg;
        else if (worstShMsg != null) err = worstShMsg;
        return new JavaColorAuditResult(
                compared,
                compared > 0 ? (sumFgDe / compared) : 0f,
                maxFgDe,
                shCompared > 0 ? (sumShDe / shCompared) : 0f,
                maxShDe,
                err
        );
    }

    private static List<List<int[]>> extractJavaVisibleColorLines(Component root) {
        List<List<int[]>> lines = new ArrayList<>();
        lines.add(new ArrayList<>());
        collectJavaVisibleTokens(root, 0xFFFFFF, lines);
        return lines;
    }

    private static void collectJavaVisibleTokens(Component comp, int inheritedRgb, List<List<int[]>> lines) {
        if (comp == null) return;
        int effRgb = comp.color() != null ? (comp.color().value() & 0xFFFFFF) : inheritedRgb;
        if (comp instanceof net.kyori.adventure.text.TextComponent tc) {
            String s = tc.content();
            if (s != null && !s.isEmpty()) {
                int curRgb = effRgb;
                int len = s.length();
                int i = 0;
                while (i < len) {
                    char c = s.charAt(i);
                    if (c == '\u00A7' && i + 1 < len) {
                        char code = Character.toLowerCase(s.charAt(i + 1));
                        if (code == 'x' && i + 13 < len) {
                            int hex = parseAuditInlineHex(s, i);
                            if (hex >= 0) { curRgb = hex; i += 14; continue; }
                        }
                        if (code == 'r') { curRgb = 0xFFFFFF; i += 2; continue; }
                        int vRgb = bedrockLegacyCodeToRgb(code);
                        if (vRgb >= 0) { curRgb = vRgb; i += 2; continue; }
                        i += 2;
                        continue;
                    }
                    if (c == '\n') {
                        lines.add(new ArrayList<>());
                        i++;
                        continue;
                    }
                    int cp = Character.codePointAt(s, i);
                    int charCount = Character.charCount(cp);
                    i += charCount;
                    if (cp == ' ' || cp == '\u00A0' || cp == '\r' || cp == '\t'
                            || cp == '\u200B' || cp == '\u200C' || cp == '\u200D'
                            || cp == '\uFEFF' || cp == '\uFE0F' || (cp >= 0x2060 && cp <= 0x2064)) {
                        continue;
                    }
                    lines.get(lines.size() - 1).add(new int[]{cp, curRgb});
                }
            }
        } else if (comp.getClass().getSimpleName().contains("ObjectComponent")) {
            // Adventure ObjectComponent renders as 1 Bedrock sprite/spacer glyph (U+9C00..9CFF / U+9B2F);
            // emit a matching placeholder token so subsequent text tokens stay 1:1 index-aligned!
            lines.get(lines.size() - 1).add(new int[]{0x9C00, effRgb});
        }
        for (Component child : comp.children()) {
            collectJavaVisibleTokens(child, effRgb, lines);
        }
    }

    private static List<int[]> filterVisibleAuditTokens(List<int[]> raw) {
        List<int[]> out = new ArrayList<>(raw.size());
        for (int[] t : raw) {
            char c = (char) t[0];
            if (c == ' ' || c == '\u00A0' || c == '\r' || c == '\t' || isInvisibleSpacerChar(c)) {
                continue;
            }
            out.add(t);
        }
        return out;
    }

    private static List<int[]> filterNonSpaceTokensKeepingSpacers(List<int[]> raw) {
        List<int[]> out = new ArrayList<>(raw.size());
        for (int[] t : raw) {
            char c = (char) t[0];
            if (c == ' ' || c == '\u00A0' || c == '\r' || c == '\t') {
                continue;
            }
            out.add(t);
        }
        return out;
    }

    private static boolean isFullColorSpriteGlyph(char c) {
        return (c >= 0x9C00 && c <= 0x9CFF) || (c >= 0x8700 && c <= 0x8FFF) || (c >= 0x7C00 && c <= 0x7CFF);
    }

    private static String formatAuditCp(int cp) {
        if (cp >= 0x21 && cp <= 0x7E) return String.valueOf((char) cp);
        return String.format(java.util.Locale.ROOT, "U+%04X", cp);
    }

    private static int parseAuditInlineHex(String s, int idx) {
        if (idx + 13 >= s.length() || s.charAt(idx) != '\u00A7' || Character.toLowerCase(s.charAt(idx + 1)) != 'x') {
            return -1;
        }
        int rgb = 0;
        for (int k = 0; k < 6; k++) {
            if (s.charAt(idx + 2 + k * 2) != '\u00A7') return -1;
            int d = Character.digit(s.charAt(idx + 3 + k * 2), 16);
            if (d < 0) return -1;
            rgb = (rgb << 4) | d;
        }
        return rgb;
    }

    private static int bedrockLegacyCodeToRgb(char code) {
        return switch (code) {
            case '0' -> 0x000000;
            case '1' -> 0x0000AA;
            case '2' -> 0x00AA00;
            case '3' -> 0x00AAAA;
            case '4' -> 0xAA0000;
            case '5' -> 0xAA00AA;
            case '6' -> 0xFFAA00;
            case '7' -> 0xAAAAAA;
            case '8' -> 0x555555;
            case '9' -> 0x5555FF;
            case 'a' -> 0x55FF55;
            case 'b' -> 0x55FFFF;
            case 'c' -> 0xFF5555;
            case 'd' -> 0xFF55FF;
            case 'e' -> 0xFFFF55;
            case 'f' -> 0xFFFFFF;
            case 'g' -> 0xDDD605;
            case 'h' -> 0xE3D4D1;
            case 'i' -> 0xCECACA;
            case 'j' -> 0x443A3B;
            case 'm' -> 0x971607;
            case 'n' -> 0xB4684D;
            case 'p' -> 0xDEB12D;
            case 'q' -> 0x11A036;
            case 's' -> 0x2CBAA8;
            case 't' -> 0x21497B;
            case 'u' -> 0x9A5CC6;
            case 'v' -> 0xEB7114;
            default -> -1;
        };
    }
}
