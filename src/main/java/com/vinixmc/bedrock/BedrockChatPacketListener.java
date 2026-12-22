package com.vinixmc.bedrock;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.protocol.chat.ChatType;
import com.github.retrooper.packetevents.protocol.chat.message.ChatMessage;
import com.github.retrooper.packetevents.protocol.chat.message.ChatMessage_v1_19_3;
import com.github.retrooper.packetevents.protocol.component.ComponentType;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.component.builtin.item.BundleContents;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemContainerContents;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemLore;
import com.github.retrooper.packetevents.protocol.component.builtin.item.WrittenBookContent;
import com.github.retrooper.packetevents.protocol.dialog.CommonDialogData;
import com.github.retrooper.packetevents.protocol.dialog.ConfirmationDialog;
import com.github.retrooper.packetevents.protocol.dialog.Dialog;
import com.github.retrooper.packetevents.protocol.dialog.DialogListDialog;
import com.github.retrooper.packetevents.protocol.dialog.MultiActionDialog;
import com.github.retrooper.packetevents.protocol.dialog.NoticeDialog;
import com.github.retrooper.packetevents.protocol.dialog.ServerLinksDialog;
import com.github.retrooper.packetevents.protocol.dialog.body.DialogBody;
import com.github.retrooper.packetevents.protocol.dialog.body.ItemDialogBody;
import com.github.retrooper.packetevents.protocol.dialog.body.PlainMessage;
import com.github.retrooper.packetevents.protocol.dialog.body.PlainMessageDialogBody;
import com.github.retrooper.packetevents.protocol.dialog.button.ActionButton;
import com.github.retrooper.packetevents.protocol.dialog.button.CommonButtonData;
import com.github.retrooper.packetevents.protocol.dialog.input.BooleanInputControl;
import com.github.retrooper.packetevents.protocol.dialog.input.Input;
import com.github.retrooper.packetevents.protocol.dialog.input.InputControl;
import com.github.retrooper.packetevents.protocol.dialog.input.NumberRangeInputControl;
import com.github.retrooper.packetevents.protocol.dialog.input.SingleOptionInputControl;
import com.github.retrooper.packetevents.protocol.dialog.input.TextInputControl;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.nbt.NBT;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.recipe.data.MerchantOffer;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.protocol.score.FixedScoreFormat;
import com.github.retrooper.packetevents.protocol.score.ScoreFormat;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityType;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import com.github.retrooper.packetevents.util.Filterable;
import com.github.retrooper.packetevents.util.adventure.AdventureSerializer;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.configuration.server.WrapperConfigServerDisconnect;
import com.github.retrooper.packetevents.wrapper.configuration.server.WrapperConfigServerShowDialog;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientCreativeInventoryAction;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerActionBar;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChatMessage;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerClearTitles;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDeathCombatEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDisconnect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDisguisedChat;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMerchantOffers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerListHeaderAndFooter;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResetScore;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerScoreboardObjective;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetCursorItem;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPlayerInventory;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetTitleSubtitle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetTitleText;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetTitleTimes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerShowDialog;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSystemChatMessage;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateScore;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TranslationArgument;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BedrockChatPacketListener implements PacketListener {

    private static final int TEXT_DISPLAY_TEXT_INDEX = 23;
    private static final int TEXT_DISPLAY_FLAGS_INDEX = 27;
    private static final int MAX_TRACKED_ENTITIES_PER_PLAYER = 8192;
    private static final int PLAYER_INVENTORY_SLOT_COUNT = 36;
    private static final String SCOREBOARD_BLACK_SHADOW_MARKER = "\u200C";
    private static final String SCOREBOARD_NO_SHADOW_MARKER = "\u200D";

    // Single-pass component scan bitmask flags
    private static final int SCAN_NON_ASCII_OR_RGB = 1;
    private static final int SCAN_NON_DEFAULT8_OR_RGB = 1 << 1;
    private static final int SCAN_SHADOW_BLACK = 1 << 2;
    private static final int SCAN_SHADOW_TINTED = 1 << 3;
    private static final int SCAN_SHADOW_NONE = 1 << 4;

    private record BedrockSession(boolean bedrock, boolean mobileDevice, boolean nativeArabicRtl) {
    }

    private record OpenWindowState(int windowId, int topSlots) {
    }

    private record TitleTimesState(int fadeIn, int stay, int fadeOut) {
        static final TitleTimesState DEFAULT = new TitleTimesState(10, 70, 20);

        long durationMs() {
            long totalTicks = Math.max(0L, fadeIn) + Math.max(0L, stay) + Math.max(0L, fadeOut);
            return Math.max(500L, totalTicks * 50L);
        }
    }

    private static final byte[] SIGN_KEY_FRONT = "front_text".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SIGN_KEY_BACK = "back_text".getBytes(StandardCharsets.US_ASCII);

    private static final class TrackedItemFrame {
        final int entityId;
        final Optional<UUID> uuid;
        final Vector3d position;
        final float pitch;
        final float yaw;
        final float headYaw;
        final int data;
        final Optional<Vector3d> velocity;
        boolean currentlyGlow;
        final Map<Integer, EntityData<?>> lastMetadata = new LinkedHashMap<>();

        TrackedItemFrame(WrapperPlayServerSpawnEntity w) {
            this.entityId = w.getEntityId();
            this.uuid = w.getUUID();
            this.position = w.getPosition();
            this.pitch = w.getPitch();
            this.yaw = w.getYaw();
            this.headYaw = w.getHeadYaw();
            this.data = w.getData();
            this.velocity = w.getVelocity();
            this.currentlyGlow = false;
        }

        WrapperPlayServerSpawnEntity toSpawnPacket(EntityType type) {
            return new WrapperPlayServerSpawnEntity(
                    entityId, uuid, type, position, pitch, yaw, headYaw, data, velocity
            );
        }
    }

    private static final BedrockSession JAVA_SESSION = new BedrockSession(false, false, false);

    private final VinixBedrockPlugin plugin;
    private final GeyserDebugShadowBridge geyserShadowBridge;
    private final BedrockTabListManager tabListManager;
    private final Map<UUID, BedrockSession> sessionCache = new ConcurrentHashMap<>();
    private final Map<UUID, ConcurrentHashMap<Integer, Boolean>> playerEntityShadow = new ConcurrentHashMap<>();
    private final Map<UUID, ConcurrentHashMap<Integer, TrackedItemFrame>> playerItemFrames = new ConcurrentHashMap<>();
    private final Map<UUID, OpenWindowState> playerOpenWindow = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> playerScoreboardTeams = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> playerScoreboardEntries = new ConcurrentHashMap<>();
    private record CapturedGuiLoreEntry(String label, boolean chestTitle, boolean chest24Bit, java.util.Set<Integer> rgbColors) {
    }

    private final Map<String, CapturedGuiLoreEntry> capturedGuiLoreEntries = new ConcurrentHashMap<>();
    private static final int MAX_CAPTURED_GUI_LORE_ENTRIES = 48;

    private final Map<UUID, TitleTimesState> playerTitleTimes = new ConcurrentHashMap<>();
    private final Set<UUID> creativePlayers = ConcurrentHashMap.newKeySet();
    private volatile UUID javaTabMirrorUuid = null;

    public BedrockChatPacketListener(VinixBedrockPlugin plugin) {
        this.plugin = plugin;
        this.geyserShadowBridge = new GeyserDebugShadowBridge(plugin);
        this.tabListManager = new BedrockTabListManager(plugin);
        this.tabListManager.start();
    }

    public BedrockTabListManager getTabListManager() {
        return tabListManager;
    }

    public void cleanupAll() {
        tabListManager.stop();
        geyserShadowBridge.clearAll();
        playerEntityShadow.clear();
        playerItemFrames.clear();
        playerOpenWindow.clear();
        playerScoreboardTeams.clear();
        playerScoreboardEntries.clear();
        playerTitleTimes.clear();
        sessionCache.clear();
        creativePlayers.clear();
        javaTabMirrorUuid = null;
    }

    public boolean needsBukkitCameraUpdate(UUID uuid) {
        return geyserShadowBridge.needsBukkitCameraFallback(uuid);
    }

    public void updatePlayerCamera(Player player) {
        if (player != null && geyserShadowBridge.needsBukkitCameraFallback(player.getUniqueId())) {
            geyserShadowBridge.updatePlayerCamera(player, player.getEyeLocation());
        }
    }

    public void clearSessionCache() {
        sessionCache.clear();
    }

    public void clearGeyserDebugBridge() {
        geyserShadowBridge.clearAll();
    }

    public void setCreative(UUID uuid, boolean creative) {
        if (uuid == null) {
            return;
        }
        if (creative) {
            creativePlayers.add(uuid);
        } else {
            creativePlayers.remove(uuid);
        }
    }

    public int getActiveHologramBgCount() {
        return geyserShadowBridge.getActiveHologramBgCount();
    }

    public int refreshAllHologramBackgrounds(boolean forceDebugDump) {
        if (forceDebugDump) {
            geyserShadowBridge.resetDebugLogDedupe();
        }
        return geyserShadowBridge.refreshAllHologramBackgrounds(forceDebugDump);
    }

    public int dumpTrackedGradients(java.util.function.Consumer<String> sink) {
        return geyserShadowBridge.dumpTrackedGradients(sink);
    }

    public int dumpMobileClientAudit(java.util.function.Consumer<String> sink) {
        return geyserShadowBridge.dumpMobileClientAudit(sink, uuid -> {
            BedrockSession s = sessionCache.get(uuid);
            return s != null ? s.mobileDevice() : null;
        });
    }

    public int dumpClientLagAudit(java.util.function.Consumer<String> sink) {
        return geyserShadowBridge.dumpClientLagAudit(sink);
    }

    public int dumpTrackedShadows(java.util.function.Consumer<String> sink) {
        return geyserShadowBridge.dumpTrackedShadows(sink);
    }

    public java.util.Set<Integer> getTrackedShadowJavaEntityIds() {
        return geyserShadowBridge.getTrackedJavaEntityIds();
    }

    public java.util.List<UUID> getActiveShadowSessionUuids() {
        return geyserShadowBridge.getActiveSessionUuids();
    }

    public int setShadowPixelScale(float unitPx) {
        return geyserShadowBridge.setBedrockPixelScaleOverride(unitPx);
    }

    public void removePlayerState(UUID uuid) {
        if (uuid == null) {
            return;
        }
        geyserShadowBridge.clearPlayer(uuid);
        tabListManager.removePlayer(uuid);
        creativePlayers.remove(uuid);
        playerOpenWindow.remove(uuid);
        playerScoreboardTeams.remove(uuid);
        playerScoreboardEntries.remove(uuid);
        playerTitleTimes.remove(uuid);
        playerEntityShadow.remove(uuid);
        playerItemFrames.remove(uuid);
        sessionCache.remove(uuid);
        if (uuid.equals(javaTabMirrorUuid)) {
            javaTabMirrorUuid = null;
        }
    }

    public int getActiveBedrockSessionCount() {
        int count = 0;
        for (BedrockSession session : sessionCache.values()) {
            if (session.bedrock()) {
                count++;
            }
        }
        return count;
    }

    private BedrockSession resolveSession(UUID uuid, boolean allowCacheJava) {
        BedrockSession cached = sessionCache.get(uuid);
        if (cached != null) {
            return cached;
        }
        FloodgateApi api;
        try {
            api = FloodgateApi.getInstance();
        } catch (Throwable ignored) {
            return JAVA_SESSION;
        }
        if (api == null) {
            return JAVA_SESSION;
        }
        FloodgatePlayer fg = api.getPlayer(uuid);
        if (fg == null) {
            if (allowCacheJava) {
                sessionCache.put(uuid, JAVA_SESSION);
            }
            return JAVA_SESSION;
        }
        String osName = resolveDeviceOsName(fg);
        boolean mobile = "GOOGLE".equals(osName) || "ANDROID".equals(osName)
                || "IOS".equals(osName) || "AMAZON".equals(osName);
        String clientVer = null;
        try {
            clientVer = fg.getVersion();
        } catch (Throwable ignored) {
        }
        boolean nativeArabic = hasNativeArabicRtl(clientVer);
        BedrockSession session = new BedrockSession(true, mobile, nativeArabic);
        sessionCache.put(uuid, session);
        if (plugin.isDebugRgb()) {
            plugin.getLogger().info("[RgbDebug] Bedrock session: uuid=" + uuid + " deviceOs=" + osName
                    + " ver=" + clientVer + " mobileUi=" + mobile + " nativeArabicRtl=" + nativeArabic);
        }
        return session;
    }

    /**
     * Mojang added official native Arabic/Persian RTL BiDi + contextual letter shaping to Minecraft Bedrock
     * starting in version 26.70 (reported by Floodgate as {@code 1.26.70+} or {@code 26.70+}, MCPE-235981).
     * Running server-side {@link ArabicShaper} on those clients double-reverses Arabic text (e.g. تيست -> تسيت).
     */
    static boolean hasNativeArabicRtl(String version) {
        if (version == null || version.isEmpty()) {
            return false;
        }
        int[] nums = new int[3];
        int count = 0;
        int cur = 0;
        boolean inNum = false;
        for (int i = 0; i < version.length() && count < 3; i++) {
            char c = version.charAt(i);
            if (c >= '0' && c <= '9') {
                cur = cur * 10 + (c - '0');
                inNum = true;
            } else if (inNum) {
                nums[count++] = cur;
                cur = 0;
                inNum = false;
            }
        }
        if (inNum && count < 3) {
            nums[count++] = cur;
        }
        if (count < 2) {
            return false;
        }
        if (nums[0] >= 26) {
            return nums[0] > 26 || nums[1] >= 70;
        }
        if (nums[0] == 1) {
            if (nums[1] > 26) {
                return true;
            }
            return nums[1] == 26 && count >= 3 && nums[2] >= 70;
        }
        return false;
    }

    public boolean shouldFixArabic(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        return shouldFixArabic(resolveSession(uuid, false));
    }

    private boolean shouldFixArabic(BedrockSession session) {
        if (session.nativeArabicRtl()) {
            return false;
        }
        return switch (plugin.getArabicShapingMode()) {
            case ALL -> true;
            case MOBILE -> session.mobileDevice();
            case OFF -> false;
        };
    }

    private static boolean isRelevantServerPacket(PacketTypeCommon type) {
        return type == PacketType.Play.Server.WINDOW_ITEMS
                || type == PacketType.Play.Server.SET_SLOT
                || type == PacketType.Play.Server.SET_CURSOR_ITEM
                || type == PacketType.Play.Server.SET_PLAYER_INVENTORY
                || type == PacketType.Play.Server.ENTITY_EQUIPMENT
                || type == PacketType.Play.Server.SHOW_DIALOG
                || type == PacketType.Configuration.Server.SHOW_DIALOG
                || type == PacketType.Play.Server.CLOSE_WINDOW
                || type == PacketType.Play.Server.SPAWN_ENTITY
                || type == PacketType.Play.Server.ENTITY_METADATA
                || type == PacketType.Play.Server.DESTROY_ENTITIES
                || type == PacketType.Play.Server.JOIN_GAME
                || type == PacketType.Play.Server.RESPAWN
                || type == PacketType.Play.Server.BOSS_BAR
                || type == PacketType.Play.Server.PLAYER_LIST_HEADER_AND_FOOTER
                || type == PacketType.Play.Server.PLAYER_INFO_UPDATE
                || type == PacketType.Play.Server.PLAYER_INFO_REMOVE
                || type == PacketType.Play.Server.OPEN_WINDOW
                || type == PacketType.Play.Server.SCOREBOARD_OBJECTIVE
                || type == PacketType.Play.Server.UPDATE_SCORE
                || type == PacketType.Play.Server.RESET_SCORE
                || type == PacketType.Play.Server.TEAMS
                || type == PacketType.Play.Server.SYSTEM_CHAT_MESSAGE
                || type == PacketType.Play.Server.CHAT_MESSAGE
                || type == PacketType.Play.Server.DISGUISED_CHAT
                || type == PacketType.Play.Server.ACTION_BAR
                || type == PacketType.Play.Server.SET_TITLE_TEXT
                || type == PacketType.Play.Server.SET_TITLE_SUBTITLE
                || type == PacketType.Play.Server.SET_TITLE_TIMES
                || type == PacketType.Play.Server.CLEAR_TITLES
                || type == PacketType.Play.Server.DEATH_COMBAT_EVENT
                || type == PacketType.Play.Server.MERCHANT_OFFERS
                || type == PacketType.Play.Server.BLOCK_ENTITY_DATA
                || type == PacketType.Play.Server.CHUNK_DATA
                || type == PacketType.Play.Server.DISCONNECT
                || type == PacketType.Configuration.Server.DISCONNECT;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.isCancelled()) {
            return;
        }
        var packetType = event.getPacketType();
        if (packetType == PacketType.Play.Client.CLOSE_WINDOW) {
            if (event.getUser() != null && event.getUser().getUUID() != null) {
                playerOpenWindow.remove(event.getUser().getUUID());
            }
            return;
        }
        if (packetType != PacketType.Play.Client.CREATIVE_INVENTORY_ACTION) {
            return;
        }
        if (event.getUser() == null || event.getUser().getUUID() == null) {
            return;
        }
        if (!resolveSession(event.getUser().getUUID(), true).bedrock()) {
            return;
        }
        WrapperPlayClientCreativeInventoryAction wrapper = new WrapperPlayClientCreativeInventoryAction(event);
        ItemStack stack = wrapper.getItemStack();
        ItemStack cleaned = FlatGlassPaneMapper.cleanCreativeInboundIfPresent(stack);
        if (cleaned != null) {
            wrapper.setItemStack(cleaned);
            event.markForReEncode(true);
        }
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        if (event.getUser() != null && event.getUser().getUUID() != null) {
            removePlayerState(event.getUser().getUUID());
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) {
            return;
        }
        var packetType = event.getPacketType();
        if (!isRelevantServerPacket(packetType)) {
            return;
        }
        if (event.getUser() == null) {
            return;
        }
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) {
            return;
        }

        // Always reset transient per-world state & re-verify Floodgate session on JOIN_GAME/RESPAWN
        if (packetType == PacketType.Play.Server.JOIN_GAME) {
            geyserShadowBridge.onDimensionChange(uuid);
            tabListManager.onJoinGame(uuid);
            playerEntityShadow.remove(uuid);
            playerItemFrames.remove(uuid);
            playerOpenWindow.remove(uuid);
            playerScoreboardTeams.remove(uuid);
            playerScoreboardEntries.remove(uuid);
            playerTitleTimes.remove(uuid);
            sessionCache.remove(uuid);
            if (uuid.equals(javaTabMirrorUuid)) {
                javaTabMirrorUuid = null;
            }
            BedrockSession joined = resolveSession(uuid, false);
            if (joined.bedrock()) {
                if (plugin.isFlatGlassPanes() && !plugin.isGuiGlassSwapReady()) {
                    plugin.refreshGeyserFlatGlassStatusAsyncSafe();
                }
                if (plugin.isBedrockFormsRgb() || plugin.isGeyserDebugBridgeNeeded()) {
                    geyserShadowBridge.ensureHooked(uuid);
                }
            }
            return;
        }
        if (packetType == PacketType.Play.Server.RESPAWN) {
            geyserShadowBridge.onDimensionChange(uuid);
            playerEntityShadow.remove(uuid);
            playerItemFrames.remove(uuid);
            playerOpenWindow.remove(uuid);
            return;
        }

        BedrockSession session = resolveSession(uuid, true);
        if (!session.bedrock()) {
            // Passively mirror TEAMS and PLAYER_INFO_UPDATE from ONE designated Java viewer (instead of
            // decoding every broadcast N times for N Java players) and pre-filter raw Netty bytes so
            // sidebar scoreboard ticks & latency refreshes cost ~0 CPU on Java players.
            if (plugin.isBedrockTabList()) {
                if (packetType == PacketType.Play.Server.TEAMS) {
                    if (isDesignatedJavaMirror(uuid) && shouldDecodeGlobalTeamsPacket(event)) {
                        tabListManager.onGlobalTeamsPacket(new WrapperPlayServerTeams(event));
                    }
                } else if (packetType == PacketType.Play.Server.PLAYER_INFO_UPDATE) {
                    if (isDesignatedJavaMirror(uuid) && shouldDecodeGlobalPlayerInfoUpdate(event)) {
                        tabListManager.onGlobalPlayerInfoUpdate(new WrapperPlayServerPlayerInfoUpdate(event));
                    }
                }
            }
            return;
        }

        boolean fixArabic = shouldFixArabic(session);
        boolean mobileUi = session.mobileDevice();

        // Inventory & GUI packets: Flat 2D glass panes + Java-style item tooltips (RGB, Bold, Emojis, Arabic)
        if (packetType == PacketType.Play.Server.WINDOW_ITEMS) {
            handleWindowItems(event, uuid, fixArabic, mobileUi);
            return;
        } else if (packetType == PacketType.Play.Server.SET_SLOT) {
            handleSetSlot(event, uuid, fixArabic, mobileUi);
            return;
        } else if (packetType == PacketType.Play.Server.SET_CURSOR_ITEM) {
            handleSingleInventoryItem(event, uuid, fixArabic, mobileUi, true);
            return;
        } else if (packetType == PacketType.Play.Server.SET_PLAYER_INVENTORY) {
            handleSingleInventoryItem(event, uuid, fixArabic, mobileUi, false);
            return;
        } else if (packetType == PacketType.Play.Server.CLOSE_WINDOW) {
            playerOpenWindow.remove(uuid);
            return;
        }

        // Entity holograms, nametags & selective invisible ItemFrame swap
        if (packetType == PacketType.Play.Server.SPAWN_ENTITY) {
            if (plugin.isInvisibleItemFrames()) {
                WrapperPlayServerSpawnEntity wrapper = new WrapperPlayServerSpawnEntity(event);
                EntityType spawnType = wrapper.getEntityType();
                if (spawnType == EntityTypes.ITEM_FRAME || spawnType == EntityTypes.GLOW_ITEM_FRAME) {
                    ConcurrentHashMap<Integer, TrackedItemFrame> map = playerItemFrames.computeIfAbsent(
                            uuid, k -> new ConcurrentHashMap<>()
                    );
                    if (map.size() >= MAX_TRACKED_ENTITIES_PER_PLAYER) {
                        map.clear();
                    }
                    map.put(wrapper.getEntityId(), new TrackedItemFrame(wrapper));
                    // Spawn real visible GLOW_ITEM_FRAME as regular ITEM_FRAME so it never disappears on Bedrock
                    // (VinixMC.mcpack reserves minecraft:glow_frame exclusively for invisible frames).
                    if (spawnType == EntityTypes.GLOW_ITEM_FRAME) {
                        wrapper.setEntityType(EntityTypes.ITEM_FRAME);
                        event.markForReEncode(true);
                    }
                }
            }
            return;
        } else if (packetType == PacketType.Play.Server.ENTITY_METADATA) {
            handleEntityMetadata(event, uuid, fixArabic);
            return;
        } else if (packetType == PacketType.Play.Server.DESTROY_ENTITIES) {
            WrapperPlayServerDestroyEntities wrapper = new WrapperPlayServerDestroyEntities(event);
            int[] ids = wrapper.getEntityIds();
            if (ids != null) {
                geyserShadowBridge.onJavaEntitiesDestroyed(uuid, ids);
                ConcurrentHashMap<Integer, Boolean> map = playerEntityShadow.get(uuid);
                if (map != null && !map.isEmpty()) {
                    for (int id : ids) {
                        map.remove(id);
                    }
                }
                ConcurrentHashMap<Integer, TrackedItemFrame> frameMap = playerItemFrames.get(uuid);
                if (frameMap != null && !frameMap.isEmpty()) {
                    for (int id : ids) {
                        frameMap.remove(id);
                    }
                }
            }
            return;
        }

        // HUD, Tablist, GUI titles, Scoreboards & Teams
        if (packetType == PacketType.Play.Server.BOSS_BAR) {
            WrapperPlayServerBossBar wrapper = new WrapperPlayServerBossBar(event);
            if (BedrockTabListManager.isTabBossBarUuid(wrapper.getUUID())) {
                return;
            }
            var action = wrapper.getAction();
            if (action == WrapperPlayServerBossBar.Action.ADD || action == WrapperPlayServerBossBar.Action.UPDATE_TITLE) {
                Component original = wrapper.getTitle();
                if (original != null) {
                    Component updated = processRootComponent(original, false, fixArabic, mobileUi, true);
                    if (updated != original) {
                        wrapper.setTitle(updated);
                        event.markForReEncode(true);
                    }
                }
            }
            return;
        } else if (packetType == PacketType.Play.Server.PLAYER_LIST_HEADER_AND_FOOTER) {
            WrapperPlayServerPlayerListHeaderAndFooter wrapper = new WrapperPlayServerPlayerListHeaderAndFooter(event);
            Component origHeader = wrapper.getHeader();
            Component origFooter = wrapper.getFooter();
            Component newHeader = processRootComponent(origHeader, false, fixArabic, mobileUi);
            Component newFooter = processRootComponent(origFooter, false, fixArabic, mobileUi);
            if (newHeader != origHeader || newFooter != origFooter) {
                wrapper.setHeader(newHeader);
                wrapper.setFooter(newFooter);
                event.markForReEncode(true);
            }
            tabListManager.onHeaderFooter(uuid, newHeader, newFooter);
            return;
        } else if (packetType == PacketType.Play.Server.PLAYER_INFO_UPDATE) {
            handlePlayerInfoUpdate(event, uuid, fixArabic, mobileUi);
            return;
        } else if (packetType == PacketType.Play.Server.PLAYER_INFO_REMOVE) {
            tabListManager.onPlayerInfoRemove(uuid, new WrapperPlayServerPlayerInfoRemove(event));
            return;
        } else if (packetType == PacketType.Play.Server.OPEN_WINDOW) {
            WrapperPlayServerOpenWindow wrapper = new WrapperPlayServerOpenWindow(event);
            int menuType = wrapper.getType();
            int containerId = wrapper.getContainerId();
            if (containerId > 0) {
                int estimatedTop = estimateTopContainerSlots(menuType);
                playerOpenWindow.put(uuid, new OpenWindowState(containerId, estimatedTop));
            }
            Component original = wrapper.getTitle();
            boolean isChestScreen = (menuType >= 0 && menuType <= 5);
            Component updated = isChestScreen
                    ? processChestTitleComponent(original, fixArabic, mobileUi)
                    : processRootComponent(original, false, fixArabic, mobileUi);
            if (updated != original) {
                wrapper.setTitle(updated);
                event.markForReEncode(true);
            }
            return;
        } else if (packetType == PacketType.Play.Server.SCOREBOARD_OBJECTIVE) {
            WrapperPlayServerScoreboardObjective wrapper = new WrapperPlayServerScoreboardObjective(event);
            boolean modified = false;
            Component original = wrapper.getDisplayName();
            if (original != null) {
                Component updated = processScoreboardComponent(original, fixArabic, mobileUi);
                if (updated != original) {
                    wrapper.setDisplayName(updated);
                    modified = true;
                }
            }
            ScoreFormat scoreFormat = wrapper.getScoreFormat();
            if (scoreFormat instanceof FixedScoreFormat fixed && fixed.getValue() != null) {
                Component updatedFmt = processScoreboardComponent(fixed.getValue(), fixArabic, mobileUi);
                if (updatedFmt != fixed.getValue()) {
                    wrapper.setScoreFormat(new FixedScoreFormat(updatedFmt));
                    modified = true;
                }
            }
            if (modified) {
                event.markForReEncode(true);
            }
            return;
        } else if (packetType == PacketType.Play.Server.UPDATE_SCORE) {
            WrapperPlayServerUpdateScore wrapper = new WrapperPlayServerUpdateScore(event);
            boolean modified = false;
            String entityName = wrapper.getEntityName();
            if (entityName != null && !entityName.isEmpty()) {
                Set<String> entries = playerScoreboardEntries.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
                if (entries.size() < 256) {
                    entries.add(entityName);
                }
            }
            Component original = wrapper.getEntityDisplayName();
            if (original != null) {
                Component updated = processScoreboardComponent(original, fixArabic, mobileUi);
                if (updated != original) {
                    wrapper.setEntityDisplayName(updated);
                    modified = true;
                }
            }
            ScoreFormat scoreFormat = wrapper.getScoreFormat();
            if (scoreFormat instanceof FixedScoreFormat fixed && fixed.getValue() != null) {
                Component updatedFmt = processScoreboardComponent(fixed.getValue(), fixArabic, mobileUi);
                if (updatedFmt != fixed.getValue()) {
                    wrapper.setScoreFormat(new FixedScoreFormat(updatedFmt));
                    modified = true;
                }
            }
            if (modified) {
                event.markForReEncode(true);
            }
            return;
        } else if (packetType == PacketType.Play.Server.RESET_SCORE) {
            WrapperPlayServerResetScore wrapper = new WrapperPlayServerResetScore(event);
            String target = wrapper.getTargetName();
            if (target != null) {
                Set<String> entries = playerScoreboardEntries.get(uuid);
                if (entries != null) {
                    entries.remove(target);
                }
            }
            return;
        } else if (packetType == PacketType.Play.Server.TEAMS) {
            handleTeamsPacket(event, uuid, fixArabic, mobileUi);
            return;
        } else if (packetType == PacketType.Play.Server.MERCHANT_OFFERS) {
            if (plugin.isItemTooltips() || plugin.isWrittenBooks()) {
                handleMerchantOffers(event, fixArabic, mobileUi);
            }
            return;
        } else if (packetType == PacketType.Play.Server.ENTITY_EQUIPMENT) {
            if (plugin.isItemTooltips() || plugin.isWrittenBooks() || plugin.isGuiGlassSwapReady()) {
                handleEntityEquipment(event, fixArabic, mobileUi);
            }
            return;
        } else if (packetType == PacketType.Play.Server.SHOW_DIALOG) {
            handleShowDialog(event, fixArabic, mobileUi, false);
            return;
        } else if (packetType == PacketType.Configuration.Server.SHOW_DIALOG) {
            handleShowDialog(event, fixArabic, mobileUi, true);
            return;
        } else if (packetType == PacketType.Play.Server.BLOCK_ENTITY_DATA) {
            if (plugin.isSigns()) {
                handleBlockEntityData(event, fixArabic);
            }
            return;
        } else if (packetType == PacketType.Play.Server.CHUNK_DATA) {
            if (plugin.isSigns()) {
                handleChunkDataSigns(event, fixArabic);
            }
            return;
        } else if (packetType == PacketType.Play.Server.DEATH_COMBAT_EVENT) {
            WrapperPlayServerDeathCombatEvent wrapper = new WrapperPlayServerDeathCombatEvent(event);
            Component original = wrapper.getDeathMessage();
            if (original != null) {
                Component updated = processRootComponent(original, true, fixArabic, mobileUi, false);
                if (updated != original) {
                    wrapper.setDeathMessage(updated);
                    event.markForReEncode(true);
                }
            }
            return;
        } else if (packetType == PacketType.Play.Server.DISCONNECT) {
            if (plugin.isDisconnectMessages()) {
                WrapperPlayServerDisconnect wrapper = new WrapperPlayServerDisconnect(event);
                Component original = wrapper.getReason();
                if (original != null) {
                    // Bedrock unloads the server resource pack before showing the disconnect dialog,
                    // so keep standard vanilla text/colors (strip unsupported sprites & optionally shape Arabic only)
                    // instead of emitting custom pack glyph codepoints that turn garbled once unloaded.
                    Component updated = processDisconnectComponent(original, fixArabic);
                    if (updated != original) {
                        wrapper.setReason(updated);
                        event.markForReEncode(true);
                    }
                }
            }
            return;
        } else if (packetType == PacketType.Configuration.Server.DISCONNECT) {
            if (plugin.isDisconnectMessages()) {
                WrapperConfigServerDisconnect wrapper = new WrapperConfigServerDisconnect(event);
                Component original = wrapper.getReason();
                if (original != null) {
                    Component updated = processDisconnectComponent(original, fixArabic);
                    if (updated != original) {
                        wrapper.setReason(updated);
                        event.markForReEncode(true);
                    }
                }
            }
            return;
        }

        // Chat, Action Bar & Titles
        if (packetType == PacketType.Play.Server.SYSTEM_CHAT_MESSAGE) {
            WrapperPlayServerSystemChatMessage wrapper = new WrapperPlayServerSystemChatMessage(event);
            Component original = wrapper.getMessage();
            boolean isOverlay = wrapper.isOverlay();
            // ActionBar overlay uses direct $actionbar_text rendering (no \u9B90..\u9B9D marker hacks)
            Component updated = isOverlay
                    ? processRootComponent(original, true, fixArabic, mobileUi, false)
                    : processUi24BitChatOrActionBar(original, fixArabic, mobileUi, true, "CHAT-24BIT");
            if (updated != original) {
                wrapper.setMessage(updated);
                event.markForReEncode(true);
            }
        } else if (packetType == PacketType.Play.Server.CHAT_MESSAGE) {
            handleSignedChatMessage(event, fixArabic, mobileUi);
        } else if (packetType == PacketType.Play.Server.DISGUISED_CHAT) {
            WrapperPlayServerDisguisedChat wrapper = new WrapperPlayServerDisguisedChat(event);
            boolean modified = false;
            Component original = wrapper.getMessage();
            Component updated = processUi24BitChatOrActionBar(original, fixArabic, mobileUi, true, "CHAT-24BIT");
            if (updated != original) {
                wrapper.setMessage(updated);
                modified = true;
            }
            if (transformChatTypeBound(wrapper.getChatFormatting(), fixArabic, mobileUi)) {
                modified = true;
            }
            if (modified) {
                event.markForReEncode(true);
            }
        } else if (packetType == PacketType.Play.Server.ACTION_BAR) {
            WrapperPlayServerActionBar wrapper = new WrapperPlayServerActionBar(event);
            Component original = wrapper.getActionBarText();
            Component updated = processRootComponent(original, true, fixArabic, mobileUi, false);
            if (updated != original) {
                wrapper.setActionBarText(updated);
                event.markForReEncode(true);
            }
        } else if (packetType == PacketType.Play.Server.SET_TITLE_TIMES) {
            WrapperPlayServerSetTitleTimes wrapper = new WrapperPlayServerSetTitleTimes(event);
            int fadeIn = wrapper.getFadeInTicks();
            int stay = wrapper.getStayTicks();
            int fadeOut = wrapper.getFadeOutTicks();
            boolean normalized = false;
            // Java Edition uses -1 to mean "keep default", whereas Geyser/Bedrock treats negative values
            // as 0 ticks (making the title flash for 1 frame and vanish immediately).
            if (fadeIn < 0) {
                fadeIn = 10;
                wrapper.setFadeInTicks(fadeIn);
                normalized = true;
            }
            if (stay < 0) {
                stay = 70;
                wrapper.setStayTicks(stay);
                normalized = true;
            }
            if (fadeOut < 0) {
                fadeOut = 20;
                wrapper.setFadeOutTicks(fadeOut);
                normalized = true;
            }
            playerTitleTimes.put(uuid, new TitleTimesState(fadeIn, stay, fadeOut));
            if (normalized) {
                event.markForReEncode(true);
            }
        } else if (packetType == PacketType.Play.Server.CLEAR_TITLES) {
            WrapperPlayServerClearTitles wrapper = new WrapperPlayServerClearTitles(event);
            geyserShadowBridge.onServerTitleCleared(uuid);
            if (wrapper.getReset()) {
                playerTitleTimes.remove(uuid);
            }
        } else if (packetType == PacketType.Play.Server.SET_TITLE_TEXT) {
            WrapperPlayServerSetTitleText wrapper = new WrapperPlayServerSetTitleText(event);
            Component original = wrapper.getTitle();
            if (hasVisibleNonBlankText(original)) {
                TitleTimesState times = playerTitleTimes.getOrDefault(uuid, TitleTimesState.DEFAULT);
                geyserShadowBridge.onServerTitleShown(uuid, times.durationMs());
            }
            Component updated = processRootComponent(original, true, fixArabic, mobileUi);
            if (updated != original) {
                wrapper.setTitle(updated);
                event.markForReEncode(true);
            }
        } else if (packetType == PacketType.Play.Server.SET_TITLE_SUBTITLE) {
            WrapperPlayServerSetTitleSubtitle wrapper = new WrapperPlayServerSetTitleSubtitle(event);
            Component original = wrapper.getSubtitle();
            if (hasVisibleNonBlankText(original)) {
                TitleTimesState times = playerTitleTimes.getOrDefault(uuid, TitleTimesState.DEFAULT);
                geyserShadowBridge.onServerTitleShown(uuid, times.durationMs());
            }
            Component updated = processRootComponent(original, true, fixArabic, mobileUi);
            if (updated != original) {
                wrapper.setSubtitle(updated);
                event.markForReEncode(true);
            }
        }
    }

    private boolean isDesignatedJavaMirror(UUID uuid) {
        UUID current = javaTabMirrorUuid;
        if (current == null) {
            javaTabMirrorUuid = uuid;
            return true;
        }
        return current.equals(uuid);
    }

    /**
     * Zero-allocation raw ByteBuf pre-check for Java TEAMS packets:
     * skips TeamMode.UPDATE (mode 2, used on every scoreboard tick) and scoreboard team names
     * BEFORE instantiating WrapperPlayServerTeams (which deserializes 3 Adventure components).
     */
    private static boolean shouldDecodeGlobalTeamsPacket(PacketSendEvent event) {
        Object rawBuf = event.getByteBuf();
        if (!(rawBuf instanceof ByteBuf buf)) {
            return true;
        }
        int idx = buf.readerIndex();
        int end = buf.writerIndex();
        if (idx >= end) {
            return false;
        }
        // Read VarInt teamName byte length without mutating readerIndex
        int nameLen = 0;
        int shift = 0;
        while (idx < end) {
            byte b = buf.getByte(idx++);
            nameLen |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                break;
            }
            shift += 7;
            if (shift > 21) {
                return true;
            }
        }
        if (nameLen < 0 || idx + nameLen >= end) {
            return true;
        }
        // Mode byte immediately follows the UTF-8 team name: 0=CREATE, 1=REMOVE, 2=UPDATE, 3=ADD_ENTITIES, 4=REMOVE_ENTITIES
        byte mode = buf.getByte(idx + nameLen);
        if (mode == 2) {
            return false; // onGlobalTeamsPacket ignores UPDATE completely
        }
        // Fast ASCII prefix check to skip sidebar scoreboard teams (tab-sb*, sb_*, sb-*, score*, board_*, line_*)
        if (nameLen >= 3) {
            int c0 = asciiLower(buf.getByte(idx));
            int c1 = asciiLower(buf.getByte(idx + 1));
            int c2 = asciiLower(buf.getByte(idx + 2));
            if (c0 == 's' && c1 == 'b' && (c2 == '_' || c2 == '-')) {
                return false;
            }
            if (nameLen >= 6 && c0 == 't' && c1 == 'a' && c2 == 'b'
                    && buf.getByte(idx + 3) == '-' && asciiLower(buf.getByte(idx + 4)) == 's'
                    && asciiLower(buf.getByte(idx + 5)) == 'b') {
                return false;
            }
            if (nameLen >= 5 && c0 == 's' && c1 == 'c' && c2 == 'o'
                    && asciiLower(buf.getByte(idx + 3)) == 'r' && asciiLower(buf.getByte(idx + 4)) == 'e') {
                return false;
            }
            if (nameLen >= 6 && c0 == 'b' && c1 == 'o' && c2 == 'a'
                    && asciiLower(buf.getByte(idx + 3)) == 'r' && asciiLower(buf.getByte(idx + 4)) == 'd'
                    && buf.getByte(idx + 5) == '_') {
                return false;
            }
            if (nameLen >= 5 && c0 == 'l' && c1 == 'i' && c2 == 'n'
                    && asciiLower(buf.getByte(idx + 3)) == 'e' && buf.getByte(idx + 4) == '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * Zero-allocation raw ByteBuf pre-check for Java PLAYER_INFO_UPDATE packets:
     * onGlobalPlayerInfoUpdate only uses ADD_PLAYER (bit 0 = 0x01) and UPDATE_LIST_ORDER (bit 6 = 0x40),
     * skipping every latency / display-name / gamemode update without deserializing Components.
     */
    private static boolean shouldDecodeGlobalPlayerInfoUpdate(PacketSendEvent event) {
        Object rawBuf = event.getByteBuf();
        if (!(rawBuf instanceof ByteBuf buf)) {
            return true;
        }
        int idx = buf.readerIndex();
        if (idx >= buf.writerIndex()) {
            return false;
        }
        byte actions = buf.getByte(idx);
        return (actions & 0x41) != 0;
    }

    private static int asciiLower(byte b) {
        return (b >= 'A' && b <= 'Z') ? (b + 32) : (b & 0xFF);
    }

    private static boolean hasVisibleNonBlankText(Component comp) {
        if (comp == null) {
            return false;
        }
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            for (int i = 0, len = s.length(); i < len; i++) {
                char c = s.charAt(i);
                if (c == '\u00A7' && i + 1 < len) {
                    i++;
                    continue;
                }
                if (!Character.isWhitespace(c)) {
                    return true;
                }
            }
        } else if (comp instanceof TranslatableComponent || comp instanceof ObjectComponent) {
            return true;
        }
        for (Component child : comp.children()) {
            if (hasVisibleNonBlankText(child)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Zero-allocation raw ByteBuf pre-scan for CHUNK_DATA packets:
     * in Minecraft 1.20+/1.21+, every sign/hanging-sign tile entity stores NBT tags "front_text"/"back_text"
     * as literal ASCII bytes. Skipping chunks that lack these bytes avoids full chunk section/biome/light
     * deserialization on 99%+ of chunks sent to Bedrock players!
     */
    private static boolean chunkBufferMightContainSign(PacketSendEvent event) {
        Object rawBuf = event.getByteBuf();
        if (!(rawBuf instanceof ByteBuf buf)) {
            return true;
        }
        int start = buf.readerIndex();
        int end = buf.writerIndex();
        if (end - start < 32) {
            return false;
        }
        return containsAsciiBytes(buf, start, end, SIGN_KEY_FRONT)
                || containsAsciiBytes(buf, start, end, SIGN_KEY_BACK);
    }

    private static boolean containsAsciiBytes(ByteBuf buf, int start, int end, byte[] needle) {
        int nLen = needle.length;
        int limit = end - nLen;
        byte first = needle[0];
        int pos = start;
        while (pos <= limit) {
            int found = buf.indexOf(pos, limit + 1, first);
            if (found < 0) {
                return false;
            }
            boolean match = true;
            for (int j = 1; j < nLen; j++) {
                if (buf.getByte(found + j) != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return true;
            }
            pos = found + 1;
        }
        return false;
    }

    private void handleWindowItems(PacketSendEvent event, UUID uuid, boolean fixArabic, boolean mobileUi) {
        boolean glassReady = plugin.isGuiGlassSwapReady();
        boolean tooltipsEnabled = plugin.isItemTooltips();
        boolean booksEnabled = plugin.isWrittenBooks();
        boolean debug = plugin.isDebugHolograms();
        if (!glassReady && !tooltipsEnabled && !booksEnabled && !debug) {
            return;
        }
        WrapperPlayServerWindowItems wrapper = new WrapperPlayServerWindowItems(event);
        int windowId = wrapper.getWindowId();
        boolean isContainerWindow = windowId > 0;
        boolean isCreative = creativePlayers.contains(uuid);

        List<ItemStack> items = wrapper.getItems();
        int topSlots = -1;
        if (isContainerWindow && items != null && items.size() > PLAYER_INVENTORY_SLOT_COUNT) {
            // In Minecraft, every open container packet ends with the 36 player inventory + hotbar slots
            topSlots = items.size() - PLAYER_INVENTORY_SLOT_COUNT;
            playerOpenWindow.put(uuid, new OpenWindowState(windowId, topSlots));
        }

        boolean modified = false;
        int panesSeen = 0;
        int rewrittenGlass = 0;

        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                ItemStack item = items.get(i);
                if (item == null || item.isEmpty()) {
                    continue;
                }
                boolean isTopSlot = isContainerWindow && (topSlots < 0 || i < topSlots);
                ItemStack current = item;

                if (debug && FlatGlassPaneMapper.getFlatCmd(current.getType()) != null) {
                    panesSeen++;
                }

                if (glassReady) {
                    if (isTopSlot) {
                        ItemStack flat = FlatGlassPaneMapper.rewriteForGuiIfEligible(current);
                        if (flat != null) {
                            current = flat;
                            items.set(i, flat);
                            modified = true;
                            rewrittenGlass++;
                        }
                    } else if (FlatGlassPaneMapper.applyFlatModelIfEligible(current)) {
                        modified = true;
                        rewrittenGlass++;
                    }
                }

                // Never rewrite tooltips/books on Creative player inventory slots so creative clients can't echo glyphs back
                if ((tooltipsEnabled || booksEnabled) && (isTopSlot || !isCreative)) {
                    if (transformItemComponents(current, tooltipsEnabled, booksEnabled, fixArabic, mobileUi)) {
                        modified = true;
                    }
                }
            }
            if (modified) {
                wrapper.setItems(items);
            }
        }

        Optional<ItemStack> carried = wrapper.getCarriedItem();
        if (carried != null && carried.isPresent()) {
            ItemStack cursor = carried.get();
            if (cursor != null && !cursor.isEmpty()) {
                boolean cursorMod = false;
                // Cursor item keeps real glass pane type (never chorus fruit) so it stays placeable
                if (glassReady && FlatGlassPaneMapper.applyFlatModelIfEligible(cursor)) {
                    cursorMod = true;
                    rewrittenGlass++;
                }
                if ((tooltipsEnabled || booksEnabled) && !isCreative
                        && transformItemComponents(cursor, tooltipsEnabled, booksEnabled, fixArabic, mobileUi)) {
                    cursorMod = true;
                }
                if (cursorMod) {
                    wrapper.setCarriedItem(cursor);
                    modified = true;
                }
            }
        }

        if (debug && (isContainerWindow || panesSeen > 0 || rewrittenGlass > 0)) {
            plugin.getLogger().info("[GlassDebug] WINDOW_ITEMS id=" + windowId
                    + " total=" + (items != null ? items.size() : 0)
                    + " topSlots=" + topSlots
                    + " glassReady=" + glassReady
                    + " panesSeen=" + panesSeen
                    + " rewritten=" + rewrittenGlass
                    + " detail=" + plugin.getFlatGlassStatusDetail());
        }

        if (modified) {
            event.markForReEncode(true);
        }
    }

    private void handleSetSlot(PacketSendEvent event, UUID uuid, boolean fixArabic, boolean mobileUi) {
        boolean glassReady = plugin.isGuiGlassSwapReady();
        boolean tooltipsEnabled = plugin.isItemTooltips();
        boolean booksEnabled = plugin.isWrittenBooks();
        if (!glassReady && !tooltipsEnabled && !booksEnabled) {
            return;
        }
        WrapperPlayServerSetSlot wrapper = new WrapperPlayServerSetSlot(event);
        ItemStack item = wrapper.getItem();
        if (item == null || item.isEmpty()) {
            return;
        }

        int windowId = wrapper.getWindowId();
        int slot = wrapper.getSlot();
        boolean isTopSlot = false;
        if (windowId > 0) {
            OpenWindowState state = playerOpenWindow.get(uuid);
            if (state != null && state.windowId() == windowId && state.topSlots() > 0) {
                isTopSlot = slot >= 0 && slot < state.topSlots();
            } else {
                isTopSlot = true;
            }
        }

        boolean isCreative = creativePlayers.contains(uuid);
        boolean modified = false;
        ItemStack current = item;

        if (glassReady) {
            if (isTopSlot) {
                ItemStack flat = FlatGlassPaneMapper.rewriteForGuiIfEligible(current);
                if (flat != null) {
                    current = flat;
                    modified = true;
                }
            } else if (FlatGlassPaneMapper.applyFlatModelIfEligible(current)) {
                modified = true;
            }
        }

        if ((tooltipsEnabled || booksEnabled) && (isTopSlot || !isCreative)) {
            if (transformItemComponents(current, tooltipsEnabled, booksEnabled, fixArabic, mobileUi)) {
                modified = true;
            }
        }

        if (modified) {
            wrapper.setItem(current);
            event.markForReEncode(true);
        }
    }

    private void handleSingleInventoryItem(PacketSendEvent event, UUID uuid, boolean fixArabic, boolean mobileUi, boolean isCursor) {
        boolean glassReady = plugin.isGuiGlassSwapReady();
        boolean tooltipsEnabled = plugin.isItemTooltips();
        boolean booksEnabled = plugin.isWrittenBooks();
        if (!glassReady && !tooltipsEnabled && !booksEnabled) {
            return;
        }
        boolean isCreative = creativePlayers.contains(uuid);
        if (isCursor) {
            WrapperPlayServerSetCursorItem wrapper = new WrapperPlayServerSetCursorItem(event);
            ItemStack stack = wrapper.getStack();
            if (stack == null || stack.isEmpty()) {
                return;
            }
            boolean modified = false;
            if (glassReady && FlatGlassPaneMapper.applyFlatModelIfEligible(stack)) {
                modified = true;
            }
            if ((tooltipsEnabled || booksEnabled) && !isCreative
                    && transformItemComponents(stack, tooltipsEnabled, booksEnabled, fixArabic, mobileUi)) {
                modified = true;
            }
            if (modified) {
                wrapper.setStack(stack);
                event.markForReEncode(true);
            }
        } else {
            WrapperPlayServerSetPlayerInventory wrapper = new WrapperPlayServerSetPlayerInventory(event);
            ItemStack stack = wrapper.getStack();
            if (stack == null || stack.isEmpty()) {
                return;
            }
            boolean modified = false;
            if (glassReady && FlatGlassPaneMapper.applyFlatModelIfEligible(stack)) {
                modified = true;
            }
            if ((tooltipsEnabled || booksEnabled) && !isCreative
                    && transformItemComponents(stack, tooltipsEnabled, booksEnabled, fixArabic, mobileUi)) {
                modified = true;
            }
            if (modified) {
                wrapper.setStack(stack);
                event.markForReEncode(true);
            }
        }
    }

    private boolean transformItemComponents(ItemStack stack, boolean doTooltips, boolean doBooks, boolean fixArabic, boolean mobileUi) {
        return transformItemComponents(stack, doTooltips, doBooks, fixArabic, mobileUi, 0, false);
    }

    private boolean transformItemComponents(
            ItemStack stack, boolean doTooltips, boolean doBooks, boolean fixArabic, boolean mobileUi, int depth
    ) {
        return transformItemComponents(stack, doTooltips, doBooks, fixArabic, mobileUi, depth, false);
    }

    private boolean transformItemComponents(
            ItemStack stack, boolean doTooltips, boolean doBooks, boolean fixArabic, boolean mobileUi, int depth, boolean allow24BitTooltip
    ) {
        if (stack == null || stack.isEmpty() || !stack.hasComponentPatches() || depth > 3) {
            return false;
        }
        PatchableComponentMap components = stack.getComponents();
        if (components == null) {
            return false;
        }
        Map<ComponentType<?>, Optional<?>> patches = components.getPatches();
        if (patches == null || patches.isEmpty()) {
            return false;
        }

        boolean modified = false;

        if (doTooltips) {
            Component rawNameForAudit = null;
            List<Component> rawLoreForAudit = null;

            Optional<?> customNameOpt = patches.get(ComponentTypes.CUSTOM_NAME);
            Optional<?> itemNameOpt = patches.get(ComponentTypes.ITEM_NAME);
            Optional<?> loreOpt = patches.get(ComponentTypes.LORE);

            Component origNameComp = (customNameOpt != null && customNameOpt.isPresent() && customNameOpt.get() instanceof Component c) ? c : null;
            Component origItemNameComp = (itemNameOpt != null && itemNameOpt.isPresent() && itemNameOpt.get() instanceof Component c) ? c : null;
            List<Component> origLoreLines = (loreOpt != null && loreOpt.isPresent() && loreOpt.get() instanceof ItemLore il) ? il.getLines() : null;

            rawNameForAudit = origNameComp != null ? origNameComp : origItemNameComp;
            rawLoreForAudit = origLoreLines;

            boolean used24BitTooltip = false;

            if (!used24BitTooltip) {
                if (origNameComp != null) {
                    Component updated = processTooltipComponent(origNameComp, fixArabic, mobileUi);
                    if (updated != origNameComp) {
                        stack.setComponent(ComponentTypes.CUSTOM_NAME, updated);
                        modified = true;
                    }
                }

                if (origItemNameComp != null) {
                    Component updated = processTooltipComponent(origItemNameComp, fixArabic, mobileUi);
                    if (updated != origItemNameComp) {
                        stack.setComponent(ComponentTypes.ITEM_NAME, updated);
                        modified = true;
                    }
                }

                if (origLoreLines != null && !origLoreLines.isEmpty()) {
                    List<Component> newLines = null;
                    for (int i = 0; i < origLoreLines.size(); i++) {
                        Component origLine = origLoreLines.get(i);
                        Component updatedLine = processTooltipComponent(origLine, fixArabic, mobileUi);
                        if (updatedLine != origLine) {
                            if (newLines == null) {
                                newLines = new ArrayList<>(origLoreLines);
                            }
                            newLines.set(i, updatedLine);
                        }
                    }
                    if (newLines != null) {
                        stack.setComponent(ComponentTypes.LORE, new ItemLore(newLines));
                        modified = true;
                    }
                }
            }

            if (rawNameForAudit != null || rawLoreForAudit != null) {
                String itemLabel = rawNameForAudit != null ? plainPreview(rawNameForAudit, 36) : "Item";
                if (!itemLabel.isEmpty()) {
                    captureGuiOrLoreColors(itemLabel, false, used24BitTooltip, rawNameForAudit, rawLoreForAudit);
                }
            }

            // Recursively transform nested Shulker Box / Container preview items & Bundle contents in custom GUIs
            Optional<?> containerOpt = patches.get(ComponentTypes.CONTAINER);
            if (containerOpt != null && containerOpt.isPresent() && containerOpt.get() instanceof ItemContainerContents container) {
                List<ItemStack> subItems = container.getItems();
                if (subItems != null && !subItems.isEmpty()) {
                    List<ItemStack> newSub = null;
                    for (int i = 0; i < subItems.size(); i++) {
                        ItemStack sub = subItems.get(i);
                        if (sub != null && !sub.isEmpty()
                                && transformItemComponents(sub, doTooltips, doBooks, fixArabic, mobileUi, depth + 1)) {
                            if (newSub == null) {
                                newSub = new ArrayList<>(subItems);
                            }
                            newSub.set(i, sub);
                        }
                    }
                    if (newSub != null) {
                        stack.setComponent(ComponentTypes.CONTAINER, new ItemContainerContents(newSub));
                        modified = true;
                    }
                }
            }

            Optional<?> bundleOpt = patches.get(ComponentTypes.BUNDLE_CONTENTS);
            if (bundleOpt != null && bundleOpt.isPresent() && bundleOpt.get() instanceof BundleContents bundle) {
                List<ItemStack> subItems = bundle.getItems();
                if (subItems != null && !subItems.isEmpty()) {
                    List<ItemStack> newSub = null;
                    for (int i = 0; i < subItems.size(); i++) {
                        ItemStack sub = subItems.get(i);
                        if (sub != null && !sub.isEmpty()
                                && transformItemComponents(sub, doTooltips, doBooks, fixArabic, mobileUi, depth + 1)) {
                            if (newSub == null) {
                                newSub = new ArrayList<>(subItems);
                            }
                            newSub.set(i, sub);
                        }
                    }
                    if (newSub != null) {
                        stack.setComponent(ComponentTypes.BUNDLE_CONTENTS, new BundleContents(newSub));
                        modified = true;
                    }
                }
            }
        }

        if (doBooks) {
            Optional<?> bookOpt = patches.get(ComponentTypes.WRITTEN_BOOK_CONTENT);
            if (bookOpt != null && bookOpt.isPresent() && bookOpt.get() instanceof WrittenBookContent book) {
                List<Filterable<Component>> pages = book.getPages();
                if (pages != null && !pages.isEmpty()) {
                    List<Filterable<Component>> newPages = null;
                    for (int i = 0; i < pages.size(); i++) {
                        Filterable<Component> page = pages.get(i);
                        if (page == null) {
                            continue;
                        }
                        Component origRaw = page.getRaw();
                        Component newRaw = origRaw != null ? processRootComponent(origRaw, false, fixArabic, mobileUi) : null;
                        Component origFiltered = page.getFiltered();
                        Component newFiltered = origFiltered != null ? processRootComponent(origFiltered, false, fixArabic, mobileUi) : null;
                        if (newRaw != origRaw || newFiltered != origFiltered) {
                            if (newPages == null) {
                                newPages = new ArrayList<>(pages);
                            }
                            newPages.set(i, new Filterable<>(newRaw, newFiltered));
                        }
                    }
                    if (newPages != null) {
                        WrittenBookContent updatedBook = new WrittenBookContent(
                                book.getTitle(), book.getAuthor(), book.getGeneration(), newPages, book.isResolved()
                        );
                        stack.setComponent(ComponentTypes.WRITTEN_BOOK_CONTENT, updatedBook);
                        modified = true;
                    }
                }
            }
        }

        return modified;
    }

    /**
     * Separates Scoreboard sidebar teams (which need dual-layer JSON UI shadow markers & '$' alignment)
     * from Player Nametag teams (which render as 3D overhead tags and must NOT receive \u200C markers).
     */
    private void handleTeamsPacket(PacketSendEvent event, UUID uuid, boolean fixArabic, boolean mobileUi) {
        WrapperPlayServerTeams wrapper = new WrapperPlayServerTeams(event);
        String teamName = wrapper.getTeamName();
        WrapperPlayServerTeams.TeamMode mode = wrapper.getTeamMode();

        Set<String> sbTeams = playerScoreboardTeams.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
        if (mode == WrapperPlayServerTeams.TeamMode.REMOVE) {
            if (teamName != null) {
                sbTeams.remove(teamName);
            }
            tabListManager.onTeamsPacket(uuid, wrapper);
            return;
        }

        boolean isScoreboardTeam = teamName != null && (sbTeams.contains(teamName) || isScoreboardTeamName(teamName));
        if (!isScoreboardTeam && (mode == WrapperPlayServerTeams.TeamMode.CREATE
                || mode == WrapperPlayServerTeams.TeamMode.ADD_ENTITIES)) {
            Collection<String> players = wrapper.getPlayers();
            Set<String> knownEntries = playerScoreboardEntries.get(uuid);
            if (players != null) {
                for (String member : players) {
                    if (member != null && (member.indexOf('\u00A7') >= 0
                            || (knownEntries != null && knownEntries.contains(member)))) {
                        isScoreboardTeam = true;
                        break;
                    }
                }
            }
        }

        Optional<WrapperPlayServerTeams.ScoreBoardTeamInfo> optInfo = wrapper.getTeamInfo();
        if (optInfo.isEmpty()) {
            if (isScoreboardTeam && teamName != null && sbTeams.size() < 256) {
                sbTeams.add(teamName);
            }
            tabListManager.onTeamsPacket(uuid, wrapper);
            return;
        }

        WrapperPlayServerTeams.ScoreBoardTeamInfo info = optInfo.get();
        if (!isScoreboardTeam) {
            // If prefix or suffix explicitly carries Adventure ShadowColor (e.g. TAB <SHADOW:#000000FF>),
            // treat as scoreboard line so ui/scoreboards.json renders the exact 2D drop shadow
            int pScan = scanComponent(info.getPrefix(), null, true);
            int sScan = scanComponent(info.getSuffix(), null, true);
            if (((pScan | sScan) & (SCAN_SHADOW_BLACK | SCAN_SHADOW_TINTED | SCAN_SHADOW_NONE)) != 0) {
                isScoreboardTeam = true;
            }
        }
        if (isScoreboardTeam && teamName != null && sbTeams.size() < 256) {
            sbTeams.add(teamName);
        }

        boolean modified = false;
        Component origName = info.getDisplayName();
        Component newName = isScoreboardTeam
                ? processScoreboardComponent(origName, fixArabic, mobileUi)
                : processWorldTextComponent(origName, fixArabic);
        if (newName != origName) {
            info.setDisplayName(newName);
            modified = true;
        }

        Component origPrefix = info.getPrefix();
        Component newPrefix = isScoreboardTeam
                ? processScoreboardComponent(origPrefix, fixArabic, mobileUi)
                : processWorldTextComponent(origPrefix, fixArabic);
        if (newPrefix != origPrefix) {
            info.setPrefix(newPrefix);
            modified = true;
        }

        Component origSuffix = info.getSuffix();
        boolean prefixIsBar = isScoreboardTeam && isPlainScoreboardBarPrefix(origPrefix);
        Component newSuffix = isScoreboardTeam
                ? processScoreboardComponent(origSuffix, fixArabic, mobileUi, prefixIsBar)
                : processWorldTextComponent(origSuffix, fixArabic);
        if (newSuffix != origSuffix) {
            info.setSuffix(newSuffix);
            modified = true;
        }

        if (modified) {
            event.markForReEncode(true);
        }
        tabListManager.onTeamsPacket(uuid, wrapper);
    }

    private static boolean isScoreboardTeamName(String teamName) {
        String lower = teamName.toLowerCase(Locale.ROOT);
        return lower.startsWith("tab-sb")
                || lower.startsWith("sb_")
                || lower.startsWith("sb-")
                || lower.startsWith("score")
                || lower.startsWith("board_")
                || lower.startsWith("line_");
    }

    private void handleMerchantOffers(PacketSendEvent event, boolean fixArabic, boolean mobileUi) {
        try {
            WrapperPlayServerMerchantOffers wrapper = new WrapperPlayServerMerchantOffers(event);
            List<MerchantOffer> offers = wrapper.getMerchantOffers();
            if (offers == null || offers.isEmpty()) {
                return;
            }
            boolean doTooltips = plugin.isItemTooltips();
            boolean doBooks = plugin.isWrittenBooks();
            boolean modified = false;
            for (MerchantOffer offer : offers) {
                if (offer == null) continue;
                ItemStack first = offer.getFirstInputItem();
                if (first != null && transformItemComponents(first, doTooltips, doBooks, fixArabic, mobileUi)) {
                    modified = true;
                }
                ItemStack second = offer.getSecondInputItem();
                if (second != null && transformItemComponents(second, doTooltips, doBooks, fixArabic, mobileUi)) {
                    modified = true;
                }
                ItemStack output = offer.getOutputItem();
                if (output != null && transformItemComponents(output, doTooltips, doBooks, fixArabic, mobileUi)) {
                    modified = true;
                }
            }
            if (modified) {
                event.markForReEncode(true);
            }
        } catch (Throwable ignored) {
            // Never disrupt merchant UI from malformed third-party trade packets
        }
    }

    private void handleEntityEquipment(PacketSendEvent event, boolean fixArabic, boolean mobileUi) {
        try {
            WrapperPlayServerEntityEquipment wrapper = new WrapperPlayServerEntityEquipment(event);
            List<Equipment> list = wrapper.getEquipment();
            if (list == null || list.isEmpty()) {
                return;
            }
            boolean glassReady = plugin.isGuiGlassSwapReady();
            boolean doTooltips = plugin.isItemTooltips();
            boolean doBooks = plugin.isWrittenBooks();
            boolean modified = false;
            for (Equipment eq : list) {
                if (eq == null) continue;
                ItemStack stack = eq.getItem();
                if (stack == null || stack.isEmpty()) continue;
                if (glassReady && FlatGlassPaneMapper.applyFlatModelIfEligible(stack)) {
                    modified = true;
                }
                if ((doTooltips || doBooks) && transformItemComponents(stack, doTooltips, doBooks, fixArabic, mobileUi)) {
                    modified = true;
                }
            }
            if (modified) {
                event.markForReEncode(true);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Transforms Paper 1.21.6+ / 26.3 Native Dialogs ({@code SHOW_DIALOG}) across Play and Configuration phases
     * so custom plugin dialog GUIs (Notice, Confirmation, MultiAction, DialogList, ServerLinks, Item bodies,
     * Input controls, and ActionButtons) render full Java RGB, bold, Mojang emojis, and Arabic shaping on Bedrock.
     */
    private void handleShowDialog(PacketSendEvent event, boolean fixArabic, boolean mobileUi, boolean configPhase) {
        try {
            if (configPhase) {
                WrapperConfigServerShowDialog wrapper = new WrapperConfigServerShowDialog(event);
                Dialog orig = wrapper.getDialog();
                Dialog updated = transformDialog(orig, fixArabic, mobileUi);
                if (updated != orig && updated != null) {
                    wrapper.setDialog(updated);
                    event.markForReEncode(true);
                }
            } else {
                WrapperPlayServerShowDialog wrapper = new WrapperPlayServerShowDialog(event);
                Dialog orig = wrapper.getDialog();
                Dialog updated = transformDialog(orig, fixArabic, mobileUi);
                if (updated != orig && updated != null) {
                    wrapper.setDialog(updated);
                    event.markForReEncode(true);
                }
            }
        } catch (Throwable ignored) {
            // Never disrupt custom dialogs on unexpected third-party dialog subtypes
        }
    }

    private Dialog transformDialog(Dialog dialog, boolean fixArabic, boolean mobileUi) {
        if (dialog == null) {
            return null;
        }
        if (dialog instanceof NoticeDialog nd) {
            CommonDialogData origCommon = nd.getCommon();
            CommonDialogData newCommon = transformCommonDialogData(origCommon, fixArabic, mobileUi);
            ActionButton origAction = nd.getAction();
            ActionButton newAction = transformActionButton(origAction, fixArabic, mobileUi);
            if (newCommon != origCommon || newAction != origAction) {
                return new NoticeDialog(nd.getRegistryData(), newCommon, newAction);
            }
            return dialog;
        }
        if (dialog instanceof ConfirmationDialog cd) {
            CommonDialogData origCommon = cd.getCommon();
            CommonDialogData newCommon = transformCommonDialogData(origCommon, fixArabic, mobileUi);
            ActionButton origYes = cd.getYesButton();
            ActionButton newYes = transformActionButton(origYes, fixArabic, mobileUi);
            ActionButton origNo = cd.getNoButton();
            ActionButton newNo = transformActionButton(origNo, fixArabic, mobileUi);
            if (newCommon != origCommon || newYes != origYes || newNo != origNo) {
                return new ConfirmationDialog(cd.getRegistryData(), newCommon, newYes, newNo);
            }
            return dialog;
        }
        if (dialog instanceof MultiActionDialog mad) {
            CommonDialogData origCommon = mad.getCommon();
            CommonDialogData newCommon = transformCommonDialogData(origCommon, fixArabic, mobileUi);
            List<ActionButton> origActions = mad.getActions();
            List<ActionButton> newActions = origActions;
            if (origActions != null && !origActions.isEmpty()) {
                for (int i = 0; i < origActions.size(); i++) {
                    ActionButton b = origActions.get(i);
                    ActionButton nb = transformActionButton(b, fixArabic, mobileUi);
                    if (nb != b) {
                        if (newActions == origActions) {
                            newActions = new ArrayList<>(origActions);
                        }
                        newActions.set(i, nb);
                    }
                }
            }
            ActionButton origExit = mad.getExitAction();
            ActionButton newExit = transformActionButton(origExit, fixArabic, mobileUi);
            if (newCommon != origCommon || newActions != origActions || newExit != origExit) {
                return new MultiActionDialog(mad.getRegistryData(), newCommon, newActions, newExit, mad.getColumns());
            }
            return dialog;
        }
        if (dialog instanceof DialogListDialog dld) {
            CommonDialogData origCommon = dld.getCommon();
            CommonDialogData newCommon = transformCommonDialogData(origCommon, fixArabic, mobileUi);
            ActionButton origExit = dld.getExitAction();
            ActionButton newExit = transformActionButton(origExit, fixArabic, mobileUi);
            if (newCommon != origCommon || newExit != origExit) {
                return new DialogListDialog(
                        dld.getRegistryData(), newCommon, dld.getDialogs(), newExit, dld.getColumns(), dld.getButtonWidth()
                );
            }
            return dialog;
        }
        if (dialog instanceof ServerLinksDialog sld) {
            CommonDialogData origCommon = sld.getCommon();
            CommonDialogData newCommon = transformCommonDialogData(origCommon, fixArabic, mobileUi);
            ActionButton origExit = sld.getExitAction();
            ActionButton newExit = transformActionButton(origExit, fixArabic, mobileUi);
            if (newCommon != origCommon || newExit != origExit) {
                return new ServerLinksDialog(
                        sld.getRegistryData(), newCommon, newExit, sld.getColumns(), sld.getButtonWidth()
                );
            }
            return dialog;
        }
        return dialog;
    }

    private CommonDialogData transformCommonDialogData(CommonDialogData data, boolean fixArabic, boolean mobileUi) {
        if (data == null) {
            return null;
        }
        boolean changed = false;
        Component origTitle = data.getTitle();
        Component newTitle = origTitle != null ? processRootComponent(origTitle, false, fixArabic, mobileUi) : null;
        if (newTitle != origTitle) changed = true;

        Component origExt = data.getExternalTitle();
        Component newExt = origExt != null ? processRootComponent(origExt, false, fixArabic, mobileUi) : null;
        if (newExt != origExt) changed = true;

        List<DialogBody> origBodies = data.getBody();
        List<DialogBody> newBodies = origBodies;
        if (origBodies != null && !origBodies.isEmpty()) {
            for (int i = 0; i < origBodies.size(); i++) {
                DialogBody body = origBodies.get(i);
                DialogBody nb = transformDialogBody(body, fixArabic, mobileUi);
                if (nb != body) {
                    if (newBodies == origBodies) newBodies = new ArrayList<>(origBodies);
                    newBodies.set(i, nb);
                    changed = true;
                }
            }
        }

        List<Input> origInputs = data.getInputs();
        List<Input> newInputs = origInputs;
        if (origInputs != null && !origInputs.isEmpty()) {
            for (int i = 0; i < origInputs.size(); i++) {
                Input inp = origInputs.get(i);
                Input ni = transformDialogInput(inp, fixArabic, mobileUi);
                if (ni != inp) {
                    if (newInputs == origInputs) newInputs = new ArrayList<>(origInputs);
                    newInputs.set(i, ni);
                    changed = true;
                }
            }
        }

        if (!changed) {
            return data;
        }
        return new CommonDialogData(
                newTitle, newExt, data.isCanCloseWithEscape(), data.isPause(),
                data.getAfterAction(), newBodies, newInputs
        );
    }

    private DialogBody transformDialogBody(DialogBody body, boolean fixArabic, boolean mobileUi) {
        if (body instanceof PlainMessageDialogBody pmdb) {
            PlainMessage origMsg = pmdb.getMessage();
            PlainMessage newMsg = transformPlainMessage(origMsg, fixArabic, mobileUi);
            return newMsg != origMsg ? new PlainMessageDialogBody(newMsg) : body;
        }
        if (body instanceof ItemDialogBody idb) {
            PlainMessage origDesc = idb.getDescription();
            PlainMessage newDesc = transformPlainMessage(origDesc, fixArabic, mobileUi);
            ItemStack origItem = idb.getItem();
            ItemStack workItem = origItem;
            boolean itemChanged = false;
            if (workItem != null && !workItem.isEmpty()) {
                workItem = workItem.copy();
                if (plugin.isGuiGlassSwapReady()) {
                    ItemStack flat = FlatGlassPaneMapper.rewriteForGuiIfEligible(workItem);
                    if (flat != null) {
                        workItem = flat;
                        itemChanged = true;
                    }
                }
                if ((plugin.isItemTooltips() || plugin.isWrittenBooks())
                        && transformItemComponents(workItem, plugin.isItemTooltips(), plugin.isWrittenBooks(), fixArabic, mobileUi)) {
                    itemChanged = true;
                }
            }
            if (newDesc != origDesc || itemChanged) {
                return new ItemDialogBody(
                        itemChanged ? workItem : origItem,
                        newDesc,
                        idb.isShowDecorations(),
                        idb.isShowTooltip(),
                        idb.getWidth(),
                        idb.getHeight()
                );
            }
        }
        return body;
    }

    private PlainMessage transformPlainMessage(PlainMessage msg, boolean fixArabic, boolean mobileUi) {
        if (msg == null || msg.getContents() == null) {
            return msg;
        }
        Component orig = msg.getContents();
        Component updated = processRootComponent(orig, false, fixArabic, mobileUi);
        return updated != orig ? new PlainMessage(updated, msg.getWidth()) : msg;
    }

    private ActionButton transformActionButton(ActionButton btn, boolean fixArabic, boolean mobileUi) {
        if (btn == null || btn.getButton() == null) {
            return btn;
        }
        CommonButtonData cbd = btn.getButton();
        Component origLabel = cbd.getLabel();
        Component newLabel = origLabel != null ? processRootComponent(origLabel, false, fixArabic, mobileUi) : null;
        Component origTip = cbd.getTooltip();
        Component newTip = origTip != null ? processTooltipComponent(origTip, fixArabic, mobileUi) : null;
        if (newLabel != origLabel || newTip != origTip) {
            return new ActionButton(new CommonButtonData(newLabel, newTip, cbd.getWidth()), btn.getAction());
        }
        return btn;
    }

    private Input transformDialogInput(Input input, boolean fixArabic, boolean mobileUi) {
        if (input == null || input.getControl() == null) {
            return input;
        }
        InputControl ctrl = input.getControl();
        InputControl newCtrl = ctrl;
        if (ctrl instanceof TextInputControl tic) {
            Component orig = tic.getLabel();
            Component updated = orig != null ? processRootComponent(orig, false, fixArabic, mobileUi) : null;
            if (updated != orig) {
                newCtrl = new TextInputControl(
                        tic.getWidth(), updated, tic.isLabelVisible(), tic.getInitial(), tic.getMaxLength(), tic.getMultiline()
                );
            }
        } else if (ctrl instanceof BooleanInputControl bic) {
            Component orig = bic.getLabel();
            Component updated = orig != null ? processRootComponent(orig, false, fixArabic, mobileUi) : null;
            if (updated != orig) {
                newCtrl = new BooleanInputControl(updated, bic.isInitial(), bic.getOnTrue(), bic.getOnFalse());
            }
        } else if (ctrl instanceof NumberRangeInputControl nric) {
            Component orig = nric.getLabel();
            Component updated = orig != null ? processRootComponent(orig, false, fixArabic, mobileUi) : null;
            if (updated != orig) {
                newCtrl = new NumberRangeInputControl(nric.getWidth(), updated, nric.getLabelFormat(), nric.getRangeInfo());
            }
        } else if (ctrl instanceof SingleOptionInputControl soic) {
            Component origLabel = soic.getLabel();
            Component newLabel = origLabel != null ? processRootComponent(origLabel, false, fixArabic, mobileUi) : null;
            List<SingleOptionInputControl.Entry> origOpts = soic.getOptions();
            List<SingleOptionInputControl.Entry> newOpts = origOpts;
            if (origOpts != null && !origOpts.isEmpty()) {
                for (int i = 0; i < origOpts.size(); i++) {
                    SingleOptionInputControl.Entry e = origOpts.get(i);
                    Component origDisp = e.getDisplay();
                    Component newDisp = origDisp != null ? processRootComponent(origDisp, false, fixArabic, mobileUi) : null;
                    if (newDisp != origDisp) {
                        if (newOpts == origOpts) newOpts = new ArrayList<>(origOpts);
                        newOpts.set(i, new SingleOptionInputControl.Entry(e.getId(), newDisp, e.isInitial()));
                    }
                }
            }
            if (newLabel != origLabel || newOpts != origOpts) {
                newCtrl = new SingleOptionInputControl(soic.getWidth(), newOpts, newLabel, soic.isLabelVisible());
            }
        }
        return newCtrl != ctrl ? new Input(input.getKey(), newCtrl) : input;
    }

    private void handleChunkDataSigns(PacketSendEvent event, boolean fixArabic) {
        if (!chunkBufferMightContainSign(event)) {
            return;
        }
        try {
            WrapperPlayServerChunkData wrapper = new WrapperPlayServerChunkData(event);
            Column column = wrapper.getColumn();
            if (column == null) {
                return;
            }
            TileEntity[] tileEntities = column.getTileEntities();
            if (tileEntities == null || tileEntities.length == 0) {
                return;
            }
            int signId = BlockEntityTypes.SIGN.getId(wrapper.getServerVersion().toClientVersion());
            int hangingSignId = BlockEntityTypes.HANGING_SIGN.getId(wrapper.getServerVersion().toClientVersion());
            AdventureSerializer serializer = null;
            boolean modified = false;
            for (TileEntity te : tileEntities) {
                if (te == null) continue;
                int typeId = te.getType();
                if (typeId != signId && typeId != hangingSignId) {
                    continue;
                }
                NBTCompound nbt = te.getNBT();
                if (nbt == null) continue;
                if (serializer == null) {
                    serializer = AdventureSerializer.serializer(wrapper);
                }
                boolean teMod = false;
                if (transformSignSide(nbt.getCompoundTagOrNull("front_text"), serializer, wrapper, fixArabic)) {
                    teMod = true;
                }
                if (transformSignSide(nbt.getCompoundTagOrNull("back_text"), serializer, wrapper, fixArabic)) {
                    teMod = true;
                }
                if (teMod) {
                    modified = true;
                }
            }
            if (modified) {
                event.markForReEncode(true);
            }
        } catch (Throwable ignored) {
            // Never disrupt chunk loading on malformed sign NBT
        }
    }

    private void handleBlockEntityData(PacketSendEvent event, boolean fixArabic) {
        try {
            WrapperPlayServerBlockEntityData wrapper = new WrapperPlayServerBlockEntityData(event);
            BlockEntityType type = wrapper.getBlockEntityType();
            if (type != BlockEntityTypes.SIGN && type != BlockEntityTypes.HANGING_SIGN) {
                return;
            }
            NBTCompound nbt = wrapper.getNBT();
            if (nbt == null) {
                return;
            }
            AdventureSerializer serializer = AdventureSerializer.serializer(wrapper);
            boolean modified = false;
            if (transformSignSide(nbt.getCompoundTagOrNull("front_text"), serializer, wrapper, fixArabic)) {
                modified = true;
            }
            if (transformSignSide(nbt.getCompoundTagOrNull("back_text"), serializer, wrapper, fixArabic)) {
                modified = true;
            }
            if (modified) {
                wrapper.setNBT(nbt);
                event.markForReEncode(true);
            }
        } catch (Throwable ignored) {
            // Never disrupt block entity updates from malformed third-party sign NBT
        }
    }

    @SuppressWarnings("unchecked")
    private boolean transformSignSide(
            NBTCompound side, AdventureSerializer serializer, PacketWrapper<?> wrapper, boolean fixArabic
    ) {
        if (side == null) {
            return false;
        }
        NBT rawMessages = side.getTagOrNull("messages");
        if (!(rawMessages instanceof NBTList<?> list)) {
            return false;
        }
        List<NBT> tags = (List<NBT>) list.getTags();
        if (tags == null || tags.isEmpty()) {
            return false;
        }
        boolean modified = false;
        for (int i = 0; i < tags.size(); i++) {
            NBT entry = tags.get(i);
            if (entry instanceof NBTString nbtStr) {
                String val = nbtStr.getValue();
                if (val == null || val.isEmpty() || "\"\"".equals(val) || "{\"text\":\"\"}".equals(val)) {
                    continue;
                }
                Component parsed = parseSignString(val, serializer);
                if (parsed == null) {
                    continue;
                }
                Component updated = processWorldTextComponent(parsed, fixArabic);
                if (updated != parsed) {
                    boolean wasJson = val.startsWith("{") || val.startsWith("[") || val.startsWith("\"");
                    String out = wasJson ? serializer.asJson(updated) : serializer.asLegacy(updated);
                    ((NBTList<NBT>) list).setTag(i, new NBTString(out));
                    modified = true;
                }
            } else if (entry instanceof NBTCompound) {
                Component parsed = serializer.fromNbtTag(entry, wrapper);
                if (parsed == null) {
                    continue;
                }
                Component updated = processWorldTextComponent(parsed, fixArabic);
                if (updated != parsed) {
                    NBT encoded = serializer.asNbtTag(updated, wrapper);
                    if (encoded != null) {
                        ((NBTList<NBT>) list).setTag(i, encoded);
                        modified = true;
                    }
                }
            }
        }
        return modified;
    }

    private static Component parseSignString(String val, AdventureSerializer serializer) {
        try {
            if (val.startsWith("{") || val.startsWith("[") || val.startsWith("\"")) {
                return serializer.fromJson(val);
            }
            return serializer.fromLegacy(val);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Transforms 3D-world text without baked shadows (player overhead nametags, signs):
     * uses 1.0x world RGB matching (uiMode = false), bold Unicode fix, emojis, Arabic RTL, and no \u200C markers.
     */
    private Component processWorldTextComponent(Component root, boolean fixArabic) {
        if (root == null) {
            return null;
        }
        int scan = scanComponent(root, null, false);
        boolean applyBoldFix = plugin.isBoldUnicodeFix() && ((scan & SCAN_NON_ASCII_OR_RGB) != 0);
        return transformComponent(
                root, false, applyBoldFix, false, false,
                HologramShadowMapper.ShadowMode.NONE, EmojiPuaMapper.EmojiShadowMode.NONE, false, null, fixArabic, false, false, false, false
        );
    }

    private static int estimateTopContainerSlots(int menuType) {
        return switch (menuType) {
            case 0 -> 9;   // generic_9x1
            case 1 -> 18;  // generic_9x2
            case 2 -> 27;  // generic_9x3
            case 3 -> 36;  // generic_9x4
            case 4 -> 45;  // generic_9x5
            case 5 -> 54;  // generic_9x6
            case 6 -> 9;   // generic_3x3 (dispenser/dropper)
            case 7 -> 9;   // crafter_3x3
            case 8 -> 3;   // anvil
            case 9 -> 1;   // beacon
            case 10 -> 3;  // blast_furnace
            case 11 -> 5;  // brewing_stand
            case 12 -> 10; // crafting
            case 13 -> 2;  // enchantment
            case 14 -> 3;  // furnace
            case 15 -> 3;  // grindstone
            case 16 -> 5;  // hopper
            case 17 -> 1;  // lectern
            case 18 -> 4;  // loom
            case 19 -> 3;  // merchant
            case 20 -> 27; // shulker_box
            case 21 -> 4;  // smithing
            case 22 -> 3;  // smoker
            case 23 -> 3;  // cartography_table
            case 24 -> 2;  // stonecutter
            default -> -1; // refined immediately on WINDOW_ITEMS (items.size() - 36)
        };
    }

    private void handlePlayerInfoUpdate(PacketSendEvent event, UUID viewerUuid, boolean fixArabic, boolean mobileUi) {
        WrapperPlayServerPlayerInfoUpdate wrapper = new WrapperPlayServerPlayerInfoUpdate(event);
        EnumSet<WrapperPlayServerPlayerInfoUpdate.Action> actions = wrapper.getActions();
        List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> entries = wrapper.getEntries();
        if (actions == null || entries == null || entries.isEmpty()) {
            return;
        }
        if (actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME)
                || actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER)) {
            boolean modified = false;
            for (WrapperPlayServerPlayerInfoUpdate.PlayerInfo entry : entries) {
                Component origName = entry.getDisplayName();
                if (origName != null) {
                    Component updated = processTabRowComponent(origName, fixArabic, mobileUi);
                    if (updated != origName) {
                        entry.setDisplayName(updated);
                        modified = true;
                    }
                }
            }
            if (modified) {
                event.markForReEncode(true);
            }
        }
        tabListManager.onPlayerInfoUpdate(viewerUuid, wrapper);
    }

    private void handleSignedChatMessage(PacketSendEvent event, boolean fixArabic, boolean mobileUi) {
        WrapperPlayServerChatMessage wrapper = new WrapperPlayServerChatMessage(event);
        ChatMessage msg = wrapper.getMessage();
        if (msg == null) {
            return;
        }
        boolean modified = false;
        if (msg instanceof ChatMessage_v1_19_3 modern) {
            Optional<Component> unsignedOpt = modern.getUnsignedChatContent();
            if (unsignedOpt != null && unsignedOpt.isPresent()) {
                Component orig = unsignedOpt.get();
                Component updated = processUi24BitChatOrActionBar(orig, fixArabic, mobileUi, true, "CHAT-24BIT");
                if (updated != orig) {
                    modern.setUnsignedChatContent(updated);
                    modified = true;
                }
            } else {
                String plain = modern.getPlainContent();
                if (plain != null && !plain.isEmpty()) {
                    Component plainComp = Component.text(plain);
                    Component updated = processRootComponent(plainComp, true, fixArabic, mobileUi, true);
                    if (updated != plainComp) {
                        modern.setUnsignedChatContent(updated);
                        modified = true;
                    }
                }
            }
            if (transformChatTypeBound(modern.getChatFormatting(), fixArabic, mobileUi)) {
                modified = true;
            }
        } else {
            Component orig = msg.getChatContent();
            if (orig != null) {
                Component updated = processRootComponent(orig, true, fixArabic, mobileUi, true);
                if (updated != orig) {
                    msg.setChatContent(updated);
                    modified = true;
                }
            }
        }
        if (modified) {
            event.markForReEncode(true);
        }
    }

    private boolean transformChatTypeBound(ChatType.Bound bound, boolean fixArabic, boolean mobileUi) {
        if (bound == null) {
            return false;
        }
        boolean modified = false;
        Component origName = bound.getName();
        if (origName != null) {
            Component updatedName = processRootComponent(origName, true, fixArabic, mobileUi);
            if (updatedName != origName) {
                bound.setName(updatedName);
                modified = true;
            }
        }
        Component origTarget = bound.getTargetName();
        if (origTarget != null) {
            Component updatedTarget = processRootComponent(origTarget, true, fixArabic, mobileUi);
            if (updatedTarget != origTarget) {
                bound.setTargetName(updatedTarget);
                modified = true;
            }
        }
        return modified;
    }

    @SuppressWarnings("unchecked")
    private void handleEntityMetadata(PacketSendEvent event, UUID playerUuid, boolean fixArabic) {
        WrapperPlayServerEntityMetadata wrapper = new WrapperPlayServerEntityMetadata(event);
        int entityId = wrapper.getEntityId();
        List<EntityData<?>> metadata = wrapper.getEntityMetadata();
        if (metadata == null || metadata.isEmpty()) {
            return;
        }
        boolean modified = false;

        // Pass 1: track TextDisplay style flags (index 27, bit 0x01 = has_shadow) before transforming text.
        // Only record for entities that carry TextDisplay text (index 23) or are already tracked as TextDisplay
        // so unrelated mobs with a byte at index 27 don't pollute and evict real TextDisplay entries.
        if (plugin.isHologramShadows()) {
            boolean hasTextDisplayIndex = false;
            for (EntityData<?> data : metadata) {
                if (data.getIndex() == TEXT_DISPLAY_TEXT_INDEX && data.getType() == EntityDataTypes.ADV_COMPONENT) {
                    hasTextDisplayIndex = true;
                    break;
                }
            }
            ConcurrentHashMap<Integer, Boolean> existingMap = playerEntityShadow.get(playerUuid);
            boolean knownTextDisplay = hasTextDisplayIndex || (existingMap != null && existingMap.containsKey(entityId));
            if (knownTextDisplay) {
                for (EntityData<?> data : metadata) {
                    if (data.getIndex() == TEXT_DISPLAY_FLAGS_INDEX
                            && data.getType() == EntityDataTypes.BYTE
                            && data.getValue() instanceof Number flags) {
                        boolean hasShadow = (flags.byteValue() & 0x01) != 0;
                        ConcurrentHashMap<Integer, Boolean> map = playerEntityShadow.computeIfAbsent(
                                playerUuid, k -> new ConcurrentHashMap<>()
                        );
                        if (map.size() >= MAX_TRACKED_ENTITIES_PER_PLAYER) {
                            map.clear();
                        }
                        map.put(entityId, hasShadow);
                    }
                }
            }
        }

        boolean useDualBridge = plugin.isDualDebugShadowsEnabled() && geyserShadowBridge.isAvailable();
        boolean hookForBridge = !useDualBridge && plugin.isGeyserDebugBridgeNeeded() && geyserShadowBridge.isAvailable();
        boolean bakeTextDisplayShadow = plugin.isHologramShadows() && !useDualBridge;

        // Pass 2: transform entity text components using the entity's actual Java shadow state
        for (EntityData<?> data : metadata) {
            if (data.getType() == EntityDataTypes.ADV_COMPONENT && data.getValue() instanceof Component comp) {
                boolean isTextDisplay = (data.getIndex() == TEXT_DISPLAY_TEXT_INDEX);
                boolean entityHasShadow = false;
                if (plugin.isHologramShadows() && isTextDisplay) {
                    ConcurrentHashMap<Integer, Boolean> map = playerEntityShadow.get(playerUuid);
                    if (map != null) {
                        entityHasShadow = Boolean.TRUE.equals(map.get(entityId));
                    }
                }
                if (isTextDisplay) {
                    if (useDualBridge || hookForBridge) {
                        geyserShadowBridge.recordTextDisplayComponent(playerUuid, entityId, comp);
                    }
                }
                Component cleaned;
                if (isTextDisplay && (useDualBridge || hookForBridge)
                        && (isSingleColorPureAscii(comp) || GeyserDebugShadowBridge.isExact24BitMultiColorEligible(comp))) {
                    cleaned = comp;
                } else {
                    cleaned = processHologramComponent(
                            comp,
                            entityHasShadow,
                            isTextDisplay ? bakeTextDisplayShadow : plugin.isHologramShadows(),
                            fixArabic
                    );
                }
                if (plugin.isDebugHolograms() && isTextDisplay) {
                    plugin.getLogger().info("[HoloDebug] id=" + entityId + " shadow=" + entityHasShadow
                            + " dual=" + useDualBridge + " IN=" + comp + " | OUT=" + cleaned);
                }
                if (cleaned != comp) {
                    ((EntityData<Component>) data).setValue(cleaned);
                    modified = true;
                }
            } else if (data.getType() == EntityDataTypes.OPTIONAL_ADV_COMPONENT && data.getValue() instanceof Optional<?> opt) {
                if (opt.isPresent() && opt.get() instanceof Component comp) {
                    // Entity / ArmorStand custom names have no default shadow unless Adventure ShadowColor alpha > 0
                    Component cleaned = processHologramComponent(comp, false, plugin.isHologramShadows(), fixArabic);
                    if (cleaned != comp) {
                        ((EntityData<Optional<Component>>) data).setValue(Optional.of(cleaned));
                        modified = true;
                    }
                }
            }
        }

        if (plugin.isInvisibleItemFrames()) {
            ConcurrentHashMap<Integer, TrackedItemFrame> frameMap = playerItemFrames.get(playerUuid);
            if (frameMap != null) {
                TrackedItemFrame tracked = frameMap.get(entityId);
                if (tracked != null) {
                    Boolean nowInvisible = null;
                    List<EntityData<?>> mergedMetadata;
                    synchronized (tracked) {
                        for (EntityData<?> data : metadata) {
                            tracked.lastMetadata.put(data.getIndex(), data);
                            if (data.getIndex() == 0
                                    && data.getType() == EntityDataTypes.BYTE
                                    && data.getValue() instanceof Number flags) {
                                nowInvisible = (flags.byteValue() & 0x20) != 0;
                            }
                        }
                        if (nowInvisible != null && nowInvisible != tracked.currentlyGlow) {
                            tracked.currentlyGlow = nowInvisible;
                            mergedMetadata = new ArrayList<>(tracked.lastMetadata.values());
                        } else {
                            mergedMetadata = null;
                        }
                    }
                    if (mergedMetadata != null) {
                        User user = event.getUser();
                        if (user != null) {
                            EntityType targetType = nowInvisible ? EntityTypes.GLOW_ITEM_FRAME : EntityTypes.ITEM_FRAME;
                            event.setCancelled(true);
                            user.sendPacketSilently(new WrapperPlayServerDestroyEntities(entityId));
                            user.sendPacketSilently(tracked.toSpawnPacket(targetType));
                            user.sendPacketSilently(new WrapperPlayServerEntityMetadata(entityId, mergedMetadata));
                            return;
                        }
                    }
                }
            }
        }

        if (modified) {
            event.markForReEncode(true);
        }
    }

    private Component processHologramComponent(
            Component root, boolean entityHasShadow, boolean allowBakedShadow, boolean fixArabic
    ) {
        if (root == null) {
            return null;
        }
        int scan = scanComponent(root, null, false);
        boolean applyBoldFix = plugin.isBoldUnicodeFix() && ((scan & SCAN_NON_ASCII_OR_RGB) != 0);
        HologramShadowMapper.ShadowMode defaultShadow = (allowBakedShadow && entityHasShadow)
                ? HologramShadowMapper.ShadowMode.TINTED
                : HologramShadowMapper.ShadowMode.NONE;
        return transformComponent(root, false, applyBoldFix, false, allowBakedShadow, defaultShadow, null, false, null, fixArabic, false, false, false, false);
    }

    private static boolean isSingleColorPureAscii(Component root) {
        if (root == null) {
            return false;
        }
        int[] colorHolder = new int[]{-1};
        return checkSingleColorPureAscii(root, null, colorHolder) && colorHolder[0] != -1;
    }

    private static boolean checkSingleColorPureAscii(Component comp, TextColor inherited, int[] colorHolder) {
        if (comp instanceof ObjectComponent || comp instanceof TranslatableComponent) {
            return false;
        }
        TextColor effective = comp.color() != null ? comp.color() : inherited;
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            if (!s.isEmpty()) {
                for (int i = 0; i < s.length(); i++) {
                    char c = s.charAt(i);
                    if (c == '\u00A7') {
                        return false;
                    }
                    if (c > 0x7E && c != '\n' && c != '\r' && c != '\t') {
                        return false;
                    }
                }
                if (!s.isBlank()) {
                    int rgb = effective != null ? (effective.value() & 0xFFFFFF) : 0xFFFFFF;
                    if (colorHolder[0] == -1) {
                        colorHolder[0] = rgb;
                    } else if (colorHolder[0] != rgb) {
                        return false;
                    }
                }
            }
        }
        for (Component child : comp.children()) {
            if (!checkSingleColorPureAscii(child, effective, colorHolder)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Transforms a HUD Chat / Chat Screen / ActionBar component with exact 24-bit JSON UI color layers
     * ({@code chat_rgb_0..7}, {@code chat_scr_rgb_0..7}, {@code ab_rgb_0..7}) so single-hex messages
     * render with {@code dE=0.000} at every window size on PC and Mobile.
     */
    private Component processUi24BitChatOrActionBar(
            Component root, boolean fixArabic, boolean mobileUi, boolean appendShadowMarker, String debugTag
    ) {
        if (root == null) {
            return null;
        }
        int[] slotState = new int[]{ -1 };
        int ui24Slot = detectSingleScoreboard24BitSlot(root, slotState);
        Component working = root;
        if (ui24Slot >= 0) {
            working = rewriteScoreboard24BitColor(root, ui24Slot);
            int keyOffset = "ACTIONBAR-24BIT".equals(debugTag) ? 0x300 : 0x200;
            if (plugin.isDebugRgb() && loggedSb24BitSlots.add(keyOffset + ui24Slot)) {
                int[] c = SCOREBOARD_24BIT_COLORS[ui24Slot];
                plugin.getLogger().info(String.format(java.util.Locale.ROOT,
                        "[RgbDebug] %s #%02X%02X%02X -> marker \\u%04X (exact 24-bit JSON UI, resize-immune, dE=0.000 [OK])",
                        debugTag, c[1], c[2], c[3], c[0]));
            }
        }
        Component transformed = processRootComponent(working, true, fixArabic, mobileUi, appendShadowMarker);
        if (ui24Slot >= 0 && transformed != null) {
            transformed = transformed.append(Component.text(String.valueOf((char) SCOREBOARD_24BIT_COLORS[ui24Slot][0])));
        }
        return transformed;
    }

    /**
     * Transforms a Tab List player display name with exact 24-bit JSON UI color layers
     * ({@code tab_rgb_0..7} in {@code ui/hud_screen.json}) so custom RGB names/ranks (e.g. {@code #F3C614})
     * match Java 100% ({@code dE=0.000}) at every window size on both PC and Mobile.
     */
    private Component processTabRowComponent(Component root, boolean fixArabic, boolean mobileUi) {
        if (root == null) {
            return null;
        }
        int[] slotState = new int[]{ -1 };
        int ui24Slot = detectSingleScoreboard24BitSlot(root, slotState);
        // Only slot 7 (#F3C614 Gold) uses dedicated JSON UI layers inside vinix_tab_player_row
        // to keep ui/hud_screen.json ultra-lightweight (zero Mobile join freeze).
        if (ui24Slot != 7) {
            ui24Slot = -1;
        }
        Component working = root;
        if (ui24Slot >= 0) {
            working = rewriteScoreboard24BitColor(root, ui24Slot);
            if (plugin.isDebugRgb() && loggedSb24BitSlots.add(0x100 + ui24Slot)) {
                int[] c = SCOREBOARD_24BIT_COLORS[ui24Slot];
                plugin.getLogger().info(String.format(java.util.Locale.ROOT,
                        "[RgbDebug] TAB-24BIT #%02X%02X%02X -> marker \\u%04X (exact 24-bit JSON UI, resize-immune, dE=0.000 [OK])",
                        c[1], c[2], c[3], c[0]));
            }
        }
        Component transformed = processRootComponent(working, false, fixArabic, mobileUi);
        if (ui24Slot >= 0 && transformed != null) {
            transformed = transformed.append(Component.text(String.valueOf((char) SCOREBOARD_24BIT_COLORS[ui24Slot][0])));
        }
        return transformed;
    }

    private static final int[][] CHEST_EXTRA_24BIT_COLORS = {
            { 0x9B9E,  50, 230, 230 }, // #32E6E6 Rare Crate Cyan (ui/chest_screen.json chest_rgb_14)
            { 0x9B9F, 230, 170,  50 }, // #E6AA32 Legendary Crate Gold (ui/chest_screen.json chest_rgb_15)
            { 0x9BA0,  75,  50, 150 }, // #4B3296 Epic Crate Purple (ui/chest_screen.json chest_rgb_16)
            { 0x9BA1, 255, 179,   0 }, // #FFB300 Blaze Spawner Orange-Gold (ui/chest_screen.json chest_rgb_17)
            { 0x9BA2, 255, 244, 204 }  // #FFF4CC Blaze Spawner Cream-White (ui/chest_screen.json chest_rgb_18)
    };

    static final int DYNAMIC_CHEST24_MARKER_START = 0x9BA3;
    static final int MAX_DYNAMIC_CHEST24 = 24; // U+9BA3..U+9BBA (verified blank cells in font/glyph_9B.png)
    private static volatile int[][] dynamicChest24BitColors = new int[0][];

    static int[][] getBuiltinChest24BitColors() {
        int[][] out = new int[SCOREBOARD_24BIT_COLORS.length + CHEST_EXTRA_24BIT_COLORS.length][4];
        int idx = 0;
        for (int[] c : SCOREBOARD_24BIT_COLORS) {
            out[idx++] = new int[]{ c[0], c[1], c[2], c[3] };
        }
        for (int[] c : CHEST_EXTRA_24BIT_COLORS) {
            out[idx++] = new int[]{ c[0], c[1], c[2], c[3] };
        }
        return out;
    }

    static boolean isMatchedByBuiltinChest24(int r, int g, int b) {
        if (matchScoreboard24BitSlot(r, g, b) >= 0) return true;
        for (int[] c : CHEST_EXTRA_24BIT_COLORS) {
            if (Math.abs(c[1] - r) <= 2 && Math.abs(c[2] - g) <= 2 && Math.abs(c[3] - b) <= 2) {
                return true;
            }
        }
        return false;
    }

    static void setDynamicChest24BitColors(List<int[]> rgbList) {
        if (rgbList == null || rgbList.isEmpty()) {
            dynamicChest24BitColors = new int[0][];
            return;
        }
        int n = Math.min(MAX_DYNAMIC_CHEST24, rgbList.size());
        int[][] next = new int[n][4];
        for (int i = 0; i < n; i++) {
            int[] rgb = rgbList.get(i);
            next[i] = new int[]{ DYNAMIC_CHEST24_MARKER_START + i, rgb[0] & 0xFF, rgb[1] & 0xFF, rgb[2] & 0xFF };
        }
        dynamicChest24BitColors = next;
    }

    static int getActiveDynamicChest24Count() {
        return dynamicChest24BitColors.length;
    }

    static int matchChest24BitSlot(int r, int g, int b) {
        int base = matchScoreboard24BitSlot(r, g, b);
        if (base >= 0) return base;
        for (int i = 0; i < CHEST_EXTRA_24BIT_COLORS.length; i++) {
            int[] c = CHEST_EXTRA_24BIT_COLORS[i];
            if (Math.abs(c[1] - r) <= 2 && Math.abs(c[2] - g) <= 2 && Math.abs(c[3] - b) <= 2) {
                return SCOREBOARD_24BIT_COLORS.length + i;
            }
        }
        int[][] dyn = dynamicChest24BitColors;
        int dynOffset = SCOREBOARD_24BIT_COLORS.length + CHEST_EXTRA_24BIT_COLORS.length;
        for (int i = 0; i < dyn.length; i++) {
            int[] c = dyn[i];
            if (Math.abs(c[1] - r) <= 2 && Math.abs(c[2] - g) <= 2 && Math.abs(c[3] - b) <= 2) {
                return dynOffset + i;
            }
        }
        return -1;
    }

    private static int[] getChest24BitColor(int slot) {
        if (slot < 0) return null;
        if (slot < SCOREBOARD_24BIT_COLORS.length) {
            return SCOREBOARD_24BIT_COLORS[slot];
        }
        int extraIdx = slot - SCOREBOARD_24BIT_COLORS.length;
        if (extraIdx < CHEST_EXTRA_24BIT_COLORS.length) {
            return CHEST_EXTRA_24BIT_COLORS[extraIdx];
        }
        int dynIdx = extraIdx - CHEST_EXTRA_24BIT_COLORS.length;
        int[][] dyn = dynamicChest24BitColors;
        if (dynIdx >= 0 && dynIdx < dyn.length) {
            return dyn[dynIdx];
        }
        return null;
    }

    private static boolean isNearNeutralGrayRgb(int r, int g, int b) {
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return (max - min) <= 18;
    }

    /**
     * Scans a Chest GUI title for a single main chromatic 24-bit color slot ({@code chest_rgb_0..14}),
     * ignoring near-neutral gray prefix bullets (like {@code #6C6C62} on {@code ● ᴍʏᴛʜɪᴄ ᴄʀᴀᴛᴇ}) so the
     * bullet keeps its exact gray glyph while the main title renders with exact 24-bit JSON UI color (dE=0.000).
     */
    private static int detectChest24BitSlot(Component comp, int[] state) {
        if (comp == null || state[0] == -2) {
            return state[0];
        }
        TextColor col = comp.color();
        if (col != null && !(col instanceof NamedTextColor)) {
            int r = col.red(), g = col.green(), b = col.blue();
            int slot = matchChest24BitSlot(r, g, b);
            if (slot >= 0) {
                if (state[0] == -1) state[0] = slot;
                else if (state[0] != slot) { state[0] = -2; return -2; }
            } else if (!isNearNeutralGrayRgb(r, g, b)) {
                state[0] = -2;
                return -2;
            }
        }
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            for (int i = 0, len = s.length(); i + 13 < len; i++) {
                if (s.charAt(i) == '\u00A7' && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
                    int rgb = parseLegacyHexAt(s, i);
                    if (rgb >= 0) {
                        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                        int slot = matchChest24BitSlot(r, g, b);
                        if (slot >= 0) {
                            if (state[0] == -1) state[0] = slot;
                            else if (state[0] != slot) { state[0] = -2; return -2; }
                        } else if (!isNearNeutralGrayRgb(r, g, b)) {
                            state[0] = -2;
                            return -2;
                        }
                        i += 13;
                    }
                }
            }
        }
        for (Component child : comp.children()) {
            if (detectChest24BitSlot(child, state) == -2) {
                return -2;
            }
        }
        return state[0];
    }

    /**
     * Transforms a Chest GUI title (generic 9x1..9x6 rendered by {@code ui/chest_screen.json}) with exact
     * 24-bit JSON UI color layers ({@code chest_rgb_0..14}) so single-hex chest titles (e.g. Mythic/Vote/Rare Crate)
     * render with {@code dE=0.000} and zero resize shift at every window size on PC and Mobile.
     */
    private Component processChestTitleComponent(Component root, boolean fixArabic, boolean mobileUi) {
        if (root == null) {
            return null;
        }
        int[] slotState = new int[]{ -1 };
        int ui24Slot = detectChest24BitSlot(root, slotState);
        int[] matchedColor = ui24Slot >= 0 ? getChest24BitColor(ui24Slot) : null;
        if (matchedColor == null) {
            ui24Slot = -1;
        }
        Component working = root;
        if (ui24Slot >= 0) {
            working = rewriteChestTitle24BitColor(root, ui24Slot, false, null);
            RgbGlyphMapper.recordLiveUi24BitColor(matchedColor[1], matchedColor[2], matchedColor[3], mobileUi, "chest_rgb_" + ui24Slot);
            if (plugin.isDebugRgb() && loggedSb24BitSlots.add(0x400 + ui24Slot)) {
                plugin.getLogger().info(String.format(java.util.Locale.ROOT,
                        "[RgbDebug] CHEST-24BIT #%02X%02X%02X -> marker \\u%04X (exact 24-bit JSON UI, resize-immune, dE=0.000 [OK])",
                        matchedColor[1], matchedColor[2], matchedColor[3], matchedColor[0]));
            }
        } else {
            // Auto-learn any custom single-color chromatic Chest GUI title on ANY server so ServerRgbOptimizer
            // automatically bakes a resize-immune 24-bit JSON UI layer (chest_rgb_19..42) for it!
            ServerRgbOptimizer opt = plugin.getRgbOptimizer();
            if (opt != null) {
                java.util.LinkedHashSet<Integer> titleColors = new java.util.LinkedHashSet<>();
                RgbGlyphMapper.extractCustomRgbColors(root, titleColors);
                int singleChromatic = -1;
                boolean multi = false;
                for (int rgb : titleColors) {
                    int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                    if (!isNearNeutralGrayRgb(r, g, b)) {
                        if (singleChromatic == -1) {
                            singleChromatic = rgb;
                        } else if (singleChromatic != rgb) {
                            multi = true;
                            break;
                        }
                    }
                }
                if (!multi && singleChromatic != -1) {
                    opt.recordPriorityChestTitleColor(
                            (singleChromatic >> 16) & 0xFF,
                            (singleChromatic >> 8) & 0xFF,
                            singleChromatic & 0xFF
                    );
                }
            }
        }
        Component transformed = processRootComponent(working, false, fixArabic, mobileUi);
        if (ui24Slot >= 0 && transformed != null) {
            transformed = transformed.append(Component.text(String.valueOf((char) matchedColor[0])));
        }
        captureGuiOrLoreColors("GUI: " + plainPreview(root, 40), true, ui24Slot >= 0, root, null);
        return transformed;
    }

    private void captureGuiOrLoreColors(
            String label, boolean chestTitle, boolean chest24Bit, Component primary, List<Component> extraLines
    ) {
        if (label == null || label.isEmpty() || capturedGuiLoreEntries.size() >= MAX_CAPTURED_GUI_LORE_ENTRIES) {
            return;
        }
        if (capturedGuiLoreEntries.containsKey(label)) {
            return;
        }
        java.util.LinkedHashSet<Integer> colors = new java.util.LinkedHashSet<>();
        if (primary != null) {
            RgbGlyphMapper.extractCustomRgbColors(primary, colors);
        }
        if (extraLines != null) {
            for (Component line : extraLines) {
                RgbGlyphMapper.extractCustomRgbColors(line, colors);
            }
        }
        if (!colors.isEmpty()) {
            capturedGuiLoreEntries.putIfAbsent(label, new CapturedGuiLoreEntry(label, chestTitle, chest24Bit, colors));
        }
    }

    private static String plainPreview(Component comp, int maxLen) {
        if (comp == null) return "";
        StringBuilder sb = new StringBuilder();
        collectPlainText(comp, sb, maxLen + 8);
        String s = sb.toString().replaceAll("\u00A7.", "").trim();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static void collectPlainText(Component comp, StringBuilder out, int limit) {
        if (comp == null || out.length() >= limit) return;
        if (comp instanceof TextComponent tc) {
            out.append(tc.content());
        }
        for (Component child : comp.children()) {
            collectPlainText(child, out, limit);
            if (out.length() >= limit) return;
        }
    }

    /**
     * Dumps captured Bedrock Chest GUI titles and Item Lore RGB colors, verifying each against Java 24-bit colors
     * in both Big Window (smoothstep) and Small Window (linear), and collects any drifting colors for auto-fix.
     */
    public int dumpGuiAndLoreAudit(java.util.function.Consumer<String> sink, java.util.Set<Integer> outDriftingRgb) {
        if (capturedGuiLoreEntries.isEmpty()) {
            sink.accept("[GuiLoreAudit] No Bedrock GUI/Lore packets captured yet (open a GUI on Bedrock or check live inventory scan below).");
            return 0;
        }
        int totalColors = 0;
        int exactCount = 0;
        int driftCount = 0;
        for (CapturedGuiLoreEntry entry : capturedGuiLoreEntries.values()) {
            StringBuilder line = new StringBuilder();
            line.append("  [").append(entry.chestTitle ? (entry.chest24Bit ? "CHEST-24BIT" : "CHEST-TITLE") : "ITEM-LORE")
                    .append("] \"").append(entry.label).append("\" ->");
            for (int rgb : entry.rgbColors) {
                totalColors++;
                if (entry.chestTitle && entry.chest24Bit && matchChest24BitSlot((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF) >= 0) {
                    exactCount++;
                    line.append(String.format(java.util.Locale.ROOT, " Java=#%06X->24bit-EXACT(dE=0.000)", rgb));
                } else {
                    RgbGlyphMapper.UiColorComparison cmp = RgbGlyphMapper.inspectUiOrLoreColor(rgb, false, false, !entry.chestTitle);
                    boolean drift = cmp.smoothDe() >= 0.045f || cmp.linGrayCollapse();
                    if (drift) {
                        driftCount++;
                        if (outDriftingRgb != null) outDriftingRgb.add(rgb);
                    } else {
                        exactCount++;
                    }
                    line.append(String.format(java.util.Locale.ROOT,
                            " Java=#%06X->big=#%06X(dE=%.3f)/small=#%06X[%s%s]",
                            rgb, cmp.smoothRgb(), cmp.smoothDe(), cmp.linearRgb(), cmp.formula(),
                            drift ? ",DRIFT" : ",OK"));
                }
            }
            sink.accept(line.toString());
        }
        sink.accept(String.format(java.util.Locale.ROOT,
                "[GuiLoreAudit-Summary] entries=%d colors=%d ok/exact=%d drifting=%d",
                capturedGuiLoreEntries.size(), totalColors, exactCount, driftCount));
        return totalColors;
    }

    /**
     * Collects any captured single-chromatic Chest GUI title RGB colors that are not yet matched by any
     * active built-in or dynamic 24-bit Chest GUI slot.
     */
    public void collectUncoveredChestTitleColors(java.util.Set<Integer> out) {
        if (out == null) return;
        for (CapturedGuiLoreEntry entry : capturedGuiLoreEntries.values()) {
            if (!entry.chestTitle || entry.chest24Bit) continue;
            int singleChromatic = -1;
            boolean multi = false;
            for (int rgb : entry.rgbColors) {
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                if (!isNearNeutralGrayRgb(r, g, b)) {
                    if (singleChromatic == -1) singleChromatic = rgb;
                    else if (singleChromatic != rgb) { multi = true; break; }
                }
            }
            if (!multi && singleChromatic != -1) {
                int r = (singleChromatic >> 16) & 0xFF, g = (singleChromatic >> 8) & 0xFF, b = singleChromatic & 0xFF;
                if (matchChest24BitSlot(r, g, b) < 0) {
                    out.add(singleChromatic);
                }
            }
        }
    }

    /**
     * Same as {@link #rewriteScoreboard24BitColor} but keeps any uncolored sibling text dark gray ({@code §8})
     * so default-colored prefixes (e.g. {@code • }) never inherit the 24-bit chest label tint.
     */
    private static Component rewriteChestTitle24BitColor(
            Component comp, int targetSlot, boolean inheritedBold, TextColor inheritedColor
    ) {
        if (comp == null) {
            return null;
        }
        TextDecoration.State boldState = comp.decoration(TextDecoration.BOLD);
        boolean effectiveBold = boldState == TextDecoration.State.TRUE
                || (boldState == TextDecoration.State.NOT_SET && inheritedBold);
        TextColor ownColor = comp.color();
        TextColor effectiveColor = ownColor != null ? ownColor : inheritedColor;
        boolean matchedHere = ownColor != null && !(ownColor instanceof NamedTextColor)
                && matchChest24BitSlot(ownColor.red(), ownColor.green(), ownColor.blue()) == targetSlot;

        Component out = comp;
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            boolean hasLegacyCode = s.indexOf('\u00A7') >= 0;
            if (hasLegacyCode) {
                StringBuilder sb = null;
                int len = s.length();
                for (int i = 0; i < len; i++) {
                    if (i + 13 < len && s.charAt(i) == '\u00A7' && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
                        int rgb = parseLegacyHexAt(s, i);
                        if (rgb >= 0 && matchChest24BitSlot((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF) == targetSlot) {
                            if (sb == null) {
                                sb = new StringBuilder(len);
                                sb.append(s, 0, i);
                            }
                            sb.append(effectiveBold ? "\u00A7r\u00A7l" : "\u00A7r");
                            i += 13;
                            continue;
                        }
                    }
                    if (sb != null) {
                        sb.append(s.charAt(i));
                    }
                }
                if (sb != null) {
                    out = tc.content(sb.toString());
                }
            }
            if (matchedHere) {
                String cur = ((TextComponent) out).content();
                if (!cur.isEmpty() && !cur.startsWith("\u00A7r")) {
                    out = ((TextComponent) out).content((effectiveBold ? "\u00A7r\u00A7l" : "\u00A7r") + cur);
                }
                out = out.color(null);
            } else if (effectiveColor == null && !s.isEmpty() && !s.startsWith("\u00A7")) {
                // Keep uncolored chest title text dark gray instead of inheriting the 24-bit label color
                out = out.color(NamedTextColor.DARK_GRAY);
            }
        } else if (matchedHere) {
            out = out.color(null);
        }

        List<Component> children = out.children();
        if (!children.isEmpty()) {
            List<Component> newChildren = new ArrayList<>(children.size());
            boolean changed = false;
            for (Component child : children) {
                Component nc = rewriteChestTitle24BitColor(child, targetSlot, effectiveBold, effectiveColor);
                if (nc != child) changed = true;
                newChildren.add(nc);
            }
            if (changed) {
                out = out.children(newChildren);
            }
        }
        return out;
    }

    private Component processScoreboardComponent(Component root, boolean fixArabic, boolean mobileUi) {
        return processScoreboardComponent(root, fixArabic, mobileUi, false);
    }

    private static final int[][] SCOREBOARD_24BIT_COLORS = {
            { 0x9B90, 228, 220, 255 }, // #E4DCFF Tokens
            { 0x9B91,  23, 221,  98 }, // #17DD62 Money
            { 0x9B92, 112, 103, 112 }, // #706770 Kills
            { 0x9B93, 253, 245,  95 }, // #FDF55F Playtime
            { 0x9B94,  85, 163, 134 }, // #55A386 Keyall
            { 0x9B95, 205, 123,  70 }, // #CD7B46 Airdrop
            { 0x9B96, 254,   0,   0 }, // #FE0000 Team
            { 0x9B97, 243, 198,  20 }, // #F3C614 Gold / Tab C
            { 0x9B98,  93, 181, 241 }, // #5DB5F1 Sky Blue
            { 0x9B99,  52, 152, 219 }, // #3498DB Dodger Blue
            { 0x9B9A, 255, 213,  79 }, // #FFD54F Bright Gold
            { 0x9B9B, 255, 193,   7 }, // #FFC107 Amber Gold
            { 0x9B9C, 230,  50,  50 }, // #E63232 Mythic Red
            { 0x9B9D,  50, 230,  50 }  // #32E632 Vivid Green
    };
    private final java.util.Set<Integer> loggedSb24BitSlots = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static int matchScoreboard24BitSlot(int r, int g, int b) {
        for (int i = 0; i < SCOREBOARD_24BIT_COLORS.length; i++) {
            int[] c = SCOREBOARD_24BIT_COLORS[i];
            if (Math.abs(c[1] - r) <= 2 && Math.abs(c[2] - g) <= 2 && Math.abs(c[3] - b) <= 2) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Scans a scoreboard component for custom RGB hex colors (Adventure TextColor or legacy §x§R§R§G§G§B§B).
     * Returns the matched 24-bit slot index (0..7) ONLY if the component uses at most one distinct custom RGB
     * color matching our resize-immune JSON UI table; returns -1 if none or if multiple distinct custom RGBs exist.
     */
    private static int detectSingleScoreboard24BitSlot(Component comp, int[] state) {
        if (comp == null || state[0] == -2) {
            return state[0];
        }
        TextColor col = comp.color();
        if (col != null && !(col instanceof NamedTextColor)) {
            int slot = matchScoreboard24BitSlot(col.red(), col.green(), col.blue());
            if (slot < 0) {
                state[0] = -2;
                return -2;
            }
            if (state[0] == -1) {
                state[0] = slot;
            } else if (state[0] != slot) {
                state[0] = -2;
                return -2;
            }
        }
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            for (int i = 0, len = s.length(); i + 13 < len; i++) {
                if (s.charAt(i) == '\u00A7' && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
                    int rgb = parseLegacyHexAt(s, i);
                    if (rgb >= 0) {
                        int slot = matchScoreboard24BitSlot((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
                        if (slot < 0) {
                            state[0] = -2;
                            return -2;
                        }
                        if (state[0] == -1) {
                            state[0] = slot;
                        } else if (state[0] != slot) {
                            state[0] = -2;
                            return -2;
                        }
                        i += 13;
                    }
                }
            }
        }
        for (Component child : comp.children()) {
            if (detectSingleScoreboard24BitSlot(child, state) == -2) {
                return -2;
            }
        }
        return state[0];
    }

    private static int parseLegacyHexAt(String s, int idx) {
        if (idx + 13 >= s.length()) return -1;
        int val = 0;
        for (int k = 0; k < 6; k++) {
            if (s.charAt(idx + 2 + k * 2) != '\u00A7') return -1;
            int d = Character.digit(s.charAt(idx + 3 + k * 2), 16);
            if (d < 0) return -1;
            val = (val << 4) | d;
        }
        return val;
    }

    /**
     * Rewrites the single matched custom RGB color inside a scoreboard component to {@code §r} (reset to the
     * JSON UI {@code sb_rgb_X} label's exact 24-bit {@code "color": [R/255, G/255, B/255]} on pure white glyphs),
     * while preserving all vanilla named colors ({@code §f}, {@code §3}, {@code §d}, etc.).
     */
    private static Component rewriteScoreboard24BitColor(Component comp, int targetSlot) {
        return rewriteScoreboard24BitColor(comp, targetSlot, false);
    }

    private static Component rewriteScoreboard24BitColor(Component comp, int targetSlot, boolean inheritedBold) {
        if (comp == null) {
            return null;
        }
        TextDecoration.State boldState = comp.decoration(TextDecoration.BOLD);
        boolean effectiveBold = boldState == TextDecoration.State.TRUE
                || (boldState == TextDecoration.State.NOT_SET && inheritedBold);
        boolean matchedHere = false;
        TextColor col = comp.color();
        if (col != null && !(col instanceof NamedTextColor)
                && matchScoreboard24BitSlot(col.red(), col.green(), col.blue()) == targetSlot) {
            matchedHere = true;
        }
        Component out = comp;
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            if (s.indexOf('\u00A7') >= 0) {
                StringBuilder sb = null;
                int len = s.length();
                for (int i = 0; i < len; i++) {
                    if (i + 13 < len && s.charAt(i) == '\u00A7' && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
                        int rgb = parseLegacyHexAt(s, i);
                        if (rgb >= 0 && matchScoreboard24BitSlot((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF) == targetSlot) {
                            if (sb == null) {
                                sb = new StringBuilder(len);
                                sb.append(s, 0, i);
                            }
                            sb.append(effectiveBold ? "\u00A7r\u00A7l" : "\u00A7r");
                            i += 13;
                            continue;
                        }
                    }
                    if (sb != null) {
                        sb.append(s.charAt(i));
                    }
                }
                if (sb != null) {
                    out = tc.content(sb.toString());
                }
            }
            if (matchedHere) {
                String cur = ((TextComponent) out).content();
                if (!cur.isEmpty() && !cur.startsWith("\u00A7r")) {
                    out = ((TextComponent) out).content((effectiveBold ? "\u00A7r\u00A7l" : "\u00A7r") + cur);
                }
                out = out.color(null);
            }
        } else if (matchedHere) {
            out = out.color(null);
        }

        List<Component> children = out.children();
        if (!children.isEmpty()) {
            List<Component> newChildren = new ArrayList<>(children.size());
            boolean changed = false;
            for (Component child : children) {
                Component nc = rewriteScoreboard24BitColor(child, targetSlot, effectiveBold);
                if (nc != child) changed = true;
                newChildren.add(nc);
            }
            if (changed) {
                out = out.children(newChildren);
            }
        }
        return out;
    }

    private Component processScoreboardComponent(
            Component root, boolean fixArabic, boolean mobileUi, boolean precededByBarPrefix
    ) {
        if (root == null) {
            return null;
        }
        boolean checkShadow = plugin.isScoreboardShadows();
        int scan = scanComponent(root, null, checkShadow);
        // Always bake bold into glyph_14.png on Dual-Layer Scoreboard so §l never bleeds into #shadow_text
        boolean applyBoldFix = plugin.isBoldUnicodeFix();
        boolean alignDollar = plugin.isScoreboardDollarAlign();
        boolean useScoreboardUiImages = plugin.isMapSprites()
                && hasScoreboardBarIconAtOffset6(root, precededByBarPrefix);

        // True 24-bit JSON UI color bypass (100% immune to Bedrock MCPE-239643 smoothstep / window resize):
        // When a scoreboard component uses a single custom RGB matching ui/scoreboards.json's sb_rgb_0..7,
        // rewrite it to §r on pure white glyphs + invisible marker \u9B90..\u9B97 for dE=0.000 at ALL sizes!
        int[] slotState = new int[]{ -1 };
        int sb24Slot = detectSingleScoreboard24BitSlot(root, slotState);
        Component working = root;
        if (sb24Slot >= 0) {
            working = rewriteScoreboard24BitColor(root, sb24Slot);
            int[] c = SCOREBOARD_24BIT_COLORS[sb24Slot];
            RgbGlyphMapper.recordLiveUi24BitColor(c[1], c[2], c[3], mobileUi, "sb_rgb_" + sb24Slot);
            if (plugin.isDebugRgb() && loggedSb24BitSlots.add(sb24Slot)) {
                plugin.getLogger().info(String.format(java.util.Locale.ROOT,
                        "[RgbDebug] SCOREBOARD-24BIT #%02X%02X%02X -> marker \\u%04X (exact 24-bit JSON UI, resize-immune, dE=0.000 [OK])",
                        c[1], c[2], c[3], c[0]));
            }
        }

        // Scoreboard uses true 2D dual-layer JSON UI shadow (offset [1,1] in ui/scoreboards.json)
        // so glyphs stay unshadowed with 100% exact Java spacing and full 1.0x1.0px shadow!
        Component transformed = transformComponent(
                working, false, applyBoldFix, alignDollar, false,
                HologramShadowMapper.ShadowMode.NONE, EmojiPuaMapper.EmojiShadowMode.NONE, false, null,
                fixArabic, true, mobileUi, useScoreboardUiImages, false
        );
        if (sb24Slot >= 0) {
            transformed = transformed.append(Component.text(String.valueOf((char) SCOREBOARD_24BIT_COLORS[sb24Slot][0])));
        }
        if (checkShadow) {
            if ((scan & SCAN_SHADOW_BLACK) != 0) {
                return transformed.append(Component.text(SCOREBOARD_BLACK_SHADOW_MARKER));
            } else if ((scan & SCAN_SHADOW_NONE) != 0) {
                return transformed.append(Component.text(SCOREBOARD_NO_SHADOW_MARKER));
            }
        }
        return transformed;
    }

    private static boolean isPlainScoreboardBarPrefix(Component comp) {
        if (comp == null) {
            return false;
        }
        StringBuilder sb = new StringBuilder(8);
        collectPlainTextBeforeSprite(comp, sb, new boolean[1]);
        return isBarSpacePrefix(sb);
    }

    private static boolean hasScoreboardBarIconAtOffset6(Component root, boolean precededByBarPrefix) {
        StringBuilder beforeSprite = new StringBuilder(8);
        boolean[] foundScoreboardSprite = new boolean[1];
        collectPlainTextBeforeSprite(root, beforeSprite, foundScoreboardSprite);
        if (!foundScoreboardSprite[0]) {
            return false;
        }
        if (precededByBarPrefix && beforeSprite.isEmpty()) {
            return true;
        }
        return isBarSpacePrefix(beforeSprite);
    }

    private static boolean isBarSpacePrefix(CharSequence text) {
        if (text.length() != 2 || text.charAt(1) != ' ') {
            return false;
        }
        char bar = text.charAt(0);
        return bar == '\u2503' || bar == '\u2502' || bar == '|' || bar == '\u2758' || bar == '\u258F';
    }

    private static void collectPlainTextBeforeSprite(Component comp, StringBuilder out, boolean[] foundScoreboardSprite) {
        if (comp == null || foundScoreboardSprite[0] || out.length() > 4) {
            return;
        }
        if (comp instanceof ObjectComponent objComp) {
            if (SpriteMapper.mapScoreboardImageSpacer(objComp) != 0) {
                foundScoreboardSprite[0] = true;
                return;
            }
        } else if (comp instanceof TextComponent tc) {
            String s = tc.content();
            for (int i = 0, len = s.length(); i < len && out.length() <= 4; i++) {
                char c = s.charAt(i);
                if (c == '\u00A7' && i + 1 < len) {
                    i++;
                    continue;
                }
                out.append(c);
            }
        }
        for (Component child : comp.children()) {
            collectPlainTextBeforeSprite(child, out, foundScoreboardSprite);
            if (foundScoreboardSprite[0] || out.length() > 4) {
                return;
            }
        }
    }

    /**
     * Transforms Item Hover Tooltips (CUSTOM_NAME, ITEM_NAME, LORE, HoverEvents, Dialog button tooltips)
     * strictly restricting RGB multipliers to the 15 classic Mojang codes ({@code §1..§f}) because Bedrock's
     * item hover popup renderer ignores Bedrock material color codes ({@code §g..§v}) and falls back to white!
     */
    private Component processTooltipComponent(Component root, boolean fixArabic, boolean mobileUi) {
        return processRootComponent(root, false, fixArabic, mobileUi, false, true);
    }

    private Component processRootComponent(Component root, boolean allowDefault8Symbols, boolean fixArabic, boolean mobileUi) {
        return processRootComponent(root, allowDefault8Symbols, fixArabic, mobileUi, false, false);
    }

    private Component processRootComponent(
            Component root, boolean allowDefault8Symbols, boolean fixArabic, boolean mobileUi, boolean appendUiShadowMarker
    ) {
        return processRootComponent(root, allowDefault8Symbols, fixArabic, mobileUi, appendUiShadowMarker, false);
    }

    private Component processRootComponent(
            Component root, boolean allowDefault8Symbols, boolean fixArabic, boolean mobileUi, boolean appendUiShadowMarker, boolean classicOnly
    ) {
        if (root == null) {
            return null;
        }
        boolean checkShadow = appendUiShadowMarker && plugin.isScoreboardShadows();
        int scan = scanComponent(root, null, checkShadow);
        boolean mapDefault8;
        boolean applyBoldFix;
        if (appendUiShadowMarker) {
            // Dual-Layer Chat & BossBar render crisp 1x1 shadows behind ALL text (default8 + glyph_XX).
            // Always bake bold into glyph_14.png so §l never bleeds across stripped color codes in #shadow_text!
            mapDefault8 = false;
            applyBoldFix = plugin.isBoldUnicodeFix();
        } else {
            // VinixMC.mcpack does not override font/default8.png (to avoid Bedrock's join/leave loading-screen
            // UV corruption bug); keep →/♦/•/┃/✔/✘ as standard Unicode rendered cleanly by glyph_20..27.png!
            mapDefault8 = false;
            applyBoldFix = plugin.isBoldUnicodeFix() && ((scan & SCAN_NON_ASCII_OR_RGB) != 0);
        }
        Component transformed = transformComponent(
                root, mapDefault8, applyBoldFix, false, false,
                HologramShadowMapper.ShadowMode.NONE, EmojiPuaMapper.EmojiShadowMode.NONE, false, null, fixArabic, true, mobileUi, false, classicOnly
        );
        if (checkShadow) {
            if ((scan & SCAN_SHADOW_BLACK) != 0) {
                return transformed.append(Component.text(SCOREBOARD_BLACK_SHADOW_MARKER));
            } else if ((scan & SCAN_SHADOW_NONE) != 0) {
                return transformed.append(Component.text(SCOREBOARD_NO_SHADOW_MARKER));
            }
        }
        return transformed;
    }

    /**
     * Single-pass tree scan that collects non-ASCII/RGB, non-default8/RGB, and explicit ShadowColor flags
     * in one traversal with zero allocations.
     */
    private int scanComponent(Component component, TextColor inheritedColor, boolean detectShadow) {
        if (component == null) {
            return 0;
        }
        int flags = 0;
        TextColor effectiveColor = component.color() != null ? component.color() : inheritedColor;

        if (detectShadow) {
            ShadowColor sc = component.shadowColor();
            if (sc != null) {
                if (sc.alpha() > 0) {
                    flags |= (sc.red() < 32 && sc.green() < 32 && sc.blue() < 32)
                            ? SCAN_SHADOW_BLACK
                            : SCAN_SHADOW_TINTED;
                } else {
                    flags |= SCAN_SHADOW_NONE;
                }
            }
        }

        if (component instanceof TextComponent textComp) {
            String content = textComp.content();
            if (!content.isEmpty()) {
                if (BoldAsciiMapper.containsAnyNonAscii(content)) {
                    flags |= SCAN_NON_ASCII_OR_RGB;
                    if (BoldAsciiMapper.containsNonDefault8(content)) {
                        flags |= SCAN_NON_DEFAULT8_OR_RGB;
                    }
                }
                if (plugin.isRgbGradients()
                        && (RgbGlyphMapper.isCustomRgb(effectiveColor) || RgbGlyphMapper.containsLegacyHex(content))) {
                    flags |= SCAN_NON_ASCII_OR_RGB | SCAN_NON_DEFAULT8_OR_RGB;
                }
            }
        } else if (component instanceof ObjectComponent objComp) {
            if (plugin.isMapSprites() && SpriteMapper.map(objComp) != 0) {
                flags |= SCAN_NON_ASCII_OR_RGB | SCAN_NON_DEFAULT8_OR_RGB;
            }
        } else if (component instanceof TranslatableComponent transComp) {
            for (TranslationArgument arg : transComp.arguments()) {
                if (arg.value() instanceof Component argComp) {
                    flags |= scanComponent(argComp, effectiveColor, detectShadow);
                }
            }
        }

        int fullMask = detectShadow
                ? (SCAN_NON_ASCII_OR_RGB | SCAN_NON_DEFAULT8_OR_RGB | SCAN_SHADOW_BLACK)
                : (SCAN_NON_ASCII_OR_RGB | SCAN_NON_DEFAULT8_OR_RGB);
        if ((flags & fullMask) == fullMask) {
            return flags;
        }

        for (Component child : component.children()) {
            flags |= scanComponent(child, effectiveColor, detectShadow);
            if ((flags & fullMask) == fullMask) {
                return flags;
            }
        }
        return flags;
    }

    private Component transformComponent(
            Component component,
            boolean mapDefault8,
            boolean applyBoldFix,
            boolean alignScoreboardDollar,
            boolean allowBakedShadow,
            HologramShadowMapper.ShadowMode inheritedShadow,
            EmojiPuaMapper.EmojiShadowMode overrideEmojiMode,
            boolean inheritedBold,
            TextColor inheritedColor,
            boolean fixArabic,
            boolean uiMode,
            boolean mobileUi,
            boolean scoreboardUiImages,
            boolean classicOnly
    ) {
        if (component == null) {
            return null;
        }

        boolean changed = false;
        Component current = component;

        // Transform HoverEvent.Action.SHOW_TEXT tooltip popups with classicOnly=true too
        HoverEvent<?> hover = current.hoverEvent();
        if (hover != null && hover.action() == HoverEvent.Action.SHOW_TEXT && hover.value() instanceof Component hoverComp) {
            Component updatedHover = processTooltipComponent(hoverComp, fixArabic, mobileUi);
            if (updatedHover != hoverComp) {
                current = current.hoverEvent(HoverEvent.showText(updatedHover));
                changed = true;
            }
        }

        TextDecoration.State boldState = current.decoration(TextDecoration.BOLD);
        boolean effectiveBold = (boldState == TextDecoration.State.TRUE)
                || (boldState == TextDecoration.State.NOT_SET && inheritedBold);
        TextColor effectiveColor = current.color() != null ? current.color() : inheritedColor;

        // Determine actual Java shadow mode for holograms & nametags:
        //   - <SHADOW:#000000FF> (alpha > 0, black RGB) -> ShadowMode.BLACK (pure #000000)
        //   - <SHADOW:#RRGGBBFF> (alpha > 0, colored)   -> ShadowMode.TINTED (25% tinted)
        //   - <shadow:false> / alpha == 0               -> ShadowMode.NONE
        //   - unset (null)                              -> inherits TextDisplay flag / parent shadow
        HologramShadowMapper.ShadowMode effectiveShadow = HologramShadowMapper.ShadowMode.NONE;
        if (allowBakedShadow) {
            ShadowColor sc = current.shadowColor();
            if (sc != null) {
                if (sc.alpha() <= 0) {
                    effectiveShadow = HologramShadowMapper.ShadowMode.NONE;
                } else if (sc.red() < 32 && sc.green() < 32 && sc.blue() < 32) {
                    effectiveShadow = HologramShadowMapper.ShadowMode.BLACK;
                } else {
                    effectiveShadow = HologramShadowMapper.ShadowMode.TINTED;
                }
            } else {
                effectiveShadow = inheritedShadow;
            }
        }
        boolean hasShadow = (effectiveShadow != HologramShadowMapper.ShadowMode.NONE);

        // First transform children using the ORIGINAL inherited color, bold, and shadow mode
        List<Component> children = current.children();
        List<Component> newChildren = children;
        if (!children.isEmpty()) {
            List<Component> rebuilt = new ArrayList<>(children.size());
            boolean childrenChanged = false;
            boolean prevStrippedObject = false;
            for (Component child : children) {
                boolean wasObject = (child instanceof ObjectComponent);
                Component transformedChild = transformComponent(
                        child, mapDefault8, applyBoldFix, alignScoreboardDollar,
                        allowBakedShadow, effectiveShadow, overrideEmojiMode,
                        effectiveBold, effectiveColor, fixArabic, uiMode, mobileUi, scoreboardUiImages, classicOnly
                );
                if (transformedChild != child) {
                    childrenChanged = true;
                }
                boolean strippedToEmpty = wasObject && plugin.isStripSprites()
                        && transformedChild instanceof TextComponent emptyTc
                        && emptyTc.content().isEmpty()
                        && transformedChild.children().isEmpty();
                if (strippedToEmpty) {
                    childrenChanged = true;
                    prevStrippedObject = true;
                } else {
                    // Trim a single dangling leading space left right after a stripped 1.21.9+ sprite icon
                    if (prevStrippedObject && transformedChild instanceof TextComponent tc) {
                        String cText = tc.content();
                        if (cText.startsWith(" ") && (rebuilt.isEmpty() || endsWithSpace(rebuilt.get(rebuilt.size() - 1)))) {
                            transformedChild = tc.content(cText.substring(1));
                            childrenChanged = true;
                        }
                    }
                    prevStrippedObject = false;
                    rebuilt.add(transformedChild);
                }
            }
            if (childrenChanged) {
                newChildren = rebuilt;
                changed = true;
            }
        }

        if (current instanceof ObjectComponent objComp) {
            if (plugin.isMapSprites()) {
                char spriteGlyph = scoreboardUiImages
                        ? SpriteMapper.mapScoreboardImageSpacer(objComp)
                        : 0;
                if (spriteGlyph == 0) {
                    // RenderDragon applies smoothstep(0.3, 0.5) to ALL 2D UI (PC + Mobile + Console),
                    // so always use the pre-compensated 2D UI sprite page whenever uiMode is true.
                    spriteGlyph = SpriteMapper.map(objComp, uiMode, effectiveShadow);
                }
                if (spriteGlyph != 0) {
                    // Explicit §f WHITE multiplier ensures inherited text colors never tint non-PUA Mojang sprites
                    Style spriteStyle = current.style()
                            .color(NamedTextColor.WHITE)
                            .decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                    Component spriteComp = Component.text(String.valueOf(spriteGlyph), spriteStyle);
                    if (newChildren.isEmpty()) {
                        return spriteComp;
                    }
                    return Component.empty().style(current.style()).append(spriteComp).append(newChildren);
                }
            }
            if (plugin.isStripSprites()) {
                return Component.empty().style(current.style()).children(newChildren);
            }
        }

        if (current instanceof TextComponent textComp) {
            String originalText = textComp.content();
            if (!originalText.isEmpty()) {
                String working = originalText;

                // 0. Replace Cyrillic lookalike 'ғ' (U+0493, overwritten with a cyan '│' in glyph_04.png by IB)
                //    with true small-caps 'ꜰ' (U+A730) so even vanilla non-RGB text renders cleanly.
                if (working.indexOf('\u0493') >= 0) {
                    working = working.replace('\u0493', '\uA730');
                }
                // 1. Align scoreboard '$' icon for both vanilla and custom RGB colors (U+9B01 -> RGB U+9B80..U+9B92)
                if (alignScoreboardDollar) {
                    working = BoldAsciiMapper.alignScoreboardDollar(working, effectiveShadow);
                }
                // 2. Map default8 symbols (→, ♦, etc.) ONLY on pure default8 chat lines
                if (mapDefault8) {
                    working = BoldAsciiMapper.remapDefault8Symbols(working);
                }
                // 3. Map Mojang Java emojis (normal glyph_90..9A or shadowed glyph_CC..D6)
                if (plugin.isMojangEmojis()) {
                    EmojiPuaMapper.EmojiShadowMode effEmojiMode = overrideEmojiMode != null
                            ? overrideEmojiMode
                            : (hasShadow ? EmojiPuaMapper.EmojiShadowMode.BAKED_ALL : EmojiPuaMapper.EmojiShadowMode.NONE);
                    working = EmojiPuaMapper.remap(working, effEmojiMode);
                }
                // 4. Arabic contextual shaping & BiDi RTL ordering
                if (fixArabic) {
                    working = ArabicShaper.fixArabicForMobile(working);
                }

                // 5. RGB & Gradient rendering (BEFORE HologramShadowMapper so RGB BMP symbols like ⚔, ⚑, ★, ⭐
                //    get pre-colored RGB glyphs instead of being turned into white shadowed symbols first!)
                boolean rgbEnabled = plugin.isRgbGradients();
                boolean hasLegacyHex = rgbEnabled && RgbGlyphMapper.containsLegacyHex(working);
                boolean hasCustomAdventureRgb = rgbEnabled && RgbGlyphMapper.isCustomRgb(effectiveColor);

                // Case A: Legacy Spigot hex (§x§R§R§G§G§B§B) inside string, OR Adventure custom RGB mixed with legacy § codes
                if (hasLegacyHex || (hasCustomAdventureRgb && working.indexOf('\u00A7') >= 0)) {
                    boolean injectedHex = !hasLegacyHex && hasCustomAdventureRgb;
                    String inputForRgb = injectedHex
                            ? RgbGlyphMapper.prependLegacyHex(working, effectiveColor, effectiveBold)
                            : working;
                    String rgbText = RgbGlyphMapper.remapLegacyHexInString(
                            inputForRgb, effectiveBold, effectiveShadow, uiMode, mobileUi, classicOnly
                    );
                    if (hasShadow) {
                        rgbText = HologramShadowMapper.remap(rgbText, effectiveBold, effectiveShadow);
                    } else if (applyBoldFix) {
                        rgbText = BoldAsciiMapper.remapBoldAscii(rgbText, effectiveBold);
                    }
                    if (!rgbText.equals(originalText) || injectedHex) {
                        if (injectedHex) {
                            Style rgbStyle = current.style().color(NamedTextColor.WHITE);
                            if (effectiveBold) {
                                rgbStyle = rgbStyle.decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                            }
                            // Strip children from rgbPart so original untransformed children are never duplicated/leaked
                            Component rgbPart = Component.text(rgbText, rgbStyle);
                            if (!newChildren.isEmpty()) {
                                List<Component> combined = new ArrayList<>(1 + newChildren.size());
                                combined.add(rgbPart);
                                combined.addAll(newChildren);
                                return Component.empty().style(current.style()).children(combined);
                            }
                            return rgbPart;
                        }
                        if (effectiveBold && (hasShadow || applyBoldFix)) {
                            Component bakedPart = Component.text(
                                    rgbText,
                                    current.style().decoration(TextDecoration.BOLD, TextDecoration.State.FALSE)
                            );
                            if (!newChildren.isEmpty()) {
                                List<Component> combined = new ArrayList<>(1 + newChildren.size());
                                combined.add(bakedPart);
                                combined.addAll(newChildren);
                                return Component.empty().style(current.style()).children(combined);
                            }
                            return bakedPart;
                        }
                        current = textComp.content(rgbText);
                        changed = true;
                    }
                }
                // Case B: Adventure TextColor custom RGB (e.g. MiniMessage <#FF0000> / <gradient:...>)
                else if (hasCustomAdventureRgb) {
                    Component rgbComp = RgbGlyphMapper.remapAdventureRgbText(
                            working, current.style(), effectiveColor, effectiveBold, effectiveShadow, uiMode, mobileUi, classicOnly
                    );
                    if (rgbComp != null) {
                        // Wrap inside an empty component holding original style so any unmapped children
                        // (e.g. emojis/Arabic with color==null) still inherit the original RGB color!
                        if (!newChildren.isEmpty()) {
                            List<Component> combined = new ArrayList<>(1 + newChildren.size());
                            combined.add(rgbComp);
                            combined.addAll(newChildren);
                            return Component.empty().style(current.style()).children(combined);
                        }
                        return rgbComp;
                    }
                    // Unmapped custom RGB text (e.g. pure emoji/Arabic/circled number)
                    if (hasShadow) {
                        working = HologramShadowMapper.remapSymbolsOnly(working, effectiveShadow);
                    }
                    if (!working.equals(originalText)) {
                        current = textComp.content(working);
                        changed = true;
                    }
                }
                // Case C: Vanilla color (or legacy § formatting without hex)
                else {
                    if (hasShadow) {
                        working = HologramShadowMapper.remap(working, effectiveBold, effectiveShadow);
                        if (!working.equals(originalText)) {
                            current = textComp.content(working);
                            if (effectiveBold) {
                                current = current.decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                            }
                            changed = true;
                        }
                    } else {
                        boolean mappedBold = false;
                        if (applyBoldFix) {
                            String remapped = BoldAsciiMapper.remapBoldAscii(working, effectiveBold);
                            if (!remapped.equals(working)) {
                                working = remapped;
                                mappedBold = effectiveBold;
                            } else if (effectiveBold && working.isBlank()) {
                                // Clear bold on bold whitespace so Geyser never emits stray §l into Dual-Layer #shadow_text
                                mappedBold = true;
                            }
                        }
                        if (!working.equals(originalText) || mappedBold) {
                            current = textComp.content(working);
                            if (mappedBold) {
                                current = current.decoration(TextDecoration.BOLD, TextDecoration.State.FALSE);
                            }
                            changed = true;
                        }
                    }
                }
            }
        } else if (current instanceof TranslatableComponent transComp) {
            List<TranslationArgument> oldArgs = transComp.arguments();
            if (!oldArgs.isEmpty()) {
                List<TranslationArgument> newArgs = new ArrayList<>(oldArgs.size());
                boolean argsChanged = false;
                for (TranslationArgument arg : oldArgs) {
                    if (arg.value() instanceof Component argComp) {
                        Component transformedArg = transformComponent(
                                argComp, mapDefault8, applyBoldFix, alignScoreboardDollar,
                                allowBakedShadow, effectiveShadow, overrideEmojiMode,
                                effectiveBold, effectiveColor, fixArabic, uiMode, mobileUi, scoreboardUiImages, classicOnly
                        );
                        if (transformedArg != argComp) {
                            argsChanged = true;
                        }
                        newArgs.add(TranslationArgument.component(transformedArg));
                    } else {
                        newArgs.add(arg);
                    }
                }
                if (argsChanged) {
                    current = transComp.arguments(newArgs);
                    changed = true;
                }
            }
        }

        if (changed) {
            return newChildren != children ? current.children(newChildren) : current;
        }
        return component;
    }

    private Component processDisconnectComponent(Component component, boolean fixArabic) {
        if (component == null) {
            return null;
        }
        boolean changed = false;
        Component current = component;

        List<Component> children = current.children();
        List<Component> newChildren = children;
        if (!children.isEmpty()) {
            List<Component> rebuilt = new ArrayList<>(children.size());
            boolean childrenChanged = false;
            boolean prevStrippedObject = false;
            for (Component child : children) {
                boolean wasObject = (child instanceof ObjectComponent);
                Component transformedChild = processDisconnectComponent(child, fixArabic);
                if (transformedChild != child) {
                    childrenChanged = true;
                }
                boolean strippedToEmpty = wasObject && plugin.isStripSprites()
                        && transformedChild instanceof TextComponent emptyTc
                        && emptyTc.content().isEmpty()
                        && transformedChild.children().isEmpty();
                if (strippedToEmpty) {
                    childrenChanged = true;
                    prevStrippedObject = true;
                } else {
                    if (prevStrippedObject && transformedChild instanceof TextComponent tc) {
                        String cText = tc.content();
                        if (cText.startsWith(" ") && (rebuilt.isEmpty() || endsWithSpace(rebuilt.get(rebuilt.size() - 1)))) {
                            transformedChild = tc.content(cText.substring(1));
                            childrenChanged = true;
                        }
                    }
                    prevStrippedObject = false;
                    rebuilt.add(transformedChild);
                }
            }
            if (childrenChanged) {
                newChildren = rebuilt;
                changed = true;
            }
        }

        if (current instanceof ObjectComponent) {
            if (plugin.isStripSprites()) {
                return Component.empty().style(current.style()).children(newChildren);
            }
        } else if (current instanceof TextComponent textComp) {
            String orig = textComp.content();
            if (fixArabic && !orig.isEmpty()) {
                String shaped = ArabicShaper.fixArabicForMobile(orig);
                if (!shaped.equals(orig)) {
                    current = textComp.content(shaped);
                    changed = true;
                }
            }
        } else if (current instanceof TranslatableComponent transComp) {
            List<TranslationArgument> oldArgs = transComp.arguments();
            if (!oldArgs.isEmpty()) {
                List<TranslationArgument> newArgs = new ArrayList<>(oldArgs.size());
                boolean argsChanged = false;
                for (TranslationArgument arg : oldArgs) {
                    if (arg.value() instanceof Component argComp) {
                        Component t = processDisconnectComponent(argComp, fixArabic);
                        if (t != argComp) {
                            argsChanged = true;
                        }
                        newArgs.add(TranslationArgument.component(t));
                    } else {
                        newArgs.add(arg);
                    }
                }
                if (argsChanged) {
                    current = transComp.arguments(newArgs);
                    changed = true;
                }
            }
        }

        if (changed) {
            return newChildren != children ? current.children(newChildren) : current;
        }
        return component;
    }

    private static boolean endsWithSpace(Component comp) {
        if (comp instanceof TextComponent tc) {
            String s = tc.content();
            return s.isEmpty() || s.endsWith(" ");
        }
        return false;
    }

    private static String resolveDeviceOsName(FloodgatePlayer player) {
        try {
            Object os = player.getClass().getMethod("getDeviceOs").invoke(player);
            if (os instanceof Enum<?> e) {
                return e.name().toUpperCase(Locale.ROOT);
            }
            return os != null ? os.toString().toUpperCase(Locale.ROOT) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
