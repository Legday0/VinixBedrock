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
    static final String DYNAMIC_PACK_FORMAT_HEADER = "# VinixBedrock Dynamic RGB v8.5.3-clamped-ui";
    static final String CHEST24_FORMAT_HEADER = "# VinixBedrock Dynamic Chest24 v8.5.9";
    static final String BASE_SHA_PREFIX = "# base=";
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
    private final Set<Integer> observedChestTitleColors = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean initialScanCompleted = new AtomicBoolean(false);
    private final AtomicBoolean dirtyLearned = new AtomicBoolean(false);

    private volatile int lastScannedFiles = 0;
    private volatile int lastScannedJars = 0;
    private volatile int lastDiscoveredCount = 0;
    private volatile int activeDynamicPalettes = 0;
    private volatile int activeDynamicChest24Count = 0;
    private volatile int stagedDynamicChest24Count = 0;
    private volatile Set<Integer> stagedChest24Colors = Collections.emptySet();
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

    public int getActiveDynamicChest24Count() {
        return activeDynamicChest24Count;
    }

    public int getStagedDynamicChest24Count() {
        return stagedDynamicChest24Count;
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
     * Loads previously persisted dynamic palettes, dynamic Chest24 layers &amp; learned RGB colors
     * synchronously on startup so already-baked Geyser packs match immediately from tick 1.
     */
    public void loadCachedStateOnStartup() {
        File dataDir = plugin.getGeneratedDataDir();
        File optimizedPack = new File(dataDir, "VinixMC-optimized.mcpack");
        String embSha = plugin.getEmbeddedPackSha256Hex();
        boolean packSynced = optimizedPack.isFile() && plugin.isGeyserPackSyncedWith(optimizedPack);

        File dynamicPalFile = new File(dataDir, "dynamic_rgb_palette.txt");
        if (RgbGlyphMapper.getPcUiMode() != RgbGlyphMapper.PcUiMode.SAFE && dynamicPalFile.isFile()) {
            try {
                List<String> lines = Files.readAllLines(dynamicPalFile.toPath(), StandardCharsets.UTF_8);
                if (!lines.isEmpty() && DYNAMIC_PACK_FORMAT_HEADER.equals(lines.get(0).trim())) {
                    if (packSynced) {
                        int loaded = RgbGlyphMapper.loadDynamicPalettes(lines);
                        this.activeDynamicPalettes = loaded;
                    }
                } else {
                    Files.deleteIfExists(dynamicPalFile.toPath());
                    Files.deleteIfExists(new File(dataDir, "dynamic_rgb.sig").toPath());
                }
            } catch (IOException ignored) {
            }
        }

        File dynChestFile = new File(dataDir, "dynamic_chest_24bit.txt");
        if (dynChestFile.isFile()) {
            try {
                List<String> lines = Files.readAllLines(dynChestFile.toPath(), StandardCharsets.UTF_8);
                if (isValidDynamicChest24Lines(lines, embSha)) {
                    List<int[]> parsed = parseDynamicChest24Lines(lines);
                    Set<Integer> stagedSet = new HashSet<>(parsed.size() * 2);
                    for (int[] c : parsed) {
                        stagedSet.add(((c[0] & 0xFF) << 16) | ((c[1] & 0xFF) << 8) | (c[2] & 0xFF));
                    }
                    this.stagedChest24Colors = Collections.unmodifiableSet(stagedSet);
                    this.stagedDynamicChest24Count = parsed.size();
                    if (packSynced) {
                        BedrockChatPacketListener.setDynamicChest24BitColors(parsed);
                        this.activeDynamicChest24Count = BedrockChatPacketListener.getActiveDynamicChest24Count();
                    } else if (!parsed.isEmpty()) {
                        this.packRestartRecommended = true;
                    }
                } else {
                    Files.deleteIfExists(dynChestFile.toPath());
                    Files.deleteIfExists(new File(dataDir, "dynamic_rgb.sig").toPath());
                    Files.deleteIfExists(optimizedPack.toPath());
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

        File learnedChestFile = new File(dataDir, "learned_chest24.txt");
        if (learnedChestFile.isFile()) {
            try {
                for (String line : Files.readAllLines(learnedChestFile.toPath(), StandardCharsets.UTF_8)) {
                    String s = line.trim();
                    if (s.length() == 6) {
                        int rgb = Integer.parseInt(s, 16) & 0xFFFFFF;
                        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                        if (isEligibleDynamicChest24Color(r, g, b)) {
                            observedChestTitleColors.add(rgb);
                            discoveredWeights.merge(rgb, 32, Integer::sum);
                        }
                    }
                }
                this.lastDiscoveredCount = discoveredWeights.size();
            } catch (Throwable ignored) {
            }
        }
    }

    static boolean isValidDynamicChest24Lines(List<String> lines, String expectedBaseSha) {
        if (lines == null || lines.size() < 2) {
            return false;
        }
        if (!CHEST24_FORMAT_HEADER.equals(lines.get(0).trim())) {
            return false;
        }
        String baseLine = lines.get(1).trim();
        if (!baseLine.startsWith(BASE_SHA_PREFIX)) {
            return false;
        }
        return expectedBaseSha == null || expectedBaseSha.isEmpty()
                || expectedBaseSha.equals(baseLine.substring(BASE_SHA_PREFIX.length()).trim());
    }

    private static List<int[]> parseDynamicChest24Lines(List<String> lines) {
        List<int[]> out = new ArrayList<>();
        for (int i = 2; i < lines.size() && out.size() < BedrockChatPacketListener.MAX_DYNAMIC_CHEST24; i++) {
            String s = lines.get(i).trim();
            if (s.isEmpty() || s.charAt(0) == '#') continue;
            String[] p = s.split(",");
            if (p.length != 3) continue;
            try {
                int r = Integer.parseInt(p[0].trim()) & 0xFF;
                int g = Integer.parseInt(p[1].trim()) & 0xFF;
                int b = Integer.parseInt(p[2].trim()) & 0xFF;
                out.add(new int[]{ r, g, b });
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static boolean isEligibleDynamicChest24Color(int r, int g, int b) {
        if (!RgbGlyphMapper.isCustomRgb(r, g, b)) return false;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        if ((max - min) <= 18) return false; // skip near-neutral grays
        return !BedrockChatPacketListener.isMatchedByBuiltinChest24(r, g, b);
    }

    /**
     * Records a live Chest GUI title color observed on ANY server so it receives top priority
     * for auto-generated 24-bit resize-immune {@code ui/chest_screen.json} layers ({@code chest_rgb_19..42}).
     */
    public void recordPriorityChestTitleColor(int r, int g, int b) {
        if (!isEligibleDynamicChest24Color(r, g, b)) {
            return;
        }
        int rgb = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        boolean addedNew = observedChestTitleColors.add(rgb);
        runtimeLearnedColors.add(rgb);
        discoveredWeights.merge(rgb, 64, Integer::sum);
        if (addedNew) {
            dirtyLearned.set(true);
        }
    }

    /**
     * Returns {@code true} only if triggering a pack re-bake can actually improve coverage (either free
     * dynamic PNG glyph slots exist for drifting Lore/UI colors, or an uncovered live Chest GUI title color
     * is not yet staged in {@code dynamic_chest_24bit.txt}). Prevents pointless 6-second debug re-scans.
     */
    public boolean needsRebakeForDebug(
            java.util.Collection<Integer> driftingUiColors,
            java.util.Collection<Integer> uncoveredChestTitleColors
    ) {
        if (RgbGlyphMapper.getPcUiMode() == RgbGlyphMapper.PcUiMode.SAFE) {
            return false;
        }
        if (driftingUiColors != null && !driftingUiColors.isEmpty()) {
            boolean canReuseBakedBlackSlots = plugin.getHologramShadowMode() == VinixBedrockPlugin.HologramShadowMode.DUAL;
            List<int[]> slotGroups = RgbGlyphMapper.collectAvailableDynamicSlotGroups(canReuseBakedBlackSlots, 2);
            if (slotGroups.size() >= 2) {
                return true;
            }
        }
        if (uncoveredChestTitleColors != null && !uncoveredChestTitleColors.isEmpty()) {
            Set<Integer> staged = this.stagedChest24Colors;
            for (int rgb : uncoveredChestTitleColors) {
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if (!isEligibleDynamicChest24Color(r, g, b)) continue;
                boolean alreadyStaged = false;
                for (int sc : staged) {
                    int sr = (sc >> 16) & 0xFF, sg = (sc >> 8) & 0xFF, sb = sc & 0xFF;
                    if (Math.abs(sr - r) <= 2 && Math.abs(sg - g) <= 2 && Math.abs(sb - b) <= 2) {
                        alreadyStaged = true;
                        break;
                    }
                }
                if (!alreadyStaged) {
                    return true;
                }
            }
        }
        return false;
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

    /**
     * Records a drifting live Lore/2D-UI color detected by {@code /vinixbedrock debug} with high priority weight
     * so {@link #triggerAsyncOptimization(boolean, Runnable)} prioritizes baking an exact clamped palette for it.
     */
    public void recordPriorityLiveColor(int r, int g, int b) {
        if (!RgbGlyphMapper.isCustomRgb(r, g, b)) {
            return;
        }
        int rgb = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        runtimeLearnedColors.add(rgb);
        discoveredWeights.merge(rgb, 24, Integer::sum);
        dirtyLearned.set(true);
    }

    public void flushLearnedColorsSync() {
        if (!dirtyLearned.compareAndSet(true, false)
                || (runtimeLearnedColors.isEmpty() && observedChestTitleColors.isEmpty())) {
            return;
        }
        try {
            File dataDir = plugin.getGeneratedDataDir();
            if (!dataDir.exists()) {
                dataDir.mkdirs();
            }
            if (!runtimeLearnedColors.isEmpty()) {
                List<Integer> sorted = new ArrayList<>(runtimeLearnedColors);
                Collections.sort(sorted);
                List<String> lines = new ArrayList<>(sorted.size());
                for (int rgb : sorted) {
                    lines.add(String.format(Locale.ROOT, "%06X", rgb & 0xFFFFFF));
                }
                Files.write(new File(dataDir, "learned_rgb.txt").toPath(), lines, StandardCharsets.UTF_8);
            }
            if (!observedChestTitleColors.isEmpty()) {
                List<Integer> sorted = new ArrayList<>(observedChestTitleColors);
                Collections.sort(sorted);
                List<String> lines = new ArrayList<>(sorted.size());
                for (int rgb : sorted) {
                    lines.add(String.format(Locale.ROOT, "%06X", rgb & 0xFFFFFF));
                }
                Files.write(new File(dataDir, "learned_chest24.txt").toPath(), lines, StandardCharsets.UTF_8);
            }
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
                        "Auto-RGB Optimizer ready in %d ms (%d colors from %d configs & %d JARs | %d dynPalettes, %d/%d dynChest24 | 2D-UI avg dE=%.4f, max=%.4f).",
                        lastScanDurationMs, lastDiscoveredCount, lastScannedFiles, lastScannedJars,
                        activeDynamicPalettes, activeDynamicChest24Count, stagedDynamicChest24Count,
                        meanUiDeltaOklab, maxUiDeltaOklab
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
     * Selects up to {@link BedrockChatPacketListener#MAX_DYNAMIC_CHEST24} (24) distinct chromatic server RGB colors
     * to bake as resize-immune 24-bit JSON UI layers ({@code chest_rgb_19..42}, markers {@code U+9BA3..U+9BBA})
     * inside {@code ui/chest_screen.json} for ANY Minecraft server automatically.
     *
     * <p>Priority Tier 1: live-observed Chest GUI titles opened on this server ({@code observedChestTitleColors}).
     * Priority Tier 2: highest-weight distinct chromatic colors discovered across all plugin configs &amp; JARs.</p>
     */
    static List<int[]> selectDynamicChest24Colors(Set<Integer> priorityChestTitles, Map<Integer, Integer> weights) {
        int limit = BedrockChatPacketListener.MAX_DYNAMIC_CHEST24;
        List<int[]> chosen = new ArrayList<>(limit);

        // Tier 1: Live-observed Chest GUI title colors (tight +-2 dedup so every opened GUI gets exact dE=0.000)
        if (priorityChestTitles != null && !priorityChestTitles.isEmpty()) {
            List<Integer> tier1 = new ArrayList<>(priorityChestTitles);
            tier1.sort((a, b) -> {
                int cmp = Integer.compare(weights.getOrDefault(b, 0), weights.getOrDefault(a, 0));
                return cmp != 0 ? cmp : Integer.compare(a, b);
            });
            for (int rgb : tier1) {
                if (chosen.size() >= limit) break;
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if (!isEligibleDynamicChest24Color(r, g, b)) continue;
                boolean dup = false;
                for (int[] ex : chosen) {
                    if (Math.abs(ex[0] - r) <= 2 && Math.abs(ex[1] - g) <= 2 && Math.abs(ex[2] - b) <= 2) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) {
                    chosen.add(new int[]{ r, g, b });
                }
            }
        }

        // Tier 2: Top server config/JAR chromatic colors (perceptual OKLab dedup so 24 slots cover 24 distinct hues)
        if (chosen.size() < limit && weights != null && !weights.isEmpty()) {
            List<Map.Entry<Integer, Integer>> tier2 = new ArrayList<>(weights.entrySet());
            tier2.sort((a, b) -> {
                int cmp = Integer.compare(b.getValue(), a.getValue());
                return cmp != 0 ? cmp : Integer.compare(a.getKey(), b.getKey());
            });
            for (Map.Entry<Integer, Integer> e : tier2) {
                if (chosen.size() >= limit) break;
                int rgb = e.getKey();
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if (!isEligibleDynamicChest24Color(r, g, b)) continue;
                boolean nearDup = false;
                for (int[] ex : chosen) {
                    if ((Math.abs(ex[0] - r) <= 6 && Math.abs(ex[1] - g) <= 6 && Math.abs(ex[2] - b) <= 6)
                            || RgbGlyphMapper.oklabDistance(ex[0], ex[1], ex[2], r, g, b) < 0.030f) {
                        nearDup = true;
                        break;
                    }
                }
                if (!nearDup) {
                    chosen.add(new int[]{ r, g, b });
                }
            }
        }
        return chosen;
    }

    /**
     * Generates a complete, valid Bedrock JSON UI {@code ui/chest_screen.json} containing the 19 built-in
     * plus up to 24 dynamically discovered server-specific 24-bit Chest GUI title color layers.
     */
    static String buildChestScreenJson(List<int[]> dynamicChest24Rgb) {
        int[][] builtin = BedrockChatPacketListener.getBuiltinChest24BitColors();
        int dynCount = dynamicChest24Rgb != null
                ? Math.min(BedrockChatPacketListener.MAX_DYNAMIC_CHEST24, dynamicChest24Rgb.size())
                : 0;
        int[][] all = new int[builtin.length + dynCount][4];
        System.arraycopy(builtin, 0, all, 0, builtin.length);
        for (int i = 0; i < dynCount; i++) {
            int[] rgb = dynamicChest24Rgb.get(i);
            all[builtin.length + i] = new int[]{
                    BedrockChatPacketListener.DYNAMIC_CHEST24_MARKER_START + i,
                    rgb[0] & 0xFF, rgb[1] & 0xFF, rgb[2] & 0xFF
            };
        }

        StringBuilder stripExpr = new StringBuilder("#chest_title_raw");
        for (int[] c : all) {
            stripExpr.append(String.format(Locale.ROOT, " - '\\u%04x'", c[0]));
        }
        String stripStr = stripExpr.toString();

        StringBuilder sb = new StringBuilder(16384 + dynCount * 768);
        sb.append("{\n");
        sb.append("  \"namespace\": \"chest\",\n\n");
        sb.append("  \"chest_label\": {\n");
        sb.append("    \"type\": \"panel\",\n");
        sb.append("    \"size\": [ \"90%\", 10 ],\n");
        sb.append("    \"controls\": [\n");
        sb.append("      {\n");
        sb.append("        \"chest_title_wrap\": {\n");
        sb.append("          \"type\": \"panel\",\n");
        sb.append("          \"anchor_from\": \"top_left\",\n");
        sb.append("          \"anchor_to\": \"top_left\",\n");
        sb.append("          \"offset\": [ 0, 0 ],\n");
        sb.append("          \"size\": [ \"100%\", \"100%\" ],\n");
        sb.append("          \"property_bag\": {\n");
        sb.append("            \"#chest_title_raw\": \"$container_title\"\n");
        sb.append("          },\n");
        sb.append("          \"controls\": [\n");
        sb.append("            {\n");
        sb.append("              \"chest_title_default\": {\n");
        sb.append("                \"type\": \"label\",\n");
        sb.append("                \"anchor_from\": \"top_left\",\n");
        sb.append("                \"anchor_to\": \"top_left\",\n");
        sb.append("                \"offset\": [ 0, 0 ],\n");
        sb.append("                \"size\": [ \"100%\", \"default\" ],\n");
        sb.append("                \"max_size\": [ \"100%\", \"default\" ],\n");
        sb.append("                \"font_type\": \"default\",\n");
        sb.append("                \"backup_font_type\": \"default\",\n");
        sb.append("                \"shadow\": false,\n");
        sb.append("                \"color\": [ 0.25, 0.25, 0.25 ],\n");
        sb.append("                \"text\": \"$container_title\",\n");
        sb.append("                \"bindings\": [\n");
        sb.append("                  {\n");
        sb.append("                    \"binding_type\": \"view\",\n");
        sb.append("                    \"source_control_name\": \"chest_title_wrap\",\n");
        sb.append("                    \"source_property_name\": \"((").append(stripStr).append(") = #chest_title_raw)\",\n");
        sb.append("                    \"target_property_name\": \"#visible\"\n");
        sb.append("                  }\n");
        sb.append("                ]\n");
        sb.append("              }\n");
        sb.append("            }");

        for (int i = 0; i < all.length; i++) {
            int[] c = all[i];
            sb.append(",\n            {\n");
            sb.append("              \"chest_rgb_").append(i).append("\": {\n");
            sb.append("                \"type\": \"label\",\n");
            sb.append("                \"anchor_from\": \"top_left\",\n");
            sb.append("                \"anchor_to\": \"top_left\",\n");
            sb.append("                \"offset\": [ 0, 0 ],\n");
            sb.append("                \"size\": [ \"100%\", \"default\" ],\n");
            sb.append("                \"max_size\": [ \"100%\", \"default\" ],\n");
            sb.append("                \"font_type\": \"default\",\n");
            sb.append("                \"backup_font_type\": \"default\",\n");
            sb.append("                \"shadow\": false,\n");
            sb.append("                \"localize\": false,\n");
            sb.append(String.format(Locale.ROOT, "                \"color\": [ %.4f, %.4f, %.4f ],\n",
                    c[1] / 255.0, c[2] / 255.0, c[3] / 255.0));
            sb.append("                \"text\": \"#chest_title_clean\",\n");
            sb.append("                \"bindings\": [\n");
            sb.append("                  {\n");
            sb.append("                    \"binding_type\": \"view\",\n");
            sb.append("                    \"source_control_name\": \"chest_title_wrap\",\n");
            sb.append(String.format(Locale.ROOT, "                    \"source_property_name\": \"(not ((#chest_title_raw - '\\u%04x') = #chest_title_raw))\",\n", c[0]));
            sb.append("                    \"target_property_name\": \"#visible\"\n");
            sb.append("                  },\n");
            sb.append("                  {\n");
            sb.append("                    \"binding_type\": \"view\",\n");
            sb.append("                    \"source_control_name\": \"chest_title_wrap\",\n");
            sb.append("                    \"source_property_name\": \"(").append(stripStr).append(")\",\n");
            sb.append("                    \"target_property_name\": \"#chest_title_clean\"\n");
            sb.append("                  }\n");
            sb.append("                ]\n");
            sb.append("              }\n");
            sb.append("            }");
        }

        sb.append("\n          ]\n");
        sb.append("        }\n");
        sb.append("      }\n");
        sb.append("    ]\n");
        sb.append("  }\n");
        sb.append("}\n");
        return sb.toString();
    }

    /**
     * Generates a complete, valid Bedrock JSON UI {@code ui/pocket_containers.json} containing the 19 built-in
     * plus up to 24 dynamically discovered server-specific 24-bit Chest GUI title color layers for Pocket UI.
     */
    static String buildPocketContainersJson(List<int[]> dynamicChest24Rgb) {
        int[][] builtin = BedrockChatPacketListener.getBuiltinChest24BitColors();
        int dynCount = dynamicChest24Rgb != null
                ? Math.min(BedrockChatPacketListener.MAX_DYNAMIC_CHEST24, dynamicChest24Rgb.size())
                : 0;
        int[][] all = new int[builtin.length + dynCount][4];
        System.arraycopy(builtin, 0, all, 0, builtin.length);
        for (int i = 0; i < dynCount; i++) {
            int[] rgb = dynamicChest24Rgb.get(i);
            all[builtin.length + i] = new int[]{
                    BedrockChatPacketListener.DYNAMIC_CHEST24_MARKER_START + i,
                    rgb[0] & 0xFF, rgb[1] & 0xFF, rgb[2] & 0xFF
            };
        }

        StringBuilder stripExpr = new StringBuilder("#chest_title_raw");
        for (int[] c : all) {
            stripExpr.append(String.format(Locale.ROOT, " - '\\u%04x'", c[0]));
        }
        String stripStr = stripExpr.toString();

        StringBuilder sb = new StringBuilder(16384 + dynCount * 768);
        sb.append("{\n");
        sb.append("  \"namespace\": \"pocket_containers\",\n\n");
        sb.append("  \"vinix_container_header_panel\": {\n");
        sb.append("    \"type\": \"panel\",\n");
        sb.append("    \"layer\": 2,\n");
        sb.append("    \"size\": [ \"50%\", \"27px\" ],\n");
        sb.append("    \"anchor_from\": \"top_middle\",\n");
        sb.append("    \"anchor_to\": \"top_left\",\n");
        sb.append("    \"controls\": [\n");
        sb.append("      {\n");
        sb.append("        \"header_background\": {\n");
        sb.append("          \"type\": \"image\",\n");
        sb.append("          \"texture\": \"textures/ui/header_bar\"\n");
        sb.append("        }\n");
        sb.append("      },\n");
        sb.append("      {\n");
        sb.append("        \"pocket_title_wrap\": {\n");
        sb.append("          \"type\": \"panel\",\n");
        sb.append("          \"layer\": 2,\n");
        sb.append("          \"anchor_from\": \"center\",\n");
        sb.append("          \"anchor_to\": \"center\",\n");
        sb.append("          \"size\": [ \"100%\", \"100%\" ],\n");
        sb.append("          \"property_bag\": {\n");
        sb.append("            \"#chest_title_raw\": \"$container_title\"\n");
        sb.append("          },\n");
        sb.append("          \"controls\": [\n");
        sb.append("            {\n");
        sb.append("              \"pocket_title_default\": {\n");
        sb.append("                \"type\": \"label\",\n");
        sb.append("                \"layer\": 2,\n");
        sb.append("                \"anchor_from\": \"center\",\n");
        sb.append("                \"anchor_to\": \"center\",\n");
        sb.append("                \"font_type\": \"default\",\n");
        sb.append("                \"backup_font_type\": \"default\",\n");
        sb.append("                \"shadow\": false,\n");
        sb.append("                \"color\": \"$pocket_title_text_color\",\n");
        sb.append("                \"text\": \"$container_title\",\n");
        sb.append("                \"enable_profanity_filter\": true,\n");
        sb.append("                \"bindings\": [\n");
        sb.append("                  {\n");
        sb.append("                    \"binding_type\": \"view\",\n");
        sb.append("                    \"source_control_name\": \"pocket_title_wrap\",\n");
        sb.append("                    \"source_property_name\": \"((").append(stripStr).append(") = #chest_title_raw)\",\n");
        sb.append("                    \"target_property_name\": \"#visible\"\n");
        sb.append("                  }\n");
        sb.append("                ]\n");
        sb.append("              }\n");
        sb.append("            }");

        for (int i = 0; i < all.length; i++) {
            int[] c = all[i];
            sb.append(",\n            {\n");
            sb.append("              \"pocket_rgb_").append(i).append("\": {\n");
            sb.append("                \"type\": \"label\",\n");
            sb.append("                \"layer\": 2,\n");
            sb.append("                \"anchor_from\": \"center\",\n");
            sb.append("                \"anchor_to\": \"center\",\n");
            sb.append("                \"font_type\": \"default\",\n");
            sb.append("                \"backup_font_type\": \"default\",\n");
            sb.append("                \"shadow\": false,\n");
            sb.append("                \"localize\": false,\n");
            sb.append(String.format(Locale.ROOT, "                \"color\": [ %.4f, %.4f, %.4f ],\n",
                    c[1] / 255.0, c[2] / 255.0, c[3] / 255.0));
            sb.append("                \"text\": \"#chest_title_clean\",\n");
            sb.append("                \"bindings\": [\n");
            sb.append("                  {\n");
            sb.append("                    \"binding_type\": \"view\",\n");
            sb.append("                    \"source_control_name\": \"pocket_title_wrap\",\n");
            sb.append(String.format(Locale.ROOT, "                    \"source_property_name\": \"(not ((#chest_title_raw - '\\u%04x') = #chest_title_raw))\",\n", c[0]));
            sb.append("                    \"target_property_name\": \"#visible\"\n");
            sb.append("                  },\n");
            sb.append("                  {\n");
            sb.append("                    \"binding_type\": \"view\",\n");
            sb.append("                    \"source_control_name\": \"pocket_title_wrap\",\n");
            sb.append("                    \"source_property_name\": \"(").append(stripStr).append(")\",\n");
            sb.append("                    \"target_property_name\": \"#chest_title_clean\"\n");
            sb.append("                  }\n");
            sb.append("                ]\n");
            sb.append("              }\n");
            sb.append("            }");
        }

        sb.append("\n          ]\n");
        sb.append("        }\n");
        sb.append("      }\n");
        sb.append("    ]\n");
        sb.append("  },\n\n");
        sb.append("  \"header_area\": {\n");
        sb.append("    \"type\": \"panel\",\n");
        sb.append("    \"controls\": [\n");
        sb.append("      {\n");
        sb.append("        \"x@common.legacy_pocket_close_button\": {\n");
        sb.append("          \"layer\": 3\n");
        sb.append("        }\n");
        sb.append("      },\n");
        sb.append("      {\n");
        sb.append("        \"inventory_header@pocket_containers.header_panel\": {\n");
        sb.append("          \"$header_label\": \"chestScreen.header.player\",\n");
        sb.append("          \"$localize_title\": true\n");
        sb.append("        }\n");
        sb.append("      },\n");
        sb.append("      {\n");
        sb.append("        \"container_header@pocket_containers.vinix_container_header_panel\": {\n");
        sb.append("          \"layer\": 2,\n");
        sb.append("          \"anchor_from\": \"top_middle\"\n");
        sb.append("        }\n");
        sb.append("      }\n");
        sb.append("    ]\n");
        sb.append("  }\n");
        sb.append("}\n");
        return sb.toString();
    }

    /**
     * Automatically selects server-specific 24-bit Chest GUI title colors (up to 24 dynamic layers in
     * {@code ui/chest_screen.json}) plus any available proportional PNG basis palettes, and stages a
     * tailored {@code plugins/VinixBedrock/data/VinixMC-optimized.mcpack} promoted safely on next restart.
     */
    private void bakeDynamicServerPalettesIfNeeded(
            File pluginsDir, File dataDir, Map<Integer, Integer> weights, boolean forceBake, Logger log
    ) {
        // 1. Dynamic 24-bit Chest GUI title layers (works on ANY server even when proportional PNG pages are full!)
        List<int[]> chosenChest24 = selectDynamicChest24Colors(observedChestTitleColors, weights);

        // 2. Optional dynamic proportional 120-slot PNG pairs (if unused symbol-safe slots remain)
        List<int[]> candidates = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : weights.entrySet()) {
            int rgb = e.getKey();
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
            float baseErr = RgbGlyphMapper.computeStaticUiOklabDistance(r, g, b);
            if (baseErr > BAKE_ERROR_THRESHOLD) {
                candidates.add(new int[]{r, g, b, e.getValue()});
            }
        }
        boolean canReuseBakedBlackSlots = plugin.getHologramShadowMode() == VinixBedrockPlugin.HologramShadowMode.DUAL;
        List<int[]> slotGroups = candidates.isEmpty()
                ? Collections.emptyList()
                : RgbGlyphMapper.collectAvailableDynamicSlotGroups(canReuseBakedBlackSlots, MAX_DYNAMIC_BASES * 2);
        int maxPairBases = slotGroups.size() / 2;
        List<int[]> chosenBases = (maxPairBases > 0 && !candidates.isEmpty())
                ? RgbGlyphMapper.selectOptimalServerUiBases(candidates, maxPairBases)
                : Collections.emptyList();
        int pairCount = Math.min(chosenBases.size(), maxPairBases);

        if (pairCount <= 0 && chosenChest24.isEmpty()) {
            try {
                Files.deleteIfExists(new File(dataDir, "VinixMC-optimized.mcpack").toPath());
                Files.deleteIfExists(new File(dataDir, "dynamic_rgb_palette.txt").toPath());
                Files.deleteIfExists(new File(dataDir, "dynamic_chest_24bit.txt").toPath());
                Files.deleteIfExists(new File(dataDir, "dynamic_rgb.sig").toPath());
            } catch (IOException ignored) {
            }
            this.stagedDynamicChest24Count = 0;
            this.stagedChest24Colors = Collections.emptySet();
            return;
        }

        String embSha = plugin.getEmbeddedPackSha256Hex();
        StringBuilder sigBuilder = new StringBuilder("v8.5.10-pocket-chest24|").append(embSha).append('|');

        List<String> dynamicPaletteLines = new ArrayList<>(pairCount * 2 + 2);
        if (pairCount > 0) {
            dynamicPaletteLines.add(DYNAMIC_PACK_FORMAT_HEADER);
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
        }

        sigBuilder.append("CHEST24|");
        List<String> dynamicChestLines = new ArrayList<>(chosenChest24.size() + 2);
        Set<Integer> nextStagedChestSet = new HashSet<>(chosenChest24.size() * 2);
        if (!chosenChest24.isEmpty()) {
            dynamicChestLines.add(CHEST24_FORMAT_HEADER);
            dynamicChestLines.add(BASE_SHA_PREFIX + embSha);
            for (int[] rgb : chosenChest24) {
                sigBuilder.append(rgb[0]).append(',').append(rgb[1]).append(',').append(rgb[2]).append('|');
                dynamicChestLines.add(rgb[0] + "," + rgb[1] + "," + rgb[2]);
                nextStagedChestSet.add(((rgb[0] & 0xFF) << 16) | ((rgb[1] & 0xFF) << 8) | (rgb[2] & 0xFF));
            }
        }

        if (!dataDir.exists()) {
            dataDir.mkdirs();
        }
        File sigFile = new File(dataDir, "dynamic_rgb.sig");
        File dynPalFile = new File(dataDir, "dynamic_rgb_palette.txt");
        File dynChestFile = new File(dataDir, "dynamic_chest_24bit.txt");
        File cachedPackFile = new File(dataDir, "VinixMC-optimized.mcpack");
        String newSig = sha256Hex(sigBuilder.toString().getBytes(StandardCharsets.UTF_8));

        boolean requiredFilesPresent = sigFile.isFile() && cachedPackFile.isFile()
                && (pairCount == 0 || dynPalFile.isFile())
                && (chosenChest24.isEmpty() || dynChestFile.isFile());

        if (!forceBake && requiredFilesPresent) {
            try {
                String oldSig = Files.readString(sigFile.toPath(), StandardCharsets.UTF_8).trim();
                if (newSig.equals(oldSig)) {
                    this.stagedDynamicChest24Count = chosenChest24.size();
                    this.stagedChest24Colors = Collections.unmodifiableSet(nextStagedChestSet);
                    // NEVER overwrite Geyser-Spigot/packs/VinixMC.mcpack while Geyser is live!
                    if (plugin.isGeyserPackSyncedWith(cachedPackFile)) {
                        if (pairCount > 0) {
                            this.activeDynamicPalettes = RgbGlyphMapper.loadDynamicPalettes(dynamicPaletteLines);
                        }
                        if (!chosenChest24.isEmpty()) {
                            BedrockChatPacketListener.setDynamicChest24BitColors(chosenChest24);
                            this.activeDynamicChest24Count = BedrockChatPacketListener.getActiveDynamicChest24Count();
                        }
                        this.packRestartRecommended = false;
                    } else {
                        this.packRestartRecommended = true;
                    }
                    return;
                }
            } catch (IOException ignored) {
            }
        }

        // Bake the custom server pack into plugins/VinixBedrock/data/VinixMC-optimized.mcpack.
        // CRITICAL: NEVER overwrite Geyser-Spigot/packs/VinixMC.mcpack while Geyser is already running!
        // onDisable() and next onLoad() (before Geyser boots) safely promote it with zero SHA-256 mismatch.
        try {
            bakePackArchive(cachedPackFile.toPath(), dynamicPaletteLines, chosenChest24, newSig);
            if (pairCount > 0) {
                Files.write(dynPalFile.toPath(), dynamicPaletteLines, StandardCharsets.UTF_8);
            } else {
                Files.deleteIfExists(dynPalFile.toPath());
            }
            if (!chosenChest24.isEmpty()) {
                Files.write(dynChestFile.toPath(), dynamicChestLines, StandardCharsets.UTF_8);
            } else {
                Files.deleteIfExists(dynChestFile.toPath());
            }
            Files.writeString(sigFile.toPath(), newSig, StandardCharsets.UTF_8);
            this.stagedDynamicChest24Count = chosenChest24.size();
            this.stagedChest24Colors = Collections.unmodifiableSet(nextStagedChestSet);

            if (plugin.isGeyserPackSyncedWith(cachedPackFile)) {
                if (pairCount > 0) {
                    this.activeDynamicPalettes = RgbGlyphMapper.loadDynamicPalettes(dynamicPaletteLines);
                }
                if (!chosenChest24.isEmpty()) {
                    BedrockChatPacketListener.setDynamicChest24BitColors(chosenChest24);
                    this.activeDynamicChest24Count = BedrockChatPacketListener.getActiveDynamicChest24Count();
                }
                this.packRestartRecommended = false;
            } else {
                this.packRestartRecommended = true;
                log.info("Staged server-tailored pack (" + chosenChest24.size() + " dynamic 24-bit Chest GUI colors"
                        + (pairCount > 0 ? ", " + (pairCount * 2) + " RGB glyph palettes" : "")
                        + ") in plugins/VinixBedrock/data/VinixMC-optimized.mcpack. "
                        + "Will activate cleanly on next server restart (zero live SHA-256 mismatch).");
            }
        } catch (Throwable t) {
            log.warning("Failed to bake custom server RGB pack: " + t.getMessage());
        }
    }

    private void bakePackArchive(
            Path targetOut, List<String> dynamicLines, List<int[]> dynamicChest24, String sigHash
    ) throws IOException {
        ImageIO.setUseCache(false);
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

        if (dynamicLines != null) {
            for (String line : dynamicLines) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] parts = line.split(",", 5);
                if (parts.length != 5) continue;
                boolean isBold = parts[0].equals("UB");
                int r = Integer.parseInt(parts[1].trim());
                int g = Integer.parseInt(parts[2].trim());
                int b = Integer.parseInt(parts[3].trim());
                int[] rawRgb = RgbGlyphMapper.inverseSmoothstepRgb(r, g, b);
                int pr = rawRgb[0];
                int pg = rawRgb[1];
                int pb = rawRgb[2];
                int opaqueArgb = (0xFF << 24) | (pr << 16) | (pg << 8) | pb;
                int transArgb = (pr << 16) | (pg << 8) | pb;
                String[] hexes = parts[4].trim().split(";");
                for (int s = 0; s < hexes.length; s++) {
                    int cp = Integer.parseInt(hexes[s], 16);
                    paintsByPage.computeIfAbsent(cp >>> 8, k -> new ArrayList<>())
                            .add(new CellPaint(isBold, s, cp & 0xFF, opaqueArgb, transArgb));
                }
            }
        }

        byte[] dynamicChestScreenBytes = (dynamicChest24 != null && !dynamicChest24.isEmpty())
                ? buildChestScreenJson(dynamicChest24).getBytes(StandardCharsets.UTF_8)
                : null;
        byte[] dynamicPocketContainersBytes = (dynamicChest24 != null && !dynamicChest24.isEmpty())
                ? buildPocketContainersJson(dynamicChest24).getBytes(StandardCharsets.UTF_8)
                : null;

        boolean[][][] normalMasks = null;
        boolean[][][] boldMasks = null;

        try (ZipFile zf = new ZipFile(tempBase.toFile());
             ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tempOut), 65536))) {
            zos.setLevel(6);

            if (!paintsByPage.isEmpty()) {
                int[] normalTemplateCps = RgbGlyphMapper.getNormalTemplateCodepoints();
                int[] boldTemplateCps = RgbGlyphMapper.getBoldTemplateCodepoints();
                normalMasks = new boolean[120][64][64];
                boldMasks = new boolean[120][64][64];
                extractTemplateMasks(zf, normalTemplateCps, normalMasks);
                extractTemplateMasks(zf, boldTemplateCps, boldMasks);
            }

            // Bump patch version hash deterministically in manifest.json so Bedrock clients re-cache updated pack cleanly
            int versionPatch = Math.abs(sigHash.hashCode() % 900) + 100;
            Set<Integer> paintedExistingPages = new HashSet<>();
            boolean wroteChestScreen = false;
            boolean wrotePocketContainers = false;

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
                } else if ("ui/chest_screen.json".equals(name) && dynamicChestScreenBytes != null) {
                    bytes = dynamicChestScreenBytes;
                    wroteChestScreen = true;
                } else if ("ui/pocket_containers.json".equals(name) && dynamicPocketContainersBytes != null) {
                    bytes = dynamicPocketContainersBytes;
                    wrotePocketContainers = true;
                } else if (!paintsByPage.isEmpty() && name.startsWith("font/glyph_") && name.endsWith(".png") && name.length() == 17) {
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

            if (dynamicChestScreenBytes != null && !wroteChestScreen) {
                zos.putNextEntry(new ZipEntry("ui/chest_screen.json"));
                zos.write(dynamicChestScreenBytes);
                zos.closeEntry();
            }
            if (dynamicPocketContainersBytes != null && !wrotePocketContainers) {
                zos.putNextEntry(new ZipEntry("ui/pocket_containers.json"));
                zos.write(dynamicPocketContainersBytes);
                zos.closeEntry();
            }

            // Emit fresh 1024x1024 glyph sheets for dynamic pages not yet present in the base pack
            if (!paintsByPage.isEmpty()) {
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
