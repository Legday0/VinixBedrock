package com.vinixmc.bedrock;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.geysermc.floodgate.api.FloodgateApi;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class VinixBedrockPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    public enum ArabicShapingMode {
        MOBILE,
        ALL,
        OFF
    }

    public enum HologramShadowMode {
        BAKED,
        DUAL
    }

    private static final String PACK_RESOURCE = "/VinixMC.mcpack";
    private static final String PACK_FILENAME = "VinixMC.mcpack";
    private static final String GLASS_MAPPING_RESOURCE = "/vinix_flat_glass.json";
    private static final String GLASS_MAPPING_FILENAME = "vinix_flat_glass.json";

    private BedrockChatPacketListener packetListener;
    private PacketListenerCommon listenerRef;

    private volatile boolean hologramShadows = true;
    private volatile HologramShadowMode hologramShadowMode = HologramShadowMode.DUAL;
    private volatile boolean verticalBillboard = true;
    private volatile boolean hologramBgPaddingEnabled = false;
    private volatile float hologramBgPadLeft = 0.0f;
    private volatile float hologramBgPadRight = 0.0f;
    private volatile boolean debugHologramBg = false;
    private volatile boolean debugGradients = false;
    private volatile boolean flatGlassPanes = true;
    private volatile boolean bedrockTabList = true;
    private volatile boolean invisibleItemFrames = true;

    // Built-in core features (always enabled, not exposed in config.yml)
    private static final boolean rgbGradients = true;
    private static final boolean rgbMaterialMultipliers = true;
    private static final boolean scoreboardShadows = true;
    private static final boolean scoreboardDollarAlign = true;
    private static final boolean boldUnicodeFix = true;
    private static final boolean default8Symbols = true;
    private static final boolean mojangEmojis = true;
    private static final ArabicShapingMode arabicShapingMode = ArabicShapingMode.ALL;
    private static final boolean itemTooltips = true;
    private static final boolean writtenBooks = true;
    private static final boolean signs = true;
    private static final boolean disconnectMessages = true;
    private static final boolean mapSprites = true;
    private static final boolean stripSprites = true;
    private static final boolean stripCommandDescriptions = true;
    private static final boolean hideNamespacedCommands = true;
    private static final boolean autoSyncGeyserFiles = true;
    private static final boolean tabListShowPing = true;
    private static final boolean autoScanServerColors = true;
    private static final boolean autoScanPluginJars = true;
    private static final boolean autoBakeServerPack = true;
    private static final boolean bedrockFormsRgb = true;
    private ServerRgbOptimizer rgbOptimizer;
    private volatile String embeddedPackSha256Hex;

    ServerRgbOptimizer getRgbOptimizer() {
        return rgbOptimizer;
    }

    String getEmbeddedPackSha256Hex() {
        String cached = this.embeddedPackSha256Hex;
        if (cached != null) {
            return cached;
        }
        try (InputStream in = VinixBedrockPlugin.class.getResourceAsStream(PACK_RESOURCE)) {
            if (in != null) {
                byte[] bytes = in.readAllBytes();
                String hex = bytesToHexShort(sha256(bytes));
                this.embeddedPackSha256Hex = hex;
                return hex;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private volatile boolean guiGlassSwapReady = false;
    private volatile String flatGlassStatusDetail = "not checked yet";
    private volatile Boolean geyserCustomContentEnabled = null;
    private volatile boolean geyserCommandHookActive = false;
    private volatile boolean debugHolograms = false;
    private volatile boolean debugRgb = false;
    private volatile java.util.logging.Handler liveDebugLogHandler = null;
    private volatile Object savedGeyserCommandRegistry;
    private volatile Object savedGeyserCommandMap;
    private volatile boolean geyserImplMissing = false;
    private volatile java.lang.reflect.Method cachedGeyserGetInstance;
    private volatile java.lang.reflect.Method cachedGeyserCommandRegistry;
    private volatile Field cachedGeyserCommandMapField;
    private final java.util.concurrent.atomic.AtomicBoolean pendingGlassCheck = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Map<Command, String> savedBukkitDescriptions = new IdentityHashMap<>();

    @Override
    public void onLoad() {
        // Respect auto-sync-geyser-files before Geyser-Spigot enables:
        // If an auto-baked server-optimized VinixMC-optimized.mcpack already exists from a previous run,
        // sync that tailored pack into Geyser-Spigot/packs/ right before Geyser boots!
        saveDefaultConfig();
        syncBestAvailableResourcePack();
        syncEmbeddedGlassMappings();
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();
        if (autoSyncGeyserFiles && !isGeyserAlreadyStarted()) {
            syncBestAvailableResourcePack();
            syncEmbeddedGlassMappings();
        }
        this.rgbOptimizer = new ServerRgbOptimizer(this);
        this.rgbOptimizer.loadCachedStateOnStartup();
        RgbGlyphMapper.setRgbOptimizer(this.rgbOptimizer);
        checkGeyserCustomContentConfig();

        this.packetListener = new BedrockChatPacketListener(this);
        for (Player p : Bukkit.getOnlinePlayers()) {
            this.packetListener.setCreative(p.getUniqueId(), p.getGameMode() == GameMode.CREATIVE);
        }
        this.listenerRef = PacketEvents.getAPI().getEventManager().registerListener(
                this.packetListener,
                PacketListenerPriority.HIGH
        );

        Bukkit.getPluginManager().registerEvents(this, this);

        if (getCommand("vinixbedrock") != null) {
            getCommand("vinixbedrock").setExecutor(this);
            getCommand("vinixbedrock").setTabCompleter(this);
        }

        if (stripCommandDescriptions) {
            boolean hasOnline = !Bukkit.getOnlinePlayers().isEmpty();
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (stripCommandDescriptions) stripCommandDescriptions(hasOnline);
            }, 1L);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (stripCommandDescriptions) stripCommandDescriptions(hasOnline);
            }, 40L);
        }
        if (flatGlassPanes) {
            refreshGeyserFlatGlassStatus(false);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (flatGlassPanes) refreshGeyserFlatGlassStatus(true);
            }, 20L);
        }
        if (rgbGradients && rgbOptimizer != null && (autoScanServerColors || autoScanPluginJars || autoBakeServerPack)) {
            // Fallback trigger 60 ticks after onEnable() in case VinixBedrock was hot-loaded after ServerLoadEvent
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (rgbOptimizer != null) {
                    rgbOptimizer.triggerAsyncOptimization(false, null);
                }
            }, 60L);
        }

        getLogger().info("VinixBedrock v" + getPluginMeta().getVersion() + " enabled ("
                + EmojiPuaMapper.getLoadedCount() + " Mojang emojis, "
                + SpriteMapper.getLoadedCount() + " item sprites, "
                + RgbGlyphMapper.getPaletteCount() + " RGB palettes ["
                + RgbGlyphMapper.getDistinct2dUiShadeCount() + " 2D-UI / "
                + RgbGlyphMapper.getDistinct3dWorldShadeCount() + " 3D shades], "
                + FlatGlassPaneMapper.getMappedCount() + " flat glass panes, "
                + "rgb=" + rgbGradients
                + ", auto-rgb=" + autoScanServerColors
                + ", tooltips=" + itemTooltips
                + ", arabic=" + arabicShapingMode.name().toLowerCase(Locale.ROOT)
                + ", flat-glass=" + flatGlassPanes + ").");
    }

    @Override
    public void onDisable() {
        // Unregister PacketEvents listener FIRST so no Netty threads enter callbacks during teardown
        stopLiveDebugLogMirror();
        if (listenerRef != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(listenerRef);
            listenerRef = null;
        }
        RgbGlyphMapper.setRgbOptimizer(null);
        BedrockChatPacketListener.setDynamicChest24BitColors(java.util.Collections.emptyList());
        if (rgbOptimizer != null) {
            rgbOptimizer.flushLearnedColorsSync();
            rgbOptimizer = null;
        }
        Bukkit.getScheduler().cancelTasks(this);
        applyGeyserCommandDescriptionHook(false);
        restoreBukkitCommandDescriptions();
        savedGeyserCommandRegistry = null;
        savedGeyserCommandMap = null;
        if (packetListener != null) {
            packetListener.cleanupAll();
            packetListener = null;
        }
        // Safely promote any newly staged data/VinixMC-optimized.mcpack during server shutdown
        // so the next startup has it ready BEFORE Geyser loads packs (never overwritten while live!).
        if (autoSyncGeyserFiles) {
            syncBestAvailableResourcePack();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerLoad(ServerLoadEvent event) {
        if (stripCommandDescriptions) {
            stripCommandDescriptions(false);
        }
        if (flatGlassPanes) {
            // Run 1 tick and 40 ticks after ServerLoadEvent so Geyser-Spigot finishes GeyserImpl.start()
            Bukkit.getScheduler().runTaskLater(this, () -> refreshGeyserFlatGlassStatus(true), 1L);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (!guiGlassSwapReady) {
                    refreshGeyserFlatGlassStatus(true);
                }
            }, 40L);
        }
        if (rgbGradients && rgbOptimizer != null && (autoScanServerColors || autoScanPluginJars || autoBakeServerPack)) {
            // Run async server RGB scan 20 ticks after ServerLoadEvent so every plugin on the server
            // has already generated its default config/GUI YAML files, with 0ms impact on server startup!
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (rgbOptimizer != null) {
                    rgbOptimizer.triggerAsyncOptimization(false, null);
                }
            }, 20L);
            // Periodic lightweight flush of any newly learned live GUI colors every 5 minutes
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                if (rgbOptimizer != null) {
                    rgbOptimizer.flushLearnedColorsSync();
                }
            }, 6000L, 6000L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommandSend(PlayerCommandSendEvent event) {
        if (stripCommandDescriptions) {
            // Hook Geyser's SpigotCommandRegistry (also catches /geyser reload).
            // Only fall back to clearing Bukkit descriptions if local Geyser hook is unavailable
            // so Java /help keeps full command descriptions on local Geyser-Spigot servers!
            boolean hooked = applyGeyserCommandDescriptionHook(true) || geyserCommandHookActive;
            if (!hooked) {
                clearBukkitCommandDescriptions();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerCommandSendFilter(PlayerCommandSendEvent event) {
        if (hideNamespacedCommands && isBedrockPlayer(event.getPlayer())) {
            event.getCommands().removeIf(cmd -> cmd != null && cmd.indexOf(':') >= 0);
        }
    }

    private static boolean isBedrockPlayer(Player player) {
        if (player == null) {
            return false;
        }
        try {
            FloodgateApi api = FloodgateApi.getInstance();
            return api != null && api.isFloodgatePlayer(player.getUniqueId());
        } catch (Throwable ignored) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (packetListener != null) {
            Player p = event.getPlayer();
            packetListener.setCreative(p.getUniqueId(), p.getGameMode() == GameMode.CREATIVE);
            if (isGeyserDebugBridgeNeeded()) {
                packetListener.updatePlayerCamera(p);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (packetListener != null && isGeyserDebugBridgeNeeded()
                && packetListener.needsBukkitCameraUpdate(event.getPlayer().getUniqueId())) {
            packetListener.updatePlayerCamera(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (packetListener != null && isGeyserDebugBridgeNeeded()
                && packetListener.needsBukkitCameraUpdate(event.getPlayer().getUniqueId())) {
            packetListener.updatePlayerCamera(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerGameModeChange(PlayerGameModeChangeEvent event) {
        if (packetListener != null) {
            packetListener.setCreative(event.getPlayer().getUniqueId(), event.getNewGameMode() == GameMode.CREATIVE);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (packetListener != null) {
            Player p = event.getPlayer();
            packetListener.getTabListManager().onGlobalPlayerQuit(p.getUniqueId(), p.getName());
            packetListener.removePlayerState(p.getUniqueId());
        }
    }

    public boolean isRgbGradients() {
        return rgbGradients;
    }

    public boolean isHologramShadows() {
        return hologramShadows;
    }

    public HologramShadowMode getHologramShadowMode() {
        return hologramShadowMode;
    }

    public boolean isDualDebugShadowsEnabled() {
        return hologramShadows && hologramShadowMode == HologramShadowMode.DUAL;
    }

    public boolean isVerticalBillboard() {
        return verticalBillboard;
    }

    public boolean isHologramBgPaddingEnabled() {
        return hologramBgPaddingEnabled;
    }

    public boolean hasActiveHologramBgPadding() {
        return hologramBgPaddingEnabled
                && (hologramBgPadLeft > 0f || hologramBgPadRight > 0f);
    }

    public float getHologramBgPadLeft() {
        return hologramBgPadLeft;
    }

    public float getHologramBgPadRight() {
        return hologramBgPadRight;
    }

    public boolean isDebugHologramBg() {
        return debugHologramBg;
    }

    public boolean isDebugGradients() {
        return debugGradients;
    }

    public boolean isGeyserDebugBridgeNeeded() {
        return isDualDebugShadowsEnabled() || verticalBillboard || rgbGradients || hasActiveHologramBgPadding();
    }

    public boolean isScoreboardShadows() {
        return scoreboardShadows;
    }

    public boolean isScoreboardDollarAlign() {
        return scoreboardDollarAlign;
    }

    public boolean isBoldUnicodeFix() {
        return boldUnicodeFix;
    }

    public boolean isDefault8Symbols() {
        return default8Symbols;
    }

    public boolean isMojangEmojis() {
        return mojangEmojis;
    }

    public ArabicShapingMode getArabicShapingMode() {
        return arabicShapingMode;
    }

    public boolean isItemTooltips() {
        return itemTooltips;
    }

    public boolean isWrittenBooks() {
        return writtenBooks;
    }

    public boolean isSigns() {
        return signs;
    }

    public boolean isDisconnectMessages() {
        return disconnectMessages;
    }

    public boolean isMapSprites() {
        return mapSprites;
    }

    public boolean isStripSprites() {
        return stripSprites;
    }

    public boolean isStripCommandDescriptions() {
        return stripCommandDescriptions;
    }

    public boolean isHideNamespacedCommands() {
        return hideNamespacedCommands;
    }

    public boolean isFlatGlassPanes() {
        return flatGlassPanes;
    }

    public boolean isGuiGlassSwapReady() {
        return flatGlassPanes && guiGlassSwapReady;
    }

    public String getFlatGlassStatusDetail() {
        return flatGlassStatusDetail;
    }

    public void refreshGeyserFlatGlassStatusAsyncSafe() {
        if (!isEnabled() || !flatGlassPanes || guiGlassSwapReady) {
            return;
        }
        if (!pendingGlassCheck.compareAndSet(false, true)) {
            return;
        }
        try {
            Bukkit.getScheduler().runTask(this, () -> {
                pendingGlassCheck.set(false);
                if (isEnabled() && flatGlassPanes && !guiGlassSwapReady) {
                    refreshGeyserFlatGlassStatus(false);
                }
            });
        } catch (Throwable ignored) {
            pendingGlassCheck.set(false);
        }
    }

    public boolean isDebugHolograms() {
        return debugHolograms;
    }

    public boolean isDebugRgb() {
        return debugRgb;
    }

    public boolean isBedrockTabList() {
        return bedrockTabList;
    }

    public boolean isTabListShowPing() {
        return tabListShowPing;
    }

    public boolean isInvisibleItemFrames() {
        return invisibleItemFrames;
    }

    public boolean isAutoScanServerColors() {
        return autoScanServerColors;
    }

    public boolean isAutoScanPluginJars() {
        return autoScanPluginJars;
    }

    public boolean isAutoBakeServerPack() {
        return autoBakeServerPack;
    }

    public boolean isBedrockFormsRgb() {
        return bedrockFormsRgb;
    }

    public boolean shouldFixArabicForPlayer(java.util.UUID uuid) {
        if (packetListener != null) {
            return packetListener.shouldFixArabic(uuid);
        }
        return arabicShapingMode == ArabicShapingMode.ALL;
    }

    public void reloadSettings() {
        reloadConfig();
        RgbGlyphMapper.setMaterialMultipliersEnabled(rgbMaterialMultipliers);
        RgbGlyphMapper.setPcUiMode(RgbGlyphMapper.PcUiMode.SMOOTHSTEP);

        this.hologramShadows = getConfig().getBoolean("hologram-shadows", true);
        String modeRaw = getConfig().getString("hologram-shadow-mode", "dual");
        if (modeRaw == null) {
            this.hologramShadowMode = HologramShadowMode.DUAL;
        } else {
            this.hologramShadowMode = switch (modeRaw.trim().toLowerCase(Locale.ROOT)) {
                case "baked" -> HologramShadowMode.BAKED;
                default -> HologramShadowMode.DUAL;
            };
        }
        this.verticalBillboard = getConfig().getBoolean("vertical-billboard", true);
        this.bedrockTabList = getConfig().getBoolean("bedrock-tab-list", true);
        this.flatGlassPanes = getConfig().getBoolean("flat-glass-panes", true);
        this.invisibleItemFrames = getConfig().getBoolean("invisible-item-frames", true);
    }

    /**
     * Suppresses ALL command descriptions sent to Bedrock clients.
     * Prefers hooking Geyser-Spigot's SpigotCommandRegistry (so Java /help keeps descriptions untouched),
     * falling back to clearing Bukkit command descriptions (with full restore support) only if Geyser
     * is running on a separate Proxy.
     */
    public int stripCommandDescriptions(boolean notifyPlayers) {
        boolean hookedNow = applyGeyserCommandDescriptionHook(true);
        int cleared = 0;
        if (!geyserCommandHookActive) {
            cleared = clearBukkitCommandDescriptions();
        }
        if (cleared > 0 || hookedNow) {
            if (cleared > 0) {
                getLogger().info("Cleared descriptions on " + cleared + " Bukkit commands for clean Bedrock autocomplete.");
            }
            if (notifyPlayers) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.updateCommands();
                }
            }
        }
        return cleared;
    }

    private int clearBukkitCommandDescriptions() {
        int cleared = 0;
        try {
            Map<String, Command> known = Bukkit.getCommandMap().getKnownCommands();
            if (known != null && !known.isEmpty()) {
                Set<Command> visited = Collections.newSetFromMap(new IdentityHashMap<>());
                for (Command cmd : known.values()) {
                    if (cmd == null || !visited.add(cmd)) {
                        continue;
                    }
                    // Skip ephemeral VanillaCommandWrapper instances created per-lookup by Paper's BukkitBrigForwardingMap
                    if (cmd.getClass().getName().endsWith("VanillaCommandWrapper")) {
                        continue;
                    }
                    String desc = cmd.getDescription();
                    if (desc != null && !desc.isEmpty()) {
                        savedBukkitDescriptions.putIfAbsent(cmd, desc);
                        cmd.setDescription("");
                        cleared++;
                    }
                }
            }
        } catch (Throwable t) {
            getLogger().warning("Could not strip command descriptions: " + t.getMessage());
        }
        return cleared;
    }

    private void restoreBukkitCommandDescriptions() {
        if (savedBukkitDescriptions.isEmpty()) {
            return;
        }
        int restored = 0;
        for (Map.Entry<Command, String> entry : savedBukkitDescriptions.entrySet()) {
            try {
                entry.getKey().setDescription(entry.getValue());
                restored++;
            } catch (Throwable ignored) {
            }
        }
        savedBukkitDescriptions.clear();
        if (restored > 0) {
            getLogger().info("Restored original descriptions on " + restored + " Bukkit commands.");
        }
    }

    /**
     * Hooks Geyser-Spigot's SpigotCommandRegistry.commandMap so Geyser returns "" for ALL
     * server commands (Mojang vanilla commands, Paper Brigadier commands, and all Bukkit
     * plugin commands) without modifying Paper's vanilla command permissions or breaking Java /help.
     */
    private boolean applyGeyserCommandDescriptionHook(boolean suppress) {
        if (geyserImplMissing) {
            this.geyserCommandHookActive = false;
            return false;
        }
        try {
            java.lang.reflect.Method getInst = this.cachedGeyserGetInstance;
            java.lang.reflect.Method getReg = this.cachedGeyserCommandRegistry;
            if (getInst == null || getReg == null) {
                Class<?> geyserImplClass = Class.forName("org.geysermc.geyser.GeyserImpl");
                getInst = geyserImplClass.getMethod("getInstance");
                getReg = geyserImplClass.getMethod("commandRegistry");
                this.cachedGeyserGetInstance = getInst;
                this.cachedGeyserCommandRegistry = getReg;
            }
            Object geyser = getInst.invoke(null);
            if (geyser == null) {
                return false;
            }
            Object registry = getReg.invoke(geyser);
            if (registry == null) {
                return false;
            }
            Field commandMapField = this.cachedGeyserCommandMapField;
            if (commandMapField == null || !commandMapField.getDeclaringClass().isInstance(registry)) {
                commandMapField = findField(registry.getClass(), "commandMap");
                if (commandMapField == null) {
                    return false;
                }
                commandMapField.setAccessible(true);
                this.cachedGeyserCommandMapField = commandMapField;
            }
            Object current = commandMapField.get(registry);
            if (suppress) {
                if (current != null) {
                    this.savedGeyserCommandRegistry = registry;
                    this.savedGeyserCommandMap = current;
                    commandMapField.set(registry, null);
                    this.geyserCommandHookActive = true;
                    getLogger().info("Hooked Geyser SpigotCommandRegistry to suppress all command descriptions on Bedrock (Java /help intact).");
                    return true;
                }
                if (registry == this.savedGeyserCommandRegistry && this.savedGeyserCommandMap != null) {
                    this.geyserCommandHookActive = true;
                }
            } else {
                this.geyserCommandHookActive = false;
                if (current == null && this.savedGeyserCommandMap != null && registry == this.savedGeyserCommandRegistry) {
                    commandMapField.set(registry, this.savedGeyserCommandMap);
                    return true;
                }
            }
        } catch (ClassNotFoundException ignored) {
            // Geyser-Spigot not present in this JVM (e.g. running on proxy)
            this.geyserImplMissing = true;
            this.geyserCommandHookActive = false;
        } catch (Throwable t) {
            this.geyserCommandHookActive = false;
            getLogger().warning("Could not hook Geyser SpigotCommandRegistry: " + t.getMessage());
        }
        return false;
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    /**
     * Returns the dedicated subfolder {@code plugins/VinixBedrock/data/} for all auto-generated
     * cache/optimizer files (keeping the plugin root clean with only {@code config.yml}).
     * Automatically migrates any legacy root-level generated files on first access.
     */
    File getGeneratedDataDir() {
        File dir = new File(getDataFolder(), "data");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String[] legacyFiles = {
                "learned_rgb.txt",
                "dynamic_rgb_palette.txt",
                "dynamic_rgb.sig",
                "VinixMC-optimized.mcpack"
        };
        for (String name : legacyFiles) {
            File oldFile = new File(getDataFolder(), name);
            if (oldFile.isFile()) {
                File newFile = new File(dir, name);
                try {
                    if (!newFile.exists()) {
                        Files.move(oldFile.toPath(), newFile.toPath());
                    } else {
                        Files.deleteIfExists(oldFile.toPath());
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return dir;
    }

    private void syncBestAvailableResourcePack() {
        if (autoBakeServerPack) {
            File genDir = getGeneratedDataDir();
            File optimized = new File(genDir, "VinixMC-optimized.mcpack");
            File dynPal = new File(genDir, "dynamic_rgb_palette.txt");
            File dynChest = new File(genDir, "dynamic_chest_24bit.txt");
            if (optimized.isFile() && optimized.length() > 1024) {
                String embSha = getEmbeddedPackSha256Hex();
                boolean validChest = false;
                boolean validPal = false;
                try {
                    if (dynChest.isFile()) {
                        List<String> lines = Files.readAllLines(dynChest.toPath(), java.nio.charset.StandardCharsets.UTF_8);
                        validChest = ServerRgbOptimizer.isValidDynamicChest24Lines(lines, embSha);
                    }
                    if (dynPal.isFile()) {
                        List<String> lines = Files.readAllLines(dynPal.toPath(), java.nio.charset.StandardCharsets.UTF_8);
                        validPal = !lines.isEmpty() && ServerRgbOptimizer.DYNAMIC_PACK_FORMAT_HEADER.equals(lines.get(0).trim());
                    }
                    if (validChest || validPal) {
                        syncOptimizedPackToGeyser(optimized);
                        return;
                    }
                    // Stale or older-plugin-version optimized pack -> clean up and sync fresh embedded pack
                    Files.deleteIfExists(dynPal.toPath());
                    Files.deleteIfExists(dynChest.toPath());
                    Files.deleteIfExists(new File(genDir, "dynamic_rgb.sig").toPath());
                    Files.deleteIfExists(optimized.toPath());
                } catch (IOException ignored) {
                }
            }
        }
        syncEmbeddedResourcePack();
    }

    /**
     * Returns {@code true} if local Geyser-Spigot has already initialized its instance and loaded
     * resource packs into memory. Used to guarantee we NEVER overwrite {@code VinixMC.mcpack} on
     * disk while Geyser is actively serving it (which would break Bedrock SHA-256 verification!).
     */
    private static boolean isGeyserAlreadyStarted() {
        try {
            Class<?> geyserImplClass = Class.forName("org.geysermc.geyser.GeyserImpl");
            return geyserImplClass.getMethod("getInstance").invoke(null) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Read-only check: returns {@code true} if {@code Geyser-Spigot/packs/VinixMC.mcpack} on disk
     * already has the exact same SHA-256 hash as {@code candidatePackFile} (never modifies any file).
     */
    boolean isGeyserPackSyncedWith(File candidatePackFile) {
        if (candidatePackFile == null || !candidatePackFile.isFile()) {
            return false;
        }
        try {
            File pluginsDir = getDataFolder().getParentFile();
            if (pluginsDir == null || !pluginsDir.isDirectory()) {
                return false;
            }
            File geyserDir = resolveGeyserDataFolder(pluginsDir);
            if (geyserDir == null) {
                return false;
            }
            File targetFile = new File(new File(geyserDir, "packs"), PACK_FILENAME);
            if (!targetFile.isFile() || targetFile.length() != candidatePackFile.length()) {
                return false;
            }
            byte[] candHash = sha256(Files.readAllBytes(candidatePackFile.toPath()));
            byte[] liveHash = sha256(Files.readAllBytes(targetFile.toPath()));
            return candHash != null && liveHash != null && Arrays.equals(candHash, liveHash);
        } catch (Throwable ignored) {
            return false;
        }
    }

    boolean syncOptimizedPackToGeyser(File optimizedPackFile) {
        if (!autoSyncGeyserFiles || optimizedPackFile == null || !optimizedPackFile.isFile()) {
            return false;
        }
        try {
            byte[] packBytes = Files.readAllBytes(optimizedPackFile.toPath());
            byte[] packHash = sha256(packBytes);
            File pluginsDir = getDataFolder().getParentFile();
            if (pluginsDir != null && pluginsDir.isDirectory()) {
                File geyserDir = resolveGeyserDataFolder(pluginsDir);
                if (geyserDir != null) {
                    File targetFile = new File(new File(geyserDir, "packs"), PACK_FILENAME);
                    return writeIfChangedBool(targetFile, packBytes, packHash, PACK_FILENAME, "Geyser packs [Server-RGB Optimized]");
                }
            }
        } catch (IOException e) {
            getLogger().warning("Failed to sync optimized server pack: " + e.getMessage());
        }
        return false;
    }

    private void syncEmbeddedResourcePack() {
        syncEmbeddedGeyserFile(PACK_RESOURCE, PACK_FILENAME, "packs", "Geyser packs");
    }

    private void syncEmbeddedGlassMappings() {
        syncEmbeddedGeyserFile(GLASS_MAPPING_RESOURCE, GLASS_MAPPING_FILENAME, "custom_mappings", "Geyser custom_mappings");
    }

    private void refreshGeyserFlatGlassStatus(boolean logIfMissing) {
        checkGeyserCustomContentConfig();
        try {
            Class<?> geyserImplClass = Class.forName("org.geysermc.geyser.GeyserImpl");
            Object geyser = geyserImplClass.getMethod("getInstance").invoke(null);
            if (geyser == null) {
                this.guiGlassSwapReady = false;
                this.flatGlassStatusDetail = "GeyserImpl.getInstance() is null (still starting)";
                return;
            }
            Class<?> regClass = Class.forName("org.geysermc.geyser.registry.Registries");
            Object itemsRegistry = regClass.getField("ITEMS").get(null);
            Object mapObj = itemsRegistry.getClass().getMethod("get").invoke(itemsRegistry);
            String foundVia = findVinixGlassInGeyserItems(mapObj);
            boolean found = (foundVia != null);

            boolean prev = this.guiGlassSwapReady;
            this.guiGlassSwapReady = found;
            if (found) {
                this.flatGlassStatusDetail = "ACTIVE (" + foundVia + ")";
                if (!prev) {
                    getLogger().info("Verified Geyser loaded 17 flat 2D glass pane mappings (" + foundVia + ") — flat GUI glass ACTIVE!");
                }
            } else {
                if (Boolean.FALSE.equals(geyserCustomContentEnabled)) {
                    this.flatGlassStatusDetail = "DISABLED in Geyser config.yml (set enable-custom-content: true & restart)";
                } else {
                    this.flatGlassStatusDetail = "NOT LOADED in Geyser Registries.ITEMS (full restart required after installing/syncing vinix_flat_glass.json)";
                }
                if (logIfMissing) {
                    getLogger().warning("Geyser has NOT loaded custom_mappings/vinix_flat_glass.json yet ("
                            + this.flatGlassStatusDetail + "). Keeping normal glass panes until loaded.");
                }
            }
        } catch (ClassNotFoundException ignored) {
            // Geyser-Spigot not on this server (e.g. Proxy setup)
            this.guiGlassSwapReady = false;
            this.flatGlassStatusDetail = "PROXY MODE (Geyser-Spigot not local; run /vinixbedrock export and copy to Proxy Geyser)";
        } catch (Throwable t) {
            this.guiGlassSwapReady = false;
            this.flatGlassStatusDetail = "ERROR: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            if (logIfMissing) {
                getLogger().warning("Could not verify Geyser flat glass mappings: " + this.flatGlassStatusDetail);
            }
        }
    }

    /**
     * Version-resilient check across Geyser 2.2 .. 2.9+ ItemMappings internals to detect whether
     * vinix_gui_gray_stained_glass_pane was registered from custom_mappings/vinix_flat_glass.json.
     */
    private static String findVinixGlassInGeyserItems(Object itemsContainer) {
        if (itemsContainer == null) {
            return null;
        }
        Iterable<?> mappingsList;
        if (itemsContainer instanceof Map<?, ?> map) {
            if (map.isEmpty()) return null;
            mappingsList = map.values();
        } else if (itemsContainer instanceof Iterable<?> it) {
            mappingsList = it;
        } else {
            mappingsList = List.of(itemsContainer);
        }

        String[] targetIds = {
                "geyser_custom:vinix_gui_gray_stained_glass_pane",
                "vinix:gui_gray_stained_glass_pane",
                "vinix_gui_gray_stained_glass_pane"
        };

        for (Object mappings : mappingsList) {
            if (mappings == null) {
                continue;
            }
            Class<?> cls = mappings.getClass();

            // Strategy 1: getDefinition(String)
            try {
                var m = cls.getMethod("getDefinition", String.class);
                for (String id : targetIds) {
                    if (m.invoke(mappings, id) != null) {
                        return "getDefinition(" + id + ")";
                    }
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
            }

            // Strategy 2: getItemDefinitions() / getCustomItemDefinitions() / getStoredItems() / getItems()
            for (String methodName : new String[]{"getItemDefinitions", "getCustomItemDefinitions", "getStoredItems", "getItems"}) {
                try {
                    var m = cls.getMethod(methodName);
                    Object res = m.invoke(mappings);
                    if (containsVinixGlassEntry(res)) {
                        return methodName + "()";
                    }
                } catch (NoSuchMethodException ignored) {
                } catch (Throwable ignored) {
                }
            }

            // Strategy 3: inspect declared Map/Collection/array fields on ItemMappings (future-proof)
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    String fn = f.getName().toLowerCase(Locale.ROOT);
                    if (!fn.contains("item") && !fn.contains("def") && !fn.contains("custom")) {
                        continue;
                    }
                    try {
                        f.setAccessible(true);
                        Object val = f.get(mappings);
                        if (containsVinixGlassEntry(val)) {
                            return "field:" + f.getName();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return null;
    }

    private static boolean containsVinixGlassEntry(Object container) {
        if (container == null) {
            return false;
        }
        if (container instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (matchesVinixGlassObject(entry.getKey()) || matchesVinixGlassObject(entry.getValue())) {
                    return true;
                }
            }
        } else if (container instanceof Iterable<?> it) {
            for (Object item : it) {
                if (matchesVinixGlassObject(item)) {
                    return true;
                }
            }
        } else if (container instanceof Object[] arr) {
            for (Object item : arr) {
                if (matchesVinixGlassObject(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesVinixGlassObject(Object obj) {
        if (obj == null) {
            return false;
        }
        if (obj instanceof String s) {
            return s.contains("vinix_gui_gray_stained_glass_pane") || s.contains("vinix:gui_gray_stained_glass_pane");
        }
        // Try standard ItemDefinition.getIdentifier() / getBedrockIdentifier() / getJavaIdentifier()
        for (String getter : new String[]{"getIdentifier", "identifier", "getBedrockIdentifier", "getName"}) {
            try {
                var m = obj.getClass().getMethod(getter);
                Object idObj = m.invoke(obj);
                if (idObj != null) {
                    String idStr = idObj.toString();
                    if (idStr.contains("vinix_gui_gray_stained_glass_pane") || idStr.contains("vinix:gui_gray_stained_glass_pane")) {
                        return true;
                    }
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
            }
        }
        String str = obj.toString();
        return str != null && (str.contains("vinix_gui_gray_stained_glass_pane") || str.contains("vinix:gui_gray_stained_glass_pane"));
    }

    private void checkGeyserCustomContentConfig() {
        try {
            File pluginsDir = getDataFolder().getParentFile();
            if (pluginsDir == null || !pluginsDir.isDirectory()) {
                return;
            }
            File geyserDir = resolveGeyserDataFolder(pluginsDir);
            if (geyserDir == null) {
                getLogger().warning("Geyser folder not found in plugins/ — if Geyser runs on a Proxy, run '/vinixbedrock export' and copy VinixMC.mcpack & vinix_flat_glass.json to your Proxy's Geyser folder.");
                return;
            }
            File geyserConfig = new File(geyserDir, "config.yml");
            if (geyserConfig.isFile()) {
                List<String> lines = Files.readAllLines(geyserConfig.toPath());
                for (String raw : lines) {
                    String trimmed = raw.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                        continue;
                    }
                    int hashIdx = trimmed.indexOf('#');
                    if (hashIdx >= 0) {
                        trimmed = trimmed.substring(0, hashIdx).trim();
                    }
                    if (trimmed.startsWith("enable-custom-content:")) {
                        String val = trimmed.substring("enable-custom-content:".length()).trim();
                        if (val.equalsIgnoreCase("false")) {
                            this.geyserCustomContentEnabled = Boolean.FALSE;
                            getLogger().warning("Geyser config has 'enable-custom-content: false'! Set it to 'true' and restart so flat 2D glass panes appear on Bedrock.");
                        } else if (val.equalsIgnoreCase("true")) {
                            this.geyserCustomContentEnabled = Boolean.TRUE;
                        }
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncEmbeddedGeyserFile(String resourcePath, String fileName, String geyserSubDir, String geyserLabel) {
        byte[] fileBytes = readEmbeddedResource(resourcePath, fileName);
        if (fileBytes == null) {
            return;
        }
        byte[] fileHash = sha256(fileBytes);

        // 1. Clean up any legacy root copies inside plugins/VinixBedrock/ (exports live in plugins/VinixBedrock/export/)
        try {
            Files.deleteIfExists(new File(getDataFolder(), fileName).toPath());
        } catch (IOException ignored) {
        }

        // 2. Auto-install/update directly into plugins/Geyser-Spigot/<geyserSubDir>/<fileName> (or any Geyser-* folder)
        File pluginsDir = getDataFolder().getParentFile();
        if (pluginsDir != null && pluginsDir.isDirectory()) {
            File geyserDir = resolveGeyserDataFolder(pluginsDir);
            if (geyserDir != null) {
                File targetDir = new File(geyserDir, geyserSubDir);
                File targetFile = new File(targetDir, fileName);
                writeIfChanged(targetFile, fileBytes, fileHash, fileName, geyserLabel);
            }
        }
    }

    private boolean exportEmbeddedFiles(File exportDir) {
        byte[] packBytes = null;
        if (autoBakeServerPack) {
            File optimized = new File(getGeneratedDataDir(), "VinixMC-optimized.mcpack");
            if (optimized.isFile() && optimized.length() > 1024) {
                try {
                    packBytes = Files.readAllBytes(optimized.toPath());
                } catch (IOException ignored) {
                }
            }
        }
        if (packBytes == null) {
            packBytes = readEmbeddedResource(PACK_RESOURCE, PACK_FILENAME);
        }
        byte[] glassBytes = readEmbeddedResource(GLASS_MAPPING_RESOURCE, GLASS_MAPPING_FILENAME);
        if (packBytes == null || glassBytes == null) {
            return false;
        }
        File packsDir = new File(exportDir, "packs");
        File mappingsDir = new File(exportDir, "custom_mappings");
        boolean ok1 = writeAlways(new File(packsDir, PACK_FILENAME), packBytes);
        boolean ok2 = writeAlways(new File(mappingsDir, GLASS_MAPPING_FILENAME), glassBytes);
        return ok1 && ok2;
    }

    private byte[] readEmbeddedResource(String resourcePath, String fileName) {
        try (InputStream in = getClass().getResourceAsStream(resourcePath)) {
            if (in == null) {
                getLogger().warning("Embedded " + fileName + " not found inside JAR.");
                return null;
            }
            return in.readAllBytes();
        } catch (IOException e) {
            getLogger().warning("Failed to read embedded " + fileName + ": " + e.getMessage());
            return null;
        }
    }

    private File resolveGeyserDataFolder(File pluginsDir) {
        File standard = new File(pluginsDir, "Geyser-Spigot");
        if (standard.isDirectory()) {
            return standard;
        }
        File[] children = pluginsDir.listFiles(File::isDirectory);
        if (children != null) {
            for (File dir : children) {
                String name = dir.getName();
                if (name.startsWith("Geyser-") && (new File(dir, "packs").isDirectory() || new File(dir, "config.yml").isFile())) {
                    return dir;
                }
            }
        }
        return null;
    }

    private void writeIfChanged(File destination, byte[] data, byte[] expectedHash, String fileName, String label) {
        writeIfChangedBool(destination, data, expectedHash, fileName, label);
    }

    private boolean writeIfChangedBool(File destination, byte[] data, byte[] expectedHash, String fileName, String label) {
        try {
            File parent = destination.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            if (destination.isFile() && destination.length() == data.length && expectedHash != null) {
                byte[] existingHash = sha256(Files.readAllBytes(destination.toPath()));
                if (Arrays.equals(existingHash, expectedHash)) {
                    return false; // Already identical
                }
            }
            Files.write(destination.toPath(), data);
            getLogger().info("Synced " + fileName + " (" + label + ") -> " + destination.getPath());
            return true;
        } catch (IOException e) {
            getLogger().warning("Failed to write " + destination.getPath() + ": " + e.getMessage());
            return false;
        }
    }

    private boolean writeAlways(File destination, byte[] data) {
        try {
            File parent = destination.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Files.write(destination.toPath(), data);
            return true;
        } catch (IOException e) {
            getLogger().warning("Failed to write " + destination.getPath() + ": " + e.getMessage());
            return false;
        }
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            boolean wasBridgeNeeded = isGeyserDebugBridgeNeeded();
            reloadSettings();
            boolean isBridgeNeeded = isGeyserDebugBridgeNeeded();
            if (packetListener != null) {
                packetListener.clearSessionCache();
                packetListener.getTabListManager().onConfigReload();
                if (wasBridgeNeeded && !isBridgeNeeded) {
                    packetListener.clearGeyserDebugBridge();
                } else if (isBridgeNeeded) {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        packetListener.updatePlayerCamera(p);
                    }
                    packetListener.refreshAllHologramBackgrounds(false);
                }
            }
            if (stripCommandDescriptions) {
                stripCommandDescriptions(true);
            } else {
                applyGeyserCommandDescriptionHook(false);
                restoreBukkitCommandDescriptions();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.updateCommands();
                }
            }
            if (flatGlassPanes) {
                refreshGeyserFlatGlassStatus(true);
            } else {
                this.guiGlassSwapReady = false;
            }
            if (rgbGradients && rgbOptimizer != null && (autoScanServerColors || autoScanPluginJars)) {
                rgbOptimizer.triggerAsyncOptimization(false, null);
            }
            sender.sendMessage(Component.text(
                    "[VinixBedrock] Reloaded (rgb=" + rgbGradients
                            + ", auto-rgb=" + autoScanServerColors
                            + ", tooltips=" + itemTooltips
                            + ", arabic=" + arabicShapingMode.name().toLowerCase(Locale.ROOT)
                            + ", strip-sprites=" + stripSprites
                            + ", strip-cmds=" + stripCommandDescriptions
                            + ", flat-glass=" + flatGlassPanes
                            + ", tab-list=" + bedrockTabList
                            + ", geyser-glass-ready=" + guiGlassSwapReady + ").",
                    NamedTextColor.GREEN
            ));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
            long hits = RgbGlyphMapper.getCacheHits();
            long misses = RgbGlyphMapper.getCacheMisses();
            long total = hits + misses;
            String hitRate = total > 0 ? String.format(Locale.ROOT, "%.1f%%", (hits * 100.0) / total) : "N/A";
            int bedrockCount = packetListener != null ? packetListener.getActiveBedrockSessionCount() : 0;

            sender.sendMessage(Component.text("=== VinixBedrock v" + getPluginMeta().getVersion() + " Status ===", NamedTextColor.AQUA));
            sender.sendMessage(Component.text(
                    "Bedrock Sessions: " + bedrockCount
                            + " | Geyser Cmd Hook: " + (geyserCommandHookActive ? "ON" : "OFF/Proxy")
                            + " | Flat Glass Ready: " + (guiGlassSwapReady ? "YES" : "NO"),
                    NamedTextColor.WHITE
            ));
            sender.sendMessage(Component.text(
                    "Flat Glass Detail: " + flatGlassStatusDetail,
                    guiGlassSwapReady ? NamedTextColor.GREEN : NamedTextColor.RED
            ));
            sender.sendMessage(Component.text(
                    "Assets: " + EmojiPuaMapper.getLoadedCount() + " emojis, "
                            + SpriteMapper.getLoadedCount() + " item sprites, "
                            + RgbGlyphMapper.getPaletteCount() + " RGB palettes, "
                            + FlatGlassPaneMapper.getMappedCount() + " flat panes",
                    NamedTextColor.GRAY
            ));
            sender.sendMessage(Component.text(
                    "RGB Cache (OKLab, " + RgbGlyphMapper.getActiveMultiplierCount() + " mults, "
                            + RgbGlyphMapper.getDistinct2dUiShadeCount() + " 2D-UI / "
                            + RgbGlyphMapper.getDistinct3dWorldShadeCount() + " 3D shades): "
                            + RgbGlyphMapper.getCacheSize() + " entries | Hits: " + hits
                            + " / " + total + " (" + hitRate + ")",
                    NamedTextColor.GRAY
            ));
            if (rgbOptimizer != null) {
                sender.sendMessage(Component.text(
                        String.format(Locale.ROOT,
                                "Server Auto-RGB: %d colors (%d configs, %d JARs, %d live) | %d dynPalettes, %d/%d dynChest24 | Avg dE=%.4f%s",
                                rgbOptimizer.getDiscoveredColorCount(),
                                rgbOptimizer.getLastScannedFiles(),
                                rgbOptimizer.getLastScannedJars(),
                                rgbOptimizer.getRuntimeLearnedCount(),
                                rgbOptimizer.getActiveDynamicPaletteCount(),
                                rgbOptimizer.getActiveDynamicChest24Count(),
                                rgbOptimizer.getStagedDynamicChest24Count(),
                                rgbOptimizer.getMeanUiDeltaOklab(),
                                rgbOptimizer.isPackRestartRecommended() ? " (restart once to activate staged pack)" : ""
                        ),
                        NamedTextColor.AQUA
                ));
            }
            sender.sendMessage(Component.text(
                    "Features: rgb=" + rgbGradients
                            + ", holoShadow=" + hologramShadows
                            + " (" + hologramShadowMode.name().toLowerCase(Locale.ROOT) + ")"
                            + ", vBillboard=" + verticalBillboard
                            + ", sbShadow=" + scoreboardShadows
                            + ", sbDollar=" + scoreboardDollarAlign
                            + ", boldFix=" + boldUnicodeFix
                            + ", default8=" + default8Symbols
                            + ", emojis=" + mojangEmojis
                            + ", tooltips=" + itemTooltips
                            + ", books=" + writtenBooks
                            + ", signs=" + signs
                            + ", kick=" + disconnectMessages
                            + ", arabic=" + arabicShapingMode.name().toLowerCase(Locale.ROOT)
                            + ", mapSprites=" + mapSprites
                            + ", stripSprites=" + stripSprites
                            + ", tabList=" + bedrockTabList + " (java-80, ping=" + tabListShowPing
                            + ", tracked=" + (packetListener != null ? packetListener.getTabListManager().getTrackedPlayerCount() : 0) + ")",
                    NamedTextColor.YELLOW
            ));
            if (packetListener != null && bedrockTabList) {
                sender.sendMessage(Component.text(
                        "TabSort: " + packetListener.getTabListManager().getTabSortDebugSummary(),
                        NamedTextColor.GRAY
                ));
            }
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("debug")) {
            double scanRadius = 200.0;
            if (args.length >= 2) {
                try {
                    double r = Double.parseDouble(args[1]);
                    if (r >= 1.0 && r <= 2000.0) scanRadius = r;
                } catch (NumberFormatException ignored) {
                }
            }
            boolean enable = args.length >= 2 || !(debugRgb || debugHologramBg || debugGradients);
            debugRgb = enable;
            debugHologramBg = enable;
            debugGradients = enable;
            debugHolograms = false;
            RgbGlyphMapper.setDebugLogger(enable ? getLogger() : null);
            if (!enable) {
                stopLiveDebugLogMirror();
                sender.sendMessage(Component.text("[VinixBedrock] Unified Debug: OFF (live console log saved to plugins/VinixBedrock/debug/latest.txt)", NamedTextColor.AQUA));
                return true;
            }
            stopLiveDebugLogMirror();
            java.util.List<String> reportLines = new java.util.ArrayList<>();
            java.util.function.Consumer<String> logLine = line -> {
                reportLines.add(line);
                getLogger().info("[Diag] " + line);
            };
            String stamp = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT));
            reportLines.add("===== VINIXBEDROCK UNIFIED DEBUG REPORT (" + stamp + ", radius=" + (int) scanRadius + ") =====");
            activeDebugCapture = reportLines;
            try {
                runFullDiagnostics(sender);
            } finally {
                activeDebugCapture = null;
            }
            int bgRefreshed = 0;
            int gradAudited = 0;
            int shadowAudited = 0;
            int clientAudited = 0;
            int uiColorAudited = 0;
            if (packetListener != null) {
                reportLines.add("--- [0] MOBILE & CLIENT TELEMETRY AUDIT ---");
                clientAudited = packetListener.dumpMobileClientAudit(logLine);
                bgRefreshed = packetListener.refreshAllHologramBackgrounds(true);
                reportLines.add("--- [1] JAVA 1:1 SHADOW, PROJECTION & GLYPH ALIGNMENT AUDIT ---");
                shadowAudited = packetListener.dumpTrackedShadows(logLine);
                reportLines.add("--- [2] 24-BIT COLORS & GRADIENTS AUDIT ---");
                gradAudited = packetListener.dumpTrackedGradients(logLine);
            }
            reportLines.add("--- [3] WORLD & FANCYHOLOGRAMS SCAN (" + (int) scanRadius + "b) ---");
            int worldExtra = appendWorldHologramScan(sender, scanRadius, logLine);
            reportLines.add("--- [4] MOBILE, LORE & 2D-UI COLOR ACCURACY AUDIT ---");
            uiColorAudited = RgbGlyphMapper.dumpLiveUiColorAudit(logLine);
            java.util.LinkedHashSet<Integer> driftingUiColors = new java.util.LinkedHashSet<>(
                    RgbGlyphMapper.collectDriftingLiveUiColors(0.045f));
            reportLines.add("--- [4B] GUI TITLE & ITEM LORE COLOR AUDIT ---");
            int guiLoreColors = 0;
            java.util.LinkedHashSet<Integer> uncoveredChestTitles = new java.util.LinkedHashSet<>();
            if (packetListener != null) {
                guiLoreColors += packetListener.dumpGuiAndLoreAudit(logLine, driftingUiColors);
                packetListener.collectUncoveredChestTitleColors(uncoveredChestTitles);
            }
            guiLoreColors += scanOnlineInventoriesForLoreAudit(logLine, driftingUiColors);
            boolean autoFixTriggered = false;
            if (rgbOptimizer != null) {
                for (int rgb : uncoveredChestTitles) {
                    rgbOptimizer.recordPriorityChestTitleColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
                }
                if (rgbOptimizer.needsRebakeForDebug(driftingUiColors, uncoveredChestTitles)) {
                    for (int rgb : driftingUiColors) {
                        rgbOptimizer.recordPriorityLiveColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
                    }
                    RgbGlyphMapper.clearCache();
                    autoFixTriggered = true;
                    logLine.accept(String.format(Locale.ROOT,
                            "[UiColorAudit-AutoFix] Queued pack re-bake (uncoveredChest24=%d, driftingUi=%d, audited=%d).",
                            uncoveredChestTitles.size(), driftingUiColors.size(), guiLoreColors));
                    final int targetCount = uncoveredChestTitles.size() + driftingUiColors.size();
                    rgbOptimizer.triggerAsyncOptimization(true, () -> {
                        String extra = rgbOptimizer.isPackRestartRecommended()
                                ? " Restart once to activate the newly baked pack on Bedrock."
                                : " Pack already synced & cache refreshed.";
                        sender.sendMessage(Component.text(
                                "[VinixBedrock] Auto-RGB optimized " + targetCount + " GUI/UI color(s) ("
                                        + rgbOptimizer.getStagedDynamicChest24Count() + " dynamic Chest24, "
                                        + rgbOptimizer.getActiveDynamicPaletteCount() + " dynamic palettes)." + extra,
                                NamedTextColor.AQUA
                        ));
                    });
                } else {
                    String statusNote = rgbOptimizer.isPackRestartRecommended()
                            ? "staged pack ready -> restart once to activate"
                            : "no re-bake needed";
                    logLine.accept(String.format(Locale.ROOT,
                            "[UiColorAudit-AutoFix] Audited %d GUI/Lore color(s) (chest24Dyn=%d/%d, nonExactLore=%d within Bedrock bitmap limits; %s).",
                            guiLoreColors, rgbOptimizer.getActiveDynamicChest24Count(),
                            rgbOptimizer.getStagedDynamicChest24Count(), driftingUiColors.size(), statusNote));
                }
            }
            if (packetListener != null) {
                reportLines.add("--- [5] CLIENT LAG, FPS DROP & RENDERDRAGON LOAD AUDIT ---");
                packetListener.dumpClientLagAudit(logLine);
            }
            reportLines.add(String.format(Locale.ROOT,
                    "===== END UNIFIED DEBUG (clients=%d, shadows=%d, grads=%d, uiColors=%d, guiLoreColors=%d, drifting=%d, autoFix=%s, bgRefreshed=%d, worldExtra=%d) =====",
                    clientAudited, shadowAudited, gradAudited, uiColorAudited, guiLoreColors, driftingUiColors.size(), autoFixTriggered, bgRefreshed, worldExtra));
            File debugDir = new File(getDataFolder(), "debug");
            File reportFile = new File(debugDir, "debug-" + stamp + ".txt");
            File latestFile = new File(debugDir, "latest.txt");
            boolean saved = false;
            try {
                if (!debugDir.exists()) debugDir.mkdirs();
                reportLines.add("--- [6] LIVE CONSOLE DEBUG STREAM (recording all plugin console logs until /vinixbedrock debug OFF) ---");
                java.nio.file.Files.write(reportFile.toPath(), reportLines, java.nio.charset.StandardCharsets.UTF_8);
                java.nio.file.Files.write(latestFile.toPath(), reportLines, java.nio.charset.StandardCharsets.UTF_8);
                startLiveDebugLogMirror(reportFile, latestFile);
                saved = true;
            } catch (Exception ex) {
                getLogger().warning("Failed to write debug report: " + ex.getMessage());
            }
            sender.sendMessage(Component.text(
                    String.format(Locale.ROOT,
                            "[VinixBedrock] Unified Debug ON | audited %d hologram(s) + %d gradient(s) + %d world scan (%db)%s",
                            shadowAudited, gradAudited, worldExtra, (int) scanRadius,
                            saved ? (" -> live mirror active in plugins/VinixBedrock/debug/" + reportFile.getName() + " & latest.txt") : " (check console)"),
                    NamedTextColor.GREEN
            ));
            return true;
        }
        sender.sendMessage(Component.text("Usage: /" + label + " <reload|status|debug>", NamedTextColor.YELLOW));
        return true;
    }

    private synchronized void startLiveDebugLogMirror(File reportFile, File latestFile) {
        stopLiveDebugLogMirror();
        try {
            final java.io.BufferedWriter wReport = java.nio.file.Files.newBufferedWriter(
                    reportFile.toPath(), java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            final java.io.BufferedWriter wLatest = java.nio.file.Files.newBufferedWriter(
                    latestFile.toPath(), java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            final java.time.format.DateTimeFormatter timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
            final long maxBytes = 5L * 1024L * 1024L;

            java.util.logging.Handler handler = new java.util.logging.Handler() {
                private final Object ioLock = new Object();
                private long bytesWritten = 0L;
                private boolean closed = false;
                private boolean cappedNotified = false;

                @Override
                public void publish(java.util.logging.LogRecord record) {
                    if (record == null || closed) return;
                    String msg = record.getMessage();
                    if (msg == null) msg = "";
                    Object[] params = record.getParameters();
                    if (params != null && params.length > 0) {
                        try {
                            msg = java.text.MessageFormat.format(msg, params);
                        } catch (Throwable ignored) {
                        }
                    }
                    String ts = java.time.LocalTime.now().format(timeFmt);
                    String lvl = record.getLevel() != null ? record.getLevel().getName() : "INFO";
                    StringBuilder sb = new StringBuilder(msg.length() + 32);
                    sb.append('[').append(ts).append(' ').append(lvl).append("] ").append(msg).append('\n');
                    Throwable thrown = record.getThrown();
                    if (thrown != null) {
                        java.io.StringWriter sw = new java.io.StringWriter();
                        thrown.printStackTrace(new java.io.PrintWriter(sw));
                        sb.append(sw);
                    }
                    String line = sb.toString();
                    synchronized (ioLock) {
                        if (closed) return;
                        if (bytesWritten >= maxBytes) {
                            if (!cappedNotified) {
                                cappedNotified = true;
                                try {
                                    String capMsg = "[LiveDebugMirror] Reached 5MB cap; run /vinixbedrock debug again for a fresh file.\n";
                                    wReport.write(capMsg);
                                    wLatest.write(capMsg);
                                    wReport.flush();
                                    wLatest.flush();
                                } catch (IOException ignored) {
                                }
                            }
                            return;
                        }
                        try {
                            wReport.write(line);
                            wLatest.write(line);
                            wReport.flush();
                            wLatest.flush();
                            bytesWritten += line.length();
                        } catch (IOException ignored) {
                        }
                    }
                }

                @Override
                public void flush() {
                    synchronized (ioLock) {
                        if (closed) return;
                        try { wReport.flush(); } catch (IOException ignored) {}
                        try { wLatest.flush(); } catch (IOException ignored) {}
                    }
                }

                @Override
                public void close() {
                    synchronized (ioLock) {
                        if (closed) return;
                        closed = true;
                        try {
                            String end = "===== LIVE CONSOLE DEBUG STREAM CLOSED (" + java.time.LocalTime.now().format(timeFmt) + ") =====\n";
                            wReport.write(end);
                            wLatest.write(end);
                            wReport.flush();
                            wLatest.flush();
                        } catch (IOException ignored) {
                        }
                        try { wReport.close(); } catch (IOException ignored) {}
                        try { wLatest.close(); } catch (IOException ignored) {}
                    }
                }
            };
            handler.setLevel(java.util.logging.Level.ALL);
            getLogger().addHandler(handler);
            this.liveDebugLogHandler = handler;
        } catch (IOException ex) {
            getLogger().warning("Failed to attach live debug log mirror: " + ex.getMessage());
        }
    }

    private synchronized void stopLiveDebugLogMirror() {
        java.util.logging.Handler h = this.liveDebugLogHandler;
        this.liveDebugLogHandler = null;
        if (h != null) {
            try {
                getLogger().removeHandler(h);
            } catch (Throwable ignored) {
            }
            try {
                h.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Scans all online players' open top GUI inventories and personal inventories for custom 24-bit RGB
     * item names &amp; lore lines so {@code /vinixbedrock debug} captures and audits Lore colors immediately
     * even when invoked from console or a Java admin account.
     */
    private int scanOnlineInventoriesForLoreAudit(
            java.util.function.Consumer<String> sink, java.util.Set<Integer> outDriftingRgb
    ) {
        java.util.LinkedHashSet<Integer> foundColors = new java.util.LinkedHashSet<>();
        int scannedItems = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                org.bukkit.inventory.InventoryView view = p.getOpenInventory();
                if (view != null) {
                    Component title = view.title();
                    if (title != null) {
                        RgbGlyphMapper.extractCustomRgbColors(title, foundColors);
                    }
                    org.bukkit.inventory.Inventory top = view.getTopInventory();
                    if (top != null) {
                        for (org.bukkit.inventory.ItemStack item : top.getContents()) {
                            scannedItems += collectPaperItemLoreColors(item, foundColors);
                        }
                    }
                }
                for (org.bukkit.inventory.ItemStack item : p.getInventory().getContents()) {
                    scannedItems += collectPaperItemLoreColors(item, foundColors);
                }
            } catch (Throwable ignored) {
            }
        }
        if (foundColors.isEmpty()) {
            return 0;
        }
        int drift = 0;
        for (int rgb : foundColors) {
            RgbGlyphMapper.UiColorComparison cmp = RgbGlyphMapper.inspectUiOrLoreColor(rgb, false, false, true);
            boolean isDrift = cmp.smoothDe() >= 0.045f || cmp.linGrayCollapse();
            if (isDrift) {
                drift++;
                outDriftingRgb.add(rgb);
            }
            sink.accept(String.format(Locale.ROOT,
                    "  [INV-SCAN-LORE] Java=#%06X -> [%s] big(ss)=#%06X(dE=%.4f) small(lin)=#%06X(dE=%.4f) %s",
                    rgb, cmp.formula(), cmp.smoothRgb(), cmp.smoothDe(), cmp.linearRgb(), cmp.linearDe(),
                    isDrift ? "[DRIFT->AUTOFIX]" : "[OK]"));
        }
        sink.accept(String.format(Locale.ROOT,
                "[InvLoreScan-Summary] itemsWithMeta=%d uniqueLoreColors=%d drifting=%d",
                scannedItems, foundColors.size(), drift));
        return foundColors.size();
    }

    private static int collectPaperItemLoreColors(org.bukkit.inventory.ItemStack item, java.util.Set<Integer> out) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return 0;
        }
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return 0;
        }
        Component name = meta.displayName();
        if (name != null) {
            RgbGlyphMapper.extractCustomRgbColors(name, out);
        }
        java.util.List<Component> lore = meta.lore();
        if (lore != null) {
            for (Component line : lore) {
                RgbGlyphMapper.extractCustomRgbColors(line, out);
            }
        }
        return 1;
    }

    private void runFullDiagnostics(CommandSender sender) {
        sendDiag(sender, "=== VinixBedrock Full Diagnostics v" + getPluginMeta().getVersion() + " ===");
        sendDiag(sender, "1. Features: rgb=" + rgbGradients + " tabList=" + bedrockTabList
                + " holoShadow=" + hologramShadows + "(" + hologramShadowMode.name().toLowerCase(Locale.ROOT) + ")"
                + " flatGlassReady=" + guiGlassSwapReady + " (" + flatGlassStatusDetail + ")");
        sendDiag(sender, "2. CommandHook=" + geyserCommandHookActive
                + " | GeyserCustomContent=" + geyserCustomContentEnabled
                + " | BedrockSessions=" + (packetListener != null ? packetListener.getActiveBedrockSessionCount() : 0));

        // 3. Check embedded vs Geyser-synced VinixMC.mcpack & list competing packs
        try {
            byte[] embBytes;
            try (InputStream in = VinixBedrockPlugin.class.getResourceAsStream(PACK_RESOURCE)) {
                embBytes = in != null ? in.readAllBytes() : new byte[0];
            }
            String embHash = embBytes.length > 0 ? bytesToHexShort(sha256(embBytes)) : "MISSING";
            String embVer = readManifestVersionFromBytes(embBytes);
            sendDiag(sender, "3. Embedded Pack: ver=" + embVer + " size=" + embBytes.length + " sha256=" + embHash);

            File pluginsDir = getDataFolder().getParentFile();
            File geyserDir = pluginsDir != null ? resolveGeyserDataFolder(pluginsDir) : null;
            if (geyserDir == null) {
                sendDiag(sender, "4. Geyser Folder: NOT FOUND (Proxy mode?)");
            } else {
                File packsDir = new File(geyserDir, "packs");
                File synced = new File(packsDir, PACK_FILENAME);
                if (synced.isFile()) {
                    byte[] syncBytes = Files.readAllBytes(synced.toPath());
                    String syncHash = bytesToHexShort(sha256(syncBytes));
                    String syncVer = readManifestVersionFromBytes(syncBytes);
                    boolean matchEmb = syncHash.equals(embHash);
                    boolean matchOpt = false;
                    if (!matchEmb) {
                        File optPack = new File(getGeneratedDataDir(), "VinixMC-optimized.mcpack");
                        if (optPack.isFile()) {
                            String optHash = bytesToHexShort(sha256(Files.readAllBytes(optPack.toPath())));
                            matchOpt = syncHash.equals(optHash);
                        }
                    }
                    String matchTag = matchEmb ? "matchEmbedded=true"
                            : (matchOpt ? "matchOptimized=true" : "matchEmbedded=false");
                    String liveCheck = auditGeyserLivePackHash(syncHash);
                    sendDiag(sender, "4. Geyser Synced Pack: ver=" + syncVer + " size=" + syncBytes.length
                            + " sha256=" + syncHash + " " + matchTag + liveCheck);
                } else {
                    sendDiag(sender, "4. Geyser Synced Pack: MISSING at " + synced.getPath());
                }
                File[] allPacks = packsDir.listFiles();
                if (allPacks != null) {
                    List<String> names = new ArrayList<>();
                    for (File f : allPacks) {
                        names.add(f.getName() + "(" + f.length() + "b)");
                    }
                    sendDiag(sender, "5. All Geyser packs (" + names.size() + "): " + String.join(", ", names));
                }
            }
        } catch (Throwable t) {
            sendDiag(sender, "3-5. Pack check ERROR: " + t.getMessage());
        }

        // 6. RGB & Optimizer stats
        long hits = RgbGlyphMapper.getCacheHits(), misses = RgbGlyphMapper.getCacheMisses();
        sendDiag(sender, "6. RGB: palettes=" + RgbGlyphMapper.getPaletteCount()
                + " rgbUiMode=" + (RgbGlyphMapper.getPcUiMode() == RgbGlyphMapper.PcUiMode.SMOOTHSTEP
                        ? "exact" : RgbGlyphMapper.getPcUiMode().name().toLowerCase(Locale.ROOT))
                + " cache=" + RgbGlyphMapper.getCacheSize() + " hits=" + hits + " misses=" + misses
                + " debugRgb=" + debugRgb + " debugHolo=" + debugHolograms);
        if (rgbOptimizer != null) {
            sendDiag(sender, "7. Auto-RGB: colors=" + rgbOptimizer.getDiscoveredColorCount()
                    + " dynPalettes=" + rgbOptimizer.getActiveDynamicPaletteCount()
                    + " dynChest24=" + rgbOptimizer.getActiveDynamicChest24Count() + "/" + rgbOptimizer.getStagedDynamicChest24Count()
                    + " avgDE=" + String.format(Locale.ROOT, "%.4f", rgbOptimizer.getMeanUiDeltaOklab())
                    + (rgbOptimizer.isPackRestartRecommended() ? " restartToSync=true" : ""));
        }

        // 8. Tab List BossBar diagnostics
        if (packetListener != null && bedrockTabList) {
            sendDiag(sender, "8. TabList: " + packetListener.getTabListManager().getTabSortDebugSummary());
            sendDiag(sender, "9. TabAudit: " + packetListener.getTabListManager().getTabRowColorAndShadowAudit());
        }

        // 10. Embedded Pack UI & 24-bit Color Self-Audit + 11. Client/Server Performance Audit
        String[] auditLines = auditEmbeddedPackUiAndPerf();
        sendDiag(sender, "10. PackAudit: " + auditLines[0]);
        sendDiag(sender, "11. PerfAudit: " + auditLines[1]);
        sendDiag(sender, "=== End Diagnostics ===");
    }

    private String[] auditEmbeddedPackUiAndPerf() {
        try (InputStream in = getResource(PACK_FILENAME)) {
            if (in == null) {
                return new String[]{"[FAIL] embedded pack missing", "[FAIL] embedded pack missing"};
            }
            boolean bossHide = false, tabOrder = false, tabShadowNoBold = false, tabShadowTint24 = false;
            boolean hudItalicSync = false, chatItalicSync = false, sbItalicSync = false;
            boolean tab24 = false, chatHud24 = false, abClean = false, titleClean = false, chatScr24 = false, sb24 = false, chest24 = false, pocketChest24 = false;
            int hudBytes = 0, rowSlots = 0, hdrFtrSlots = 0, emojiShadowSheets = 0;
            int uiBleedChecked = 0, uiBleedOk = 0;
            try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in, java.nio.charset.StandardCharsets.UTF_8)) {
                java.util.zip.ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    String name = ze.getName();
                    if ("ui/hud_screen.json".equals(name)) {
                        byte[] bytes = zis.readAllBytes();
                        hudBytes = bytes.length;
                        String s = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
                        bossHide = s.contains("\"boss_content\"");
                        tabOrder = s.contains("r0_0@hud.vinix_tab_player_row");
                        tabShadowNoBold = s.contains("- '\\u00a7v' - '\\u00a7l' - '\\u00a7L'")
                                || s.contains("- '\\u00a7r' - '\\u00a7l' - '\\u00a7L'");
                        hudItalicSync = !s.contains("- '\\u00a7o'") && !s.contains("- '\\u00a7O'");
                        tabShadowTint24 = s.contains("\"tab_sh_tint_7\"");
                        tab24 = s.contains("\"tab_rgb_7\"");
                        chatHud24 = s.contains("\"chat_rgb_13@hud.chat_label\"");
                        abClean = s.contains("\"text\": \"$actionbar_text\"") && !s.contains("\"ab_rgb_0\"")
                                && s.contains("\"actionbar_shadow_base\"")
                                && s.contains("\"actionbar_shadow_tint\"");
                        titleClean = s.contains("\"title_frame\"") && s.contains("\"subtitle_frame\"")
                                && s.contains("\"#hud_title_text_string\"")
                                && s.contains("\"subtitle_shadow_base\"")
                                && s.contains("\"subtitle_shadow_tint\"");
                        int idx = 0;
                        while ((idx = s.indexOf("@hud.vinix_tab_player_row", idx)) >= 0) {
                            rowSlots++;
                            idx += 25;
                        }
                        idx = 0;
                        while ((idx = s.indexOf("@hud.vinix_tab_text_section", idx)) >= 0) {
                            hdrFtrSlots++;
                            idx += 27;
                        }
                    } else if ("ui/chat_screen.json".equals(name)) {
                        String s = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        chatScr24 = s.contains("\"chat_scr_rgb_13\"");
                        chatItalicSync = !s.contains("- '\\u00a7o'") && !s.contains("- '\\u00a7O'");
                    } else if ("ui/scoreboards.json".equals(name)) {
                        String s = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        sb24 = s.contains("\"sb_rgb_13\"");
                        sbItalicSync = !s.contains("- '\\u00a7o'") && !s.contains("- '\\u00a7O'");
                    } else if ("ui/chest_screen.json".equals(name)) {
                        String s = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        chest24 = s.contains("\"chest_rgb_16\"");
                    } else if ("ui/pocket_containers.json".equals(name)) {
                        String s = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        pocketChest24 = s.contains("\"pocket_rgb_16\"");
                    } else if (name.startsWith("font/glyph_6") && name.endsWith(".png") && name.length() == 17) {
                        char hex = Character.toUpperCase(name.charAt(12));
                        if ((hex >= '0' && hex <= '9') || hex == 'A') {
                            emojiShadowSheets++;
                        }
                    } else if ("font/glyph_17.png".equals(name) || "font/glyph_18.png".equals(name) || "font/glyph_19.png".equals(name)) {
                        uiBleedChecked++;
                        java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(zis.readAllBytes()));
                        if (img != null) {
                            int nonBlackA0 = 0;
                            int w = img.getWidth(), h = img.getHeight();
                            for (int y = 0; y < h && nonBlackA0 < 64; y += 4) {
                                for (int x = 0; x < w && nonBlackA0 < 64; x += 4) {
                                    int argb = img.getRGB(x, y);
                                    if (((argb >>> 24) & 0xFF) == 0 && (argb & 0xFFFFFF) != 0) {
                                        nonBlackA0++;
                                    }
                                }
                            }
                            if (nonBlackA0 >= 64) {
                                uiBleedOk++;
                            }
                        }
                    }
                }
            }
            boolean emojiSh25 = (emojiShadowSheets == 11);
            boolean alphaBleed = (uiBleedChecked == 3 && uiBleedOk == 3);
            int cjkUiEntries = RgbGlyphMapper.countCjkUiPaletteEntries();
            boolean uiNoCjk = (cjkUiEntries == 0);
            boolean shadowItalicSync = hudItalicSync && chatItalicSync && sbItalicSync;
            boolean allOk = bossHide && tabOrder && tabShadowNoBold && shadowItalicSync && tabShadowTint24
                    && tab24 && chatHud24 && chatScr24 && abClean && titleClean && sb24 && chest24 && pocketChest24 && emojiSh25
                    && alphaBleed && uiNoCjk;
            String packLine = (allOk ? "[ALL PASS] " : "[CHECK FAILED] ")
                    + "bossHide=" + bossHide + " tabOrder=" + tabOrder
                    + " tabShadow(noBold=" + tabShadowNoBold + ",italicSync=" + shadowItalicSync + ",tint24=" + tabShadowTint24 + ")"
                    + " hud(ab=" + abClean + ",title=" + titleClean + ")"
                    + " 24bit(sb=" + sb24 + ",tab=" + tab24 + ",chat=" + (chatHud24 && chatScr24) + ",chest=" + (chest24 && pocketChest24) + ")"
                    + " emojiSh25=" + emojiSh25
                    + " gui(alphaBleed=" + alphaBleed + ",uiNoCjk=" + uiNoCjk + (cjkUiEntries > 0 ? "[" + cjkUiEntries + "CJK!]" : "") + ")";
            int hudKb = hudBytes / 1024;
            boolean perfOk = hudKb <= 140 && rowSlots <= 160;
            long usedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L);
            String perfLine = (perfOk ? "[FAST/OK] " : "[HEAVY!] ")
                    + "hudJson=" + hudKb + "KB rowSlots=" + rowSlots + " hdrFtrSlots=" + hdrFtrSlots
                    + " vBillboard=" + verticalBillboard + " jvmUsed=" + usedMb + "MB";
            return new String[]{packLine, perfLine};
        } catch (Throwable t) {
            String err = "[FAIL] " + t.getMessage();
            return new String[]{err, err};
        }
    }

    private volatile java.util.List<String> activeDebugCapture = null;

    private void sendDiag(CommandSender sender, String msg) {
        java.util.List<String> cap = activeDebugCapture;
        if (cap != null) {
            cap.add(msg);
        }
        getLogger().info("[Diag] " + msg);
        if (!(sender instanceof org.bukkit.command.ConsoleCommandSender)) {
            sender.sendMessage(Component.text("[VinixDiag] " + msg, NamedTextColor.GRAY));
        }
    }

    private int appendWorldHologramScan(CommandSender sender, double scanRadius, java.util.function.Consumer<String> logLine) {
        org.bukkit.Location center = null;
        if (packetListener != null) {
            for (UUID uid : packetListener.getActiveShadowSessionUuids()) {
                Player bp = Bukkit.getPlayer(uid);
                if (bp != null && bp.isOnline()) {
                    center = bp.getLocation();
                    break;
                }
            }
        }
        if (center == null && sender instanceof Player sp) {
            center = sp.getLocation();
        }
        java.util.Set<Integer> trackedJavaIds = packetListener != null
                ? packetListener.getTrackedShadowJavaEntityIds()
                : java.util.Set.of();
        double radiusSq = scanRadius * scanRadius;
        int bukkitTotal = 0;
        int bukkitTracked = 0;
        int bukkitUntracked = 0;
        int namedArmorStands = 0;
        java.util.List<org.bukkit.World> worlds = center != null && center.getWorld() != null
                ? java.util.List.of(center.getWorld())
                : Bukkit.getWorlds();
        for (org.bukkit.World w : worlds) {
            for (org.bukkit.entity.TextDisplay td : w.getEntitiesByClass(org.bukkit.entity.TextDisplay.class)) {
                org.bukkit.Location loc = td.getLocation();
                double dist = 0.0;
                if (center != null && center.getWorld() == w) {
                    double dSq = loc.distanceSquared(center);
                    if (dSq > radiusSq) continue;
                    dist = Math.sqrt(dSq);
                }
                bukkitTotal++;
                if (trackedJavaIds.contains(td.getEntityId())) {
                    bukkitTracked++;
                    continue;
                }
                bukkitUntracked++;
                org.joml.Vector3f sc = td.getTransformation().getScale();
                Component comp = td.text();
                String plain = comp != null ? net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(comp) : "";
                plain = plain.replace("\n", "\\n");
                org.bukkit.Color bg = td.getBackgroundColor();
                String bgStr = bg != null
                        ? String.format(Locale.ROOT, "#%02X%02X%02X(a=%d)", bg.getRed(), bg.getGreen(), bg.getBlue(), bg.getAlpha())
                        : "default";
                logLine.accept(String.format(Locale.ROOT,
                        "[Holo-WorldScan] javaId=%d dist=%.1f pos=(%.2f,%.2f,%.2f) billboard=%s shadowed=%s scale=(%.2f,%.2f,%.2f) bg=%s | TXT=\"%s\"",
                        td.getEntityId(), dist, loc.getX(), loc.getY(), loc.getZ(),
                        td.getBillboard(), td.isShadowed(), sc.x, sc.y, sc.z, bgStr, plain));
            }
            for (org.bukkit.entity.ArmorStand as : w.getEntitiesByClass(org.bukkit.entity.ArmorStand.class)) {
                if (!as.isCustomNameVisible() || as.customName() == null) continue;
                if (center != null && center.getWorld() == w && as.getLocation().distanceSquared(center) > radiusSq) continue;
                namedArmorStands++;
            }
        }
        String centerDesc = center != null && center.getWorld() != null
                ? String.format(Locale.ROOT, "world=%s center=(%.1f,%.1f,%.1f)", center.getWorld().getName(), center.getX(), center.getY(), center.getZ())
                : "world=ALL";
        logLine.accept(String.format(Locale.ROOT,
                "[HoloShadow-WorldScan] %s radius=%.0f bukkitTextDisplays=%d (tracked=%d, untracked=%d) namedArmorStands=%d",
                centerDesc, scanRadius, bukkitTotal, bukkitTracked, bukkitUntracked, namedArmorStands));

        int fancyExtra = appendFancyHologramsScan(center, scanRadius, logLine);
        return bukkitUntracked + fancyExtra;
    }

    private int appendFancyHologramsScan(org.bukkit.Location center, double scanRadius, java.util.function.Consumer<String> logLine) {
        try {
            Class<?> cPlugin = Class.forName("de.oliver.fancyholograms.api.FancyHologramsPlugin");
            Object fh = cPlugin.getMethod("get").invoke(null);
            if (fh == null) return 0;
            Object mgr = fh.getClass().getMethod("getHologramManager").invoke(fh);
            if (mgr == null) return 0;
            @SuppressWarnings("unchecked")
            java.util.Collection<Object> holos = (java.util.Collection<Object>) mgr.getClass().getMethod("getHolograms").invoke(mgr);
            if (holos == null || holos.isEmpty()) return 0;
            double radiusSq = scanRadius * scanRadius;
            int inRange = 0;
            for (Object h : holos) {
                Object data = h.getClass().getMethod("getData").invoke(h);
                if (data == null) continue;
                org.bukkit.Location loc = (org.bukkit.Location) data.getClass().getMethod("getLocation").invoke(data);
                if (loc == null || loc.getWorld() == null) continue;
                double dist = 0.0;
                if (center != null && center.getWorld() != null) {
                    if (!loc.getWorld().equals(center.getWorld())) continue;
                    double dSq = loc.distanceSquared(center);
                    if (dSq > radiusSq) continue;
                    dist = Math.sqrt(dSq);
                }
                inRange++;
                String name = String.valueOf(data.getClass().getMethod("getName").invoke(data));
                Object type = data.getClass().getMethod("getType").invoke(data);
                Object bb = invokeOptional(data, "getBillboard");
                Object visDist = invokeOptional(data, "getVisibilityDistance");
                Object shadowed = invokeOptional(data, "hasTextShadow");
                Object scale = invokeOptional(data, "getScale");
                Object textLines = invokeOptional(data, "getText");
                String txt = textLines instanceof java.util.List<?> list
                        ? String.join("\\n", list.stream().map(String::valueOf).toList())
                        : String.valueOf(textLines);
                logLine.accept(String.format(Locale.ROOT,
                        "[Holo-FancyScan] name=%s dist=%.1f pos=(%.2f,%.2f,%.2f) type=%s billboard=%s visDist=%s shadow=%s scale=%s | TXT=\"%s\"",
                        name, dist, loc.getX(), loc.getY(), loc.getZ(),
                        type, bb, visDist, shadowed, scale, txt));
            }
            logLine.accept(String.format(Locale.ROOT,
                    "[HoloShadow-FancyScan] total=%d inRadius(%.0f)=%d", holos.size(), scanRadius, inRange));
            return inRange;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable t) {
            logLine.accept("[HoloShadow-FancyScan] unavailable: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            return 0;
        }
    }

    private static Object invokeOptional(Object target, String methodName) {
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static String auditGeyserLivePackHash(String diskHashShort) {
        try {
            Class<?> regClass = Class.forName("org.geysermc.geyser.registry.Registries");
            Object packsReg = regClass.getField("RESOURCE_PACKS").get(null);
            Object mapObj = packsReg.getClass().getMethod("get").invoke(packsReg);
            if (!(mapObj instanceof Map<?, ?> map)) {
                return "";
            }
            for (Object pack : map.values()) {
                if (pack == null) continue;
                Object manifest = pack.getClass().getMethod("manifest").invoke(pack);
                if (manifest == null) continue;
                Object header = manifest.getClass().getMethod("header").invoke(manifest);
                if (header == null) continue;
                String uuid = String.valueOf(header.getClass().getMethod("uuid").invoke(header));
                if (!"1d6464c5-495b-4511-aec0-0e1d6a130237".equalsIgnoreCase(uuid)) {
                    continue;
                }
                Object codec = pack.getClass().getMethod("codec").invoke(pack);
                if (codec == null) continue;
                byte[] liveSha = (byte[]) codec.getClass().getMethod("sha256").invoke(codec);
                String liveShort = bytesToHexShort(liveSha);
                if (liveShort.equalsIgnoreCase(diskHashShort)) {
                    return " liveGeyser=OK";
                }
                return " [CRITICAL: liveGeyser=" + liveShort + " != disk=" + diskHashShort + " (BEDROCK WILL REJECT PACK!)]";
            }
            return " [WARN: VinixMC not in Geyser Registries.RESOURCE_PACKS]";
        } catch (ClassNotFoundException ignored) {
            return "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String bytesToHexShort(byte[] hash) {
        if (hash == null || hash.length < 4) return "?";
        return String.format(Locale.ROOT, "%02x%02x%02x%02x%02x%02x",
                hash[0] & 0xFF, hash[1] & 0xFF, hash[2] & 0xFF, hash[3] & 0xFF, hash[4] & 0xFF, hash[5] & 0xFF);
    }

    private static String readManifestVersionFromBytes(byte[] zipBytes) {
        if (zipBytes == null || zipBytes.length == 0) return "?";
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zipBytes))) {
            java.util.zip.ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                if ("manifest.json".equals(ze.getName())) {
                    String s = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    int idx = s.indexOf("\"version\"");
                    if (idx >= 0) {
                        int a = s.indexOf('[', idx), b = s.indexOf(']', a);
                        if (a >= 0 && b > a) return s.substring(a, b + 1);
                    }
                    return "no-ver";
                }
            }
        } catch (Throwable ignored) {
        }
        return "err";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("vinixbedrock.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> out = new ArrayList<>(3);
            String p = args[0].toLowerCase(Locale.ROOT);
            if ("reload".startsWith(p)) out.add("reload");
            if ("status".startsWith(p)) out.add("status");
            if ("debug".startsWith(p)) out.add("debug");
            return out;
        }
        return List.of();
    }
}
