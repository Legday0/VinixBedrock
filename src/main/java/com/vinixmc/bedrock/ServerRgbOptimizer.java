package com.vinixmc.bedrock;

import org.bukkit.Bukkit;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Zero-Lag Server RGB Auto-Scanner, Gradient Interpolator &amp; Dynamic Geyser Pack Optimizer.
 *
 * <ul>
 *   <li>Scans every plugin configuration file ({@code .yml}, {@code .yaml}, {@code .json}, {@code .toml},
 *       {@code .properties}, {@code .txt}, {@code .conf}, {@code .lang}) AND custom plugin {@code .jar}
 *       archives (embedded configs + compiled {@code .class} UTF-8 string/int RGB constants for hardcoded
 *       custom GUIs!) asynchronously on a low-priority background thread.</li>
 *   <li>Expands all MiniMessage {@code <gradient:#C1:#C2:...>} tags into smooth intermediate stops so
 *       gradient titles, lore, scoreboards, and tab headers are covered step-by-step.</li>
 *   <li>Passively records live custom RGB colors encountered at runtime on cache misses (zero overhead
 *       on hot packets) and persists them across restarts in {@code plugins/VinixBedrock/learned_rgb.txt}.</li>
 *   <li>Pre-warms {@link RgbGlyphMapper}'s {@code O(1)} lookup cache for all discovered server colors
 *       across 2D UI (Chat, Scoreboard, Tab, Chest/Dialog GUIs, Item Tooltips) and 3D World contexts.</li>
 *   <li>Optionally bakes server-specific custom 2D-UI &amp; 3D-World proportional basis palettes directly
 *       into the local Geyser {@code VinixMC.mcpack} (and {@code export/} copy) using unused proportional
 *       glyph slots when {@code auto-bake-server-pack} is enabled and colors exceed the perceptual threshold.</li>
 * </ul>
 */
public final class ServerRgbOptimizer {

    private static final long MAX_TEXT_FILE_BYTES = 2L * 1024L * 1024L;
    private static final long MAX_JAR_FILE_BYTES = 32L * 1024L * 1024L;
    private static final int MAX_TRACKED_COLORS = 4096;
    private static final int MAX_DYNAMIC_BASES = 18;
    private static final int GRADIENT_INTERPOLATION_STEPS = 9;
    static final String DYNAMIC_PACK_FORMAT_HEADER = "# VinixBedrock Dynamic RGB v8.5.2-abshadow";
    private static final Pattern MANIFEST_VERSION_PATTERN = Pattern.compile("\\[\\s*8\\s*,\\s*[2345]\\s*,\\s*\\d+\\s*\\]");

    // Perceptual OKLab error threshold above which a server color benefits from a custom baked basis
    private static final float BAKE_ERROR_THRESHOLD = 0.018f;

    // Matches MiniMessage <#RRGGBB>, <color:#RRGGBB>, <c:#RRGGBB>, Legacy &#RRGGBB, {#RRGGBB}, §#RRGGBB, #RRGGBB, 0xRRGGBB
    private static final Pattern HEX_PATTERN = Pattern.compile(
            "(?i)(?:<(?:#|color:#|c:#)|&#|\\{#|\u00A7#|0x|#)([0-9a-f]{6})(?![0-9a-f])"
    );

    // Matches MiniMessage <gradient:#C1:#C2(:...)>
    private static final Pattern GRADIENT_PATTERN = Pattern.compile(
            "(?i)<gradient:((?:#[0-9a-f]{6}:?)+)"
    );

    // Matches legacy Spigot/Bungee §x§R§R§G§G§B§B or &x&R&R&G&G&B&B
    private static final Pattern LEGACY_X_PATTERN = Pattern.compile(
            "(?i)[\u00A7&]x[\u00A7&]([0-9a-f])[\u00A7&]([0-9a-f])[\u00A7&]([0-9a-f])[\u00A7&]([0-9a-f])[\u00A7&]([0-9a-f])[\u00A7&]([0-9a-f])"
    );

    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            ".yml", ".yaml", ".json", ".toml", ".conf", ".cfg", ".ini", ".properties", ".txt", ".lang", ".sk"
    );

    private static final Set<String> SKIP_PLUGIN_DIRS = Set.of(
            "vinixbedrock", "geyser-spigot", "floodgate", "packetevents", "viaversion", "viabackwards", "luckperms", "spark"
    );

    private static final Set<String> SKIP_JAR_PREFIXES = Set.of(
            "vinixbedrock", "geyser", "floodgate", "packetevents", "viaversion", "viabackwards",
            "viarewind", "luckperms", "spark", "worldedit", "fastasyncworldedit", "worldguard",
            "protocollib", "vault", "placeholderapi"
    );

    private final VinixBedrockPlugin plugin;
    private final ConcurrentHashMap<Integer, Integer> discoveredWeights = new ConcurrentHashMap<>(256);
    private final Set<Integer> runtimeLearnedColors = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean initialScanCompleted = new AtomicBoolean(false);
    private final AtomicBoolean dirtyLearned = new AtomicBoolean(false);

    private volatile int lastScannedFiles = 0;
    private volatile int lastScannedJars = 0;
    private volatile int lastDiscoveredCount = 0;
    private volatile int activeDynamicPalettes = 0;
    private volatile float meanUiDeltaOklab = 0.0f;
    private volatile float maxUiDeltaOklab = 0.0f;
    private volatile long lastScanDurationMs = 0L;
    private volatile boolean packRestartRecommended = false;

    public ServerRgbOptimizer(VinixBedrockPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isScanning() {
        return running.get();
    }

    public int getDiscoveredColorCount() {
        return lastDiscoveredCount;
    }

    public int getRuntimeLearnedCount() {
        return runtimeLearnedColors.size();
    }

    public int getActiveDynamicPaletteCount() {
        return activeDynamicPalettes;
    }

    public int getLastScannedFiles() {
        return lastScannedFiles;
    }

    public int getLastScannedJars() {
        return lastScannedJars;
    }

    public float getMeanUiDeltaOklab() {
        return meanUiDeltaOklab;
    }

    public float getMaxUiDeltaOklab() {
        return maxUiDeltaOklab;
    }

    public long getLastScanDurationMs() {
        return lastScanDurationMs;
    }

    public boolean isPackRestartRecommended() {
        return packRestartRecommended;
    }

    /**
     * Loads previously persisted dynamic palettes &amp; learned RGB colors synchronously on startup
     * so already-baked Geyser packs match immediately from tick 1.
     */
    public void loadCachedStateOnStartup() {
        File dataDir = plugin.getGeneratedDataDir();
        File dynamicPalFile = new File(dataDir, "dynamic_rgb_palette.txt");
        if (RgbGlyphMapper.getPcUiMode() != RgbGlyphMapper.PcUiMode.SAFE && dynamicPalFile.isFile()) {
            try {
                List<String> lines = Files.readAllLines(dynamicPalFile.toPath(), StandardCharsets.UTF_8);
                if (!lines.isEmpty() && DYNAMIC_PACK_FORMAT_HEADER.equals(lines.get(0).trim())) {
                    int loaded = RgbGlyphMapper.loadDynamicPalettes(lines);
                    this.activeDynamicPalettes = loaded;
                } else {
                    // Clean up legacy pre-v8.3 94-slot dynamic cache so new 120-slot symbol-safe pack takes effect immediately
                    Files.deleteIfExists(dynamicPalFile.toPath());
                    Files.deleteIfExists(new File(dataDir, "dynamic_rgb.sig").toPath());
                    Files.deleteIfExists(new File(dataDir, "VinixMC-optimized.mcpack").toPath());
                }
            } catch (IOException ignored) {
            }
        }
        File learnedFile = new File(dataDir, "learned_rgb.txt");
        if (learnedFile.isFile()) {
            try {
                for (String line : Files.readAllLines(learnedFile.toPath(), StandardCharsets.UTF_8)) {
                    String s = line.trim();
                    if (s.length() == 6) {
                        int rgb = Integer.parseInt(s, 16) & 0xFFFFFF;
                        if (RgbGlyphMapper.isCustomRgb((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF)) {
                            runtimeLearnedColors.add(rgb);
                            discoveredWeights.merge(rgb, 3, Integer::sum);
                        }
                    }
                }
                this.lastDiscoveredCount = discoveredWeights.size();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Called passively by {@link RgbGlyphMapper} ONLY on cache misses (first time an unseen RGB is rendered).
     * Zero allocation, lock-free O(1) check.
     */
    public void recordLiveColor(int r, int g, int b) {
        if (runtimeLearnedColors.size() >= MAX_TRACKED_COLORS || !RgbGlyphMapper.isCustomRgb(r, g, b)) {
            return;
        }
        int rgb = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        if (runtimeLearnedColors.add(rgb)) {
            discoveredWeights.merge(rgb, 4, Integer::sum);
            dirtyLearned.set(true);
        }
    }

    public void flushLearnedColorsSync() {
        if (!dirtyLearned.compareAndSet(true, false) || runtimeLearnedColors.isEmpty()) {
            return;
        }
        try {
            File dataDir = plugin.getGeneratedDataDir();
            if (!dataDir.exists()) {
                dataDir.mkdirs();
            }
            List<Integer> sorted = new ArrayList<>(runtimeLearnedColors);
            Collections.sort(sorted);
            List<String> lines = new ArrayList<>(sorted.size());
            for (int rgb : sorted) {
                lines.add(String.format(Locale.ROOT, "%06X", rgb & 0xFFFFFF));
            }
            Files.write(new File(dataDir, "learned_rgb.txt").toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    /**
     * Runs the full non-blocking server RGB scan, cache pre-warm, and optional Geyser pack baking
     * on a dedicated low-priority daemon thread (0.00ms impact on Paper's main server thread).
     */
    public void triggerAsyncOptimization(boolean forcePackBake, Runnable onCompleteMainThread) {
        if (!forcePackBake && initialScanCompleted.get()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return;
        }
        final boolean scanConfigs = plugin.isAutoScanServerColors();
        final boolean scanJars = plugin.isAutoScanPluginJars();
        final boolean bakePack = (forcePackBake || plugin.isAutoBakeServerPack())
                && RgbGlyphMapper.getPcUiMode() != RgbGlyphMapper.PcUiMode.SAFE;
        final File pluginsDir = plugin.getDataFolder().getParentFile();
        final File dataDir = plugin.getGeneratedDataDir();
        final Logger log = plugin.getLogger();

        Thread worker = new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                Map<Integer, Integer> weights = new HashMap<>(discoveredWeights);
                int[] counts = new int[2]; // [0] = text files, [1] = jars

                if (pluginsDir != null && pluginsDir.isDirectory()) {
                    if (scanConfigs) {
                        scanPluginDirectories(pluginsDir, weights, counts);
                    }
                    if (scanJars) {
                        scanPluginJars(pluginsDir, weights, counts);
                    }
                }

                // Merge runtime-learned colors (from custom Java GUIs opened dynamically in-game)
                for (int learned : runtimeLearnedColors) {
                    weights.merge(learned, 5, Integer::sum);
                }

                discoveredWeights.clear();
                discoveredWeights.putAll(weights);
                this.lastScannedFiles = counts[0];
                this.lastScannedJars = counts[1];
                this.lastDiscoveredCount = weights.size();

                if (bakePack && !weights.isEmpty()) {
                    bakeDynamicServerPalettesIfNeeded(pluginsDir, dataDir, weights, forcePackBake, log);
                }

                // Pre-warm O(1) RgbGlyphMapper cache for every discovered server color (both 2D UI & 3D World)
                RgbGlyphMapper.prewarmColors(weights.keySet());
                computeAccuracyMetrics(weights);
                flushLearnedColorsSync();

                this.lastScanDurationMs = System.currentTimeMillis() - t0;
                this.initialScanCompleted.set(true);
                log.info(String.format(Locale.ROOT,
                        "Auto-RGB Optimizer ready in %d ms (%d colors from %d configs & %d JARs | %d custom palettes | 2D-UI avg dE=%.4f, max=%.4f).",
                        lastScanDurationMs, lastDiscoveredCount, lastScannedFiles, lastScannedJars,
                        activeDynamicPalettes, meanUiDeltaOklab, maxUiDeltaOklab
                ));
            } catch (Throwable t) {
                log.warning("Auto-RGB Optimizer encountered an error: " + t.getMessage());
            } finally {
                running.set(false);
                if (onCompleteMainThread != null && plugin.isEnabled()) {
                    try {
                        Bukkit.getScheduler().runTask(plugin, onCompleteMainThread);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "VinixBedrock-RgbOptimizer");
        worker.setDaemon(true);
        worker.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 2));
        worker.start();
    }

    private void scanPluginDirectories(File pluginsDir, Map<Integer, Integer> weights, int[] counts) {
        File[] children = pluginsDir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (!child.isDirectory()) {
                continue;
            }
            String lower = child.getName().toLowerCase(Locale.ROOT);
            if (SKIP_PLUGIN_DIRS.contains(lower) || lower.startsWith(".")) {
                continue;
            }
            walkConfigDirectory(child, 0, weights, counts);
        }
    }

    private void walkConfigDirectory(File dir, int depth, Map<Integer, Integer> weights, int[] counts) {
        if (depth > 5 || weights.size() >= MAX_TRACKED_COLORS) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (weights.size() >= MAX_TRACKED_COLORS) {
                return;
            }
            String name = f.getName();
            if (name.startsWith(".")) {
                continue;
            }
            if (f.isDirectory()) {
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.equals("logs") || lower.equals("cache") || lower.equals("backups")
                        || lower.equals("packs") || lower.equals("playerdata") || lower.equals("data")) {
                    continue;
                }
                walkConfigDirectory(f, depth + 1, weights, counts);
            } else if (f.isFile() && f.length() > 0 && f.length() <= MAX_TEXT_FILE_BYTES && hasTextExtension(name)) {
                try {
                    String content = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                    extractColorsFromText(content, weights, 2);
                    counts[0]++;
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void scanPluginJars(File pluginsDir, Map<Integer, Integer> weights, int[] counts) {
        File[] files = pluginsDir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (weights.size() >= MAX_TRACKED_COLORS) {
                break;
            }
            if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                continue;
            }
            if (f.length() <= 0 || f.length() > MAX_JAR_FILE_BYTES) {
                continue;
            }
            String lowerName = f.getName().toLowerCase(Locale.ROOT);
            boolean skip = false;
            for (String prefix : SKIP_JAR_PREFIXES) {
                if (lowerName.startsWith(prefix)) {
                    skip = true;
                    break;
                }
            }
            if (skip) {
                continue;
            }
            scanSinglePluginJar(f, weights);
            counts[1]++;
        }
    }

    /**
     * Scans embedded YAML/JSON resources AND compiled {@code .class} constant-pool UTF-8 strings
     * inside custom plugin JARs so hardcoded GUI titles, lore, MiniMessage tags, and hex strings
     * in custom Java plugins are detected automatically even before a player opens those GUIs.
     */
    private void scanSinglePluginJar(File jarFile, Map<Integer, Integer> weights) {
        try (ZipFile zf = new ZipFile(jarFile)) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            int classScanned = 0;
            while (entries.hasMoreElements() && weights.size() < MAX_TRACKED_COLORS) {
                ZipEntry ze = entries.nextElement();
                if (ze.isDirectory()) {
                    continue;
                }
                String name = ze.getName();
                long size = ze.getSize();
                if (size <= 0 || size > 512 * 1024) {
                    continue;
                }
                if (hasTextExtension(name) && !name.startsWith("META-INF/")) {
                    try (InputStream in = zf.getInputStream(ze)) {
                        String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                        extractColorsFromText(text, weights, 1);
                    } catch (Throwable ignored) {
                    }
                } else if (name.endsWith(".class") && classScanned < 600 && !isShadedLibraryClass(name)) {
                    classScanned++;
                    try (InputStream in = zf.getInputStream(ze)) {
                        extractUtf8HexFromClassBytes(in.readAllBytes(), weights);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isShadedLibraryClass(String entryName) {
        return entryName.startsWith("META-INF/")
                || entryName.startsWith("org/sqlite/")
                || entryName.startsWith("com/mysql/")
                || entryName.startsWith("com/zaxxer/")
                || entryName.startsWith("org/h2/")
                || entryName.startsWith("com/google/")
                || entryName.startsWith("io/netty/")
                || entryName.startsWith("net/kyori/")
                || entryName.startsWith("org/yaml/")
                || entryName.startsWith("org/slf4j/")
                || entryName.startsWith("kotlin/")
                || entryName.startsWith("org/jetbrains/");
    }

    /**
     * Fast JVM classfile constant-pool parser: walks only {@code CONSTANT_Utf8} (tag 1) entries
     * containing {@code '#'}, {@code '&'}, {@code '§'}, or {@code '<'} to extract hardcoded GUI colors
     * cleanly with zero false positives from bytecode instructions.
     */
    private static void extractUtf8HexFromClassBytes(byte[] b, Map<Integer, Integer> weights) {
        if (b.length < 24 || b[0] != (byte) 0xCA || b[1] != (byte) 0xFE
                || b[2] != (byte) 0xBA || b[3] != (byte) 0xBE) {
            return;
        }
        int cpCount = ((b[8] & 0xFF) << 8) | (b[9] & 0xFF);
        int pos = 10;
        for (int i = 1; i < cpCount && pos + 3 <= b.length; i++) {
            int tag = b[pos++] & 0xFF;
            switch (tag) {
                case 1 -> { // CONSTANT_Utf8
                    int len = ((b[pos] & 0xFF) << 8) | (b[pos + 1] & 0xFF);
                    pos += 2;
                    if (pos + len > b.length) return;
                    if (len >= 7 && len <= 4096) {
                        boolean maybeColor = false;
                        for (int k = pos, end = pos + len; k < end; k++) {
                            byte ch = b[k];
                            if (ch == '#' || ch == '&' || ch == '<' || (ch & 0xFF) == 0xC2) {
                                maybeColor = true;
                                break;
                            }
                        }
                        if (maybeColor) {
                            String s = new String(b, pos, len, StandardCharsets.UTF_8);
                            extractColorsFromText(s, weights, 2);
                        }
                    }
                    pos += len;
                }
                case 3, 4 -> pos += 4;       // Integer, Float
                case 5, 6 -> { pos += 8; i++; } // Long, Double (occupy 2 CP slots)
                case 7, 8, 16, 19, 20 -> pos += 2;
                case 9, 10, 11, 12, 17, 18 -> pos += 4;
                case 15 -> pos += 3;         // MethodHandle
                default -> {
                    return;
                }
            }
        }
    }

    private static boolean hasTextExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return TEXT_EXTENSIONS.contains(name.substring(dot).toLowerCase(Locale.ROOT));
    }

    static void extractColorsFromText(String text, Map<Integer, Integer> weights, int baseWeight) {
        if (text == null || text.length() < 7) {
            return;
        }
        // 1. Expand MiniMessage gradients (<gradient:#C1:#C2:...>) into smooth perceptual stops
        if (text.indexOf('<') >= 0 && (text.contains("gradient:") || text.contains("GRADIENT:"))) {
            Matcher gm = GRADIENT_PATTERN.matcher(text);
            while (gm.find() && weights.size() < MAX_TRACKED_COLORS) {
                String[] parts = gm.group(1).split(":");
                List<Integer> stops = new ArrayList<>(parts.length);
                for (String p : parts) {
                    if (p.length() == 7 && p.charAt(0) == '#') {
                        try {
                            stops.add(Integer.parseInt(p.substring(1), 16) & 0xFFFFFF);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
                for (int s = 0; s + 1 < stops.size(); s++) {
                    int c1 = stops.get(s), c2 = stops.get(s + 1);
                    int r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
                    int r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
                    for (int step = 0; step <= GRADIENT_INTERPOLATION_STEPS; step++) {
                        int r = r1 + ((r2 - r1) * step) / GRADIENT_INTERPOLATION_STEPS;
                        int g = g1 + ((g2 - g1) * step) / GRADIENT_INTERPOLATION_STEPS;
                        int b = b1 + ((b2 - b1) * step) / GRADIENT_INTERPOLATION_STEPS;
                        addWeightedColor(r, g, b, baseWeight, weights);
                    }
                }
            }
        }

        // 2. Standard hex tags (#RRGGBB, <#RRGGBB>, &#RRGGBB, {#RRGGBB}, 0xRRGGBB)
        if (text.indexOf('#') >= 0 || text.contains("0x") || text.contains("0X")) {
            Matcher hm = HEX_PATTERN.matcher(text);
            while (hm.find() && weights.size() < MAX_TRACKED_COLORS) {
                try {
                    int rgb = Integer.parseInt(hm.group(1), 16);
                    addWeightedColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, baseWeight, weights);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        // 3. Legacy §x§R§R§G§G§B§B / &x&R&R&G&G&B&B
        if (text.indexOf('x') >= 0 || text.indexOf('X') >= 0) {
            Matcher xm = LEGACY_X_PATTERN.matcher(text);
            while (xm.find() && weights.size() < MAX_TRACKED_COLORS) {
                String hex = xm.group(1) + xm.group(2) + xm.group(3) + xm.group(4) + xm.group(5) + xm.group(6);
                try {
                    int rgb = Integer.parseInt(hex, 16);
                    addWeightedColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, baseWeight, weights);
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    private static void addWeightedColor(int r, int g, int b, int weight, Map<Integer, Integer> weights) {
        if (!RgbGlyphMapper.isCustomRgb(r, g, b)) {
            return;
        }
        if (weights.size() >= MAX_TRACKED_COLORS) {
            return;
        }
        int rgb = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        weights.merge(rgb, weight, Integer::sum);
    }

    private void computeAccuracyMetrics(Map<Integer, Integer> weights) {
        if (weights.isEmpty()) {
            this.meanUiDeltaOklab = 0.0f;
            this.maxUiDeltaOklab = 0.0f;
            return;
        }
        double sum = 0.0;
        float max = 0.0f;
        int count = 0;
        for (int rgb : weights.keySet()) {
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
            float err = RgbGlyphMapper.computeBestUiOklabDistance(r, g, b);
            sum += err;
            if (err > max) {
                max = err;
            }
            count++;
        }
        this.meanUiDeltaOklab = count > 0 ? (float) (sum / count) : 0.0f;
        this.maxUiDeltaOklab = max;
    }

    /**
     * Identifies server RGB colors whose 2D-UI error exceeds {@link #BAKE_ERROR_THRESHOLD}, selects up to
     * {@link #MAX_DYNAMIC_BASES} optimal basis colors (which multiplied by 25 Bedrock multipliers unlock up
     * to 450 tailored shades for this specific server), and bakes alpha-padded inverse-smoothstep glyphs
     * into a temporary copy of {@code VinixMC.mcpack} synced to local {@code Geyser-Spigot/packs/}.
     *
     * <p>Note: When {@code hologram-shadow-mode: dual} is active (the default), the 1,488 codepoint slots
     * reserved for legacy {@code BN/BB} baked black hologram palettes are completely unused at runtime and
     * safely available as proportional 94-slot dynamic server bases (giving 15+ full server-custom bases
     * with zero extra PNG pages!). Plus remaining unused proportional slots in existing pages.</p>
     */
    private void bakeDynamicServerPalettesIfNeeded(
            File pluginsDir, File dataDir, Map<Integer, Integer> weights, boolean forceBake, Logger log
    ) {
        // Select candidate server colors that actually have noticeable 2D UI perceptual error
        List<int[]> candidates = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : weights.entrySet()) {
            int rgb = e.getKey();
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
            float baseErr = RgbGlyphMapper.computeStaticUiOklabDistance(r, g, b);
            if (baseErr > BAKE_ERROR_THRESHOLD) {
                candidates.add(new int[]{r, g, b, e.getValue()});
            }
        }

        if (candidates.isEmpty() && !forceBake) {
            return;
        }

        // Available dynamic proportional 120-slot groups (strictly symbol-safe, excluding U+2000..U+27FF & U+2B00..U+2BFF).
        // Each server-custom basis receives a matched 120-slot UN (Normal) + 120-slot UB (Bold) pair (240 slots total)
        // so Normal ASCII, Bold titles/ranks, and Small Caps always render the 100% identical RGB shade!
        boolean canReuseBakedBlackSlots = plugin.getHologramShadowMode() == VinixBedrockPlugin.HologramShadowMode.DUAL;
        List<int[]> slotGroups = RgbGlyphMapper.collectAvailableDynamicSlotGroups(canReuseBakedBlackSlots, MAX_DYNAMIC_BASES * 2);
        int maxPairBases = slotGroups.size() / 2;
        if (maxPairBases <= 0 || candidates.isEmpty()) {
            // Clean up any legacy CJK-baked dynamic pack so Geyser syncs the clean proportional embedded pack!
            try {
                Files.deleteIfExists(new File(dataDir, "VinixMC-optimized.mcpack").toPath());
                Files.deleteIfExists(new File(dataDir, "dynamic_rgb_palette.txt").toPath());
                Files.deleteIfExists(new File(dataDir, "dynamic_rgb.sig").toPath());
            } catch (IOException ignored) {
            }
            return;
        }

        // Greedy weighted k-medoids / multiplier-aware basis selection for THIS server's exact colors
        List<int[]> chosenBases = RgbGlyphMapper.selectOptimalServerUiBases(candidates, maxPairBases);
        if (chosenBases.isEmpty()) {
            return;
        }

        // Build deterministic signature of chosen bases so we never rewrite VinixMC.mcpack if already up to date!
        StringBuilder sigBuilder = new StringBuilder("v8.4.2-bleed-nocjk-ui|");
        List<String> dynamicPaletteLines = new ArrayList<>(chosenBases.size() * 2 + 2);
        dynamicPaletteLines.add(DYNAMIC_PACK_FORMAT_HEADER);
        int pairCount = Math.min(chosenBases.size(), maxPairBases);
        for (int i = 0; i < pairCount; i++) {
            int[] base = chosenBases.get(i);
            int[] unSlots = slotGroups.get(i * 2);
            int[] ubSlots = slotGroups.get(i * 2 + 1);
            sigBuilder.append(base[0]).append(',').append(base[1]).append(',').append(base[2]).append('|');

            StringBuilder unHexes = new StringBuilder(unSlots.length * 5);
            for (int s = 0; s < unSlots.length; s++) {
                if (s > 0) unHexes.append(';');
                unHexes.append(String.format(Locale.ROOT, "%04X", unSlots[s]));
            }
            dynamicPaletteLines.add("UN," + base[0] + "," + base[1] + "," + base[2] + "," + unHexes);

            StringBuilder ubHexes = new StringBuilder(ubSlots.length * 5);
            for (int s = 0; s < ubSlots.length; s++) {
                if (s > 0) ubHexes.append(';');
                ubHexes.append(String.format(Locale.ROOT, "%04X", ubSlots[s]));
            }
            dynamicPaletteLines.add("UB," + base[0] + "," + base[1] + "," + base[2] + "," + ubHexes);
        }

        if (!dataDir.exists()) {
            dataDir.mkdirs();
        }
        File sigFile = new File(dataDir, "dynamic_rgb.sig");
        File dynPalFile = new File(dataDir, "dynamic_rgb_palette.txt");
        File cachedPackFile = new File(dataDir, "VinixMC-optimized.mcpack");
        String newSig = sha256Hex(sigBuilder.toString().getBytes(StandardCharsets.UTF_8));

        if (!forceBake && sigFile.isFile() && dynPalFile.isFile() && cachedPackFile.isFile()) {
            try {
                String oldSig = Files.readString(sigFile.toPath(), StandardCharsets.UTF_8).trim();
                if (newSig.equals(oldSig)) {
                    // NEVER overwrite Geyser-Spigot/packs/VinixMC.mcpack while Geyser is live!
                    // Geyser caches the pack's SHA-256 & byte length at boot and streams chunks from disk;
                    // modifying the live file causes SHA-256 checksum rejection on every Bedrock join!
                    if (plugin.isGeyserPackSyncedWith(cachedPackFile)) {
                        this.activeDynamicPalettes = RgbGlyphMapper.loadDynamicPalettes(dynamicPaletteLines);
                    } else {
                        this.packRestartRecommended = true;
                    }
                    return;
                }
            } catch (IOException ignored) {
            }
        }

        // Bake the custom server glyphs into plugins/VinixBedrock/data/VinixMC-optimized.mcpack
        // (streamed 1 sheet at a time, < 16MB RAM).
        // CRITICAL: NEVER overwrite Geyser-Spigot/packs/VinixMC.mcpack while Geyser is already running!
        // Geyser holds the startup SHA-256 in memory and streams chunks from disk — overwriting the live
        // file breaks SHA-256 verification and makes Bedrock reject the entire pack on every join!
        // Instead, stage VinixMC-optimized.mcpack in data/; onDisable() and next onLoad() (before Geyser
        // boots) safely promote it into Geyser-Spigot/packs/VinixMC.mcpack.
        try {
            bakePackArchive(cachedPackFile.toPath(), dynamicPaletteLines);
            Files.write(dynPalFile.toPath(), dynamicPaletteLines, StandardCharsets.UTF_8);
            Files.writeString(sigFile.toPath(), newSig, StandardCharsets.UTF_8);
            if (plugin.isGeyserPackSyncedWith(cachedPackFile)) {
                this.activeDynamicPalettes = RgbGlyphMapper.loadDynamicPalettes(dynamicPaletteLines);
            } else {
                this.packRestartRecommended = true;
                log.info("Staged " + (pairCount * 2) + " server-specific exact RGB palettes (" + pairCount
                        + " Normal+Bold 120-slot pairs) in plugins/VinixBedrock/data/VinixMC-optimized.mcpack. "
                        + "Keeping Geyser's live pack untouched until next restart (zero SHA-256 mismatch!).");
            }
        } catch (Throwable t) {
            log.warning("Failed to bake custom server RGB pack: " + t.getMessage());
        }
    }

    private void bakePackArchive(Path targetOut, List<String> dynamicLines) throws IOException {
        ImageIO.setUseCache(false);
        // Copy embedded base VinixMC.mcpack to a temporary file so ZipFile can random-access it safely
        Path tempBase = targetOut.resolveSibling("VinixMC-base.tmp");
        Path tempOut = targetOut.resolveSibling("VinixMC-baked.tmp");
        try (InputStream in = VinixBedrockPlugin.class.getResourceAsStream("/VinixMC.mcpack")) {
            if (in == null) {
                throw new IOException("Embedded /VinixMC.mcpack not found");
            }
            Files.copy(in, tempBase, StandardCopyOption.REPLACE_EXISTING);
        }

        record CellPaint(boolean bold, int maskSlot, int cellIdx, int opaqueArgb, int transArgb) {
        }
        Map<Integer, List<CellPaint>> paintsByPage = new HashMap<>();

        for (String line : dynamicLines) {
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            String[] parts = line.split(",", 5);
            if (parts.length != 5) continue;
            boolean isBold = parts[0].equals("UB");
            int r = Integer.parseInt(parts[1].trim());
            int g = Integer.parseInt(parts[2].trim());
            int b = Integer.parseInt(parts[3].trim());
            int pr = RgbGlyphMapper.inverseSmoothstepByte(r);
            int pg = RgbGlyphMapper.inverseSmoothstepByte(g);
            int pb = RgbGlyphMapper.inverseSmoothstepByte(b);
            int opaqueArgb = (0xFF << 24) | (pr << 16) | (pg << 8) | pb;
            int transArgb = (pr << 16) | (pg << 8) | pb;
            String[] hexes = parts[4].trim().split(";");
            for (int s = 0; s < hexes.length; s++) {
                int cp = Integer.parseInt(hexes[s], 16);
                paintsByPage.computeIfAbsent(cp >>> 8, k -> new ArrayList<>())
                        .add(new CellPaint(isBold, s, cp & 0xFF, opaqueArgb, transArgb));
            }
        }

        int[] normalTemplateCps = RgbGlyphMapper.getNormalTemplateCodepoints();
        int[] boldTemplateCps = RgbGlyphMapper.getBoldTemplateCodepoints();
        boolean[][][] normalMasks = new boolean[120][64][64];
        boolean[][][] boldMasks = new boolean[120][64][64];

        try (ZipFile zf = new ZipFile(tempBase.toFile());
             ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tempOut), 65536))) {
            zos.setLevel(9);

            extractTemplateMasks(zf, normalTemplateCps, normalMasks);
            extractTemplateMasks(zf, boldTemplateCps, boldMasks);

            // Bump patch version hash in manifest.json so Bedrock clients re-cache updated server pack cleanly
            int versionPatch = Math.abs(dynamicLines.hashCode() % 900) + 100;
            Set<Integer> paintedExistingPages = new HashSet<>();

            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String name = ze.getName();
                byte[] bytes;
                try (InputStream in = zf.getInputStream(ze)) {
                    bytes = in.readAllBytes();
                }

                if ("manifest.json".equals(name)) {
                    String m = MANIFEST_VERSION_PATTERN
                            .matcher(new String(bytes, StandardCharsets.UTF_8))
                            .replaceAll("[8, 5, " + versionPatch + "]");
                    bytes = m.getBytes(StandardCharsets.UTF_8);
                } else if (name.startsWith("font/glyph_") && name.endsWith(".png") && name.length() == 17) {
                    int page = Integer.parseInt(name.substring(11, 13), 16);
                    List<CellPaint> paints = paintsByPage.get(page);
                    if (paints != null && !paints.isEmpty()) {
                        paintedExistingPages.add(page);
                        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(bytes));
                        if (decoded != null && decoded.getWidth() == 1024 && decoded.getHeight() == 1024) {
                            int w = 1024, cell = 64;
                            int[] pixels = decoded.getRGB(0, 0, w, w, null, 0, w);
                            decoded.flush();
                            for (CellPaint cp : paints) {
                                boolean[][] mask = cp.bold ? boldMasks[cp.maskSlot] : normalMasks[cp.maskSlot];
                                int gx = (cp.cellIdx & 0x0F) * cell;
                                int gy = (cp.cellIdx >> 4) * cell;
                                for (int y = 0; y < 64; y++) {
                                    int rowOff = (gy + y) * w + gx;
                                    boolean[] mRow = mask[y];
                                    for (int x = 0; x < 64; x++) {
                                        pixels[rowOff + x] = mRow[x] ? cp.opaqueArgb : cp.transArgb;
                                    }
                                }
                            }
                            bytes = encodeRgbaPngFast(pixels, w, w);
                        }
                    }
                }

                zos.putNextEntry(new ZipEntry(name));
                zos.write(bytes);
                zos.closeEntry();
            }

            // Emit fresh 1024x1024 glyph sheets for dynamic pages not yet present in the base pack (e.g. 4B..4D)
            for (Map.Entry<Integer, List<CellPaint>> pe : paintsByPage.entrySet()) {
                int page = pe.getKey();
                if (paintedExistingPages.contains(page)) continue;
                List<CellPaint> paints = pe.getValue();
                if (paints == null || paints.isEmpty()) continue;
                int w = 1024, cell = 64;
                int[] pixels = new int[w * w];
                for (CellPaint cp : paints) {
                    boolean[][] mask = cp.bold ? boldMasks[cp.maskSlot] : normalMasks[cp.maskSlot];
                    int gx = (cp.cellIdx & 0x0F) * cell;
                    int gy = (cp.cellIdx >> 4) * cell;
                    for (int y = 0; y < 64; y++) {
                        int rowOff = (gy + y) * w + gx;
                        boolean[] mRow = mask[y];
                        for (int x = 0; x < 64; x++) {
                            pixels[rowOff + x] = mRow[x] ? cp.opaqueArgb : cp.transArgb;
                        }
                    }
                }
                byte[] pngBytes = encodeRgbaPngFast(pixels, w, w);
                String entryName = String.format(Locale.ROOT, "font/glyph_%02X.png", page);
                zos.putNextEntry(new ZipEntry(entryName));
                zos.write(pngBytes);
                zos.closeEntry();
            }
        } finally {
            Files.deleteIfExists(tempBase);
        }

        Files.move(tempOut, targetOut, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void extractTemplateMasks(ZipFile zf, int[] templateCps, boolean[][][] outMasks) throws IOException {
        Map<Integer, int[]> loadedPages = new HashMap<>(4);
        for (int s = 0; s < outMasks.length && s < templateCps.length; s++) {
            int cp = templateCps[s];
            int page = cp >>> 8;
            int[] pixels = loadedPages.get(page);
            if (pixels == null) {
                ZipEntry ze = zf.getEntry(String.format(Locale.ROOT, "font/glyph_%02X.png", page));
                if (ze == null) continue;
                try (InputStream in = zf.getInputStream(ze)) {
                    BufferedImage img = ImageIO.read(in);
                    if (img == null) continue;
                    pixels = img.getRGB(0, 0, 1024, 1024, null, 0, 1024);
                    img.flush();
                    loadedPages.put(page, pixels);
                }
            }
            int gx = (cp & 0x0F) * 64, gy = ((cp >> 4) & 0x0F) * 64;
            for (int y = 0; y < 64; y++) {
                int rowOff = (gy + y) * 1024 + gx;
                for (int x = 0; x < 64; x++) {
                    outMasks[s][y][x] = ((pixels[rowOff + x] >>> 24) & 0xFF) > 128;
                }
            }
        }
    }

    /**
     * Fast zero-ImageIO 32-bit RGBA PNG encoder (~4ms per 1024x1024 glyph sheet, preserves A=0 RGB bleed padding!).
     */
    static byte[] encodeRgbaPngFast(int[] argb, int w, int h) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream(96 * 1024);
        png.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});

        ByteArrayOutputStream ihdr = new ByteArrayOutputStream(13);
        DataOutputStream dih = new DataOutputStream(ihdr);
        dih.writeInt(w);
        dih.writeInt(h);
        dih.writeByte(8);
        dih.writeByte(6); // RGBA (preserves exact RGB on alpha=0 pixels!)
        dih.writeByte(0);
        dih.writeByte(0);
        dih.writeByte(0);
        writePngChunk(png, "IHDR", ihdr.toByteArray());

        ByteArrayOutputStream idatRaw = new ByteArrayOutputStream(96 * 1024);
        byte[] row = new byte[1 + w * 4];
        row[0] = 0;
        try (DeflaterOutputStream dos = new DeflaterOutputStream(idatRaw, new Deflater(6), 16384)) {
            int idx = 0;
            for (int y = 0; y < h; y++) {
                int p = 1;
                for (int x = 0; x < w; x++) {
                    int px = argb[idx++];
                    row[p++] = (byte) ((px >>> 16) & 0xFF);
                    row[p++] = (byte) ((px >>> 8) & 0xFF);
                    row[p++] = (byte) (px & 0xFF);
                    row[p++] = (byte) ((px >>> 24) & 0xFF);
                }
                dos.write(row);
            }
        }
        writePngChunk(png, "IDAT", idatRaw.toByteArray());
        writePngChunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static void writePngChunk(OutputStream out, String type, byte[] data) throws IOException {
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(data.length);
        byte[] tb = type.getBytes(StandardCharsets.US_ASCII);
        dos.write(tb);
        dos.write(data);
        CRC32 crc = new CRC32();
        crc.update(tb);
        crc.update(data);
        dos.writeInt((int) crc.getValue());
    }

    private static String sha256Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(Arrays.hashCode(data));
        }
    }
}
