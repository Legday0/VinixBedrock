package com.vinixmc.bedrock;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks Java Tab List state (header, footer, listed players, teams, latency, sort order)
 * per Bedrock player and streams section-split hidden BossBars (Header, Player Rows, Footer)
 * consumed by VinixMC.mcpack's ui/hud_screen.json (Keyboard Tab + Touch button) with exact
 * Java Edition Dual-Layer drop shadows, translucent row strips, aligned ping bars, and zero truncation.
 */
public final class BedrockTabListManager {

    // Deterministic UUID namespace for VinixBedrock Tab BossBars: MSB = 0x56494E4958544142L ("VINIXTAB")
    private static final long TAB_UUID_MSB = 0x56494E4958544142L;
    private static final long SLOT_HEADER_BASE = 0x0001L;
    private static final long SLOT_ROW_BASE = 0x0100L;
    private static final long SLOT_FOOTER_BASE = 0x0200L;

    /** Outer invisible marker hiding Tab BossBars from vanilla boss_health_panel. */
    public static final char TAB_MARKER = '\u2060';
    /** Section markers parsed by ui/hud_screen.json to stack Header -> Rows -> Footer cleanly. */
    public static final char SECTION_HEADER = '\u2061';
    public static final char SECTION_ROW = '\u2062';
    public static final char SECTION_FOOTER = '\u2063';
    // Ordered 3-char header/footer line markers (strictly disjoint, using only Bedrock-verified
    // zero-width characters) so every line stacks top-to-bottom in exact Java order regardless of
    // Geyser/Bedrock's internal BossBar collection order, with exact 9px Java lineHeight per slot.
    private static final String[] HEADER_LINE_MARKERS = {
            "\u2061\u2061\u2061",
            "\u2061\u2061\u2064",
            "\u2061\u2061\u200B",
            "\u2061\u2061\uFEFF",
            "\u2061\u2064\u2061",
            "\u2061\u2064\u2064",
            "\u2061\u2064\u200B",
            "\u2061\u2064\uFEFF"
    };
    private static final String[] FOOTER_LINE_MARKERS = {
            "\u2063\u2063\u2063",
            "\u2063\u2063\u2064",
            "\u2063\u2063\u200B",
            "\u2063\u2063\uFEFF",
            "\u2063\u2064\u2063",
            "\u2063\u2064\u2064",
            "\u2063\u2064\u200B",
            "\u2063\u2064\uFEFF"
    };
    // Ordered 4-char player-row markers (20 strictly disjoint zero-width sequences) so player rows
    // ALWAYS render in exact Java / LuckPerms / TAB sorted order (Row 0 -> Row 19) regardless of
    // Geyser/Bedrock's internal BossBar collection order.
    private static final String[] ROW_LINE_MARKERS = {
            "\u2062\u2064\u2064\u2064",
            "\u2062\u2064\u2064\u200B",
            "\u2062\u2064\u2064\uFEFF",
            "\u2062\u2064\u200B\u2064",
            "\u2062\u2064\u200B\u200B",
            "\u2062\u2064\u200B\uFEFF",
            "\u2062\u2064\uFEFF\u2064",
            "\u2062\u2064\uFEFF\u200B",
            "\u2062\u2064\uFEFF\uFEFF",
            "\u2062\u200B\u2064\u2064",
            "\u2062\u200B\u2064\u200B",
            "\u2062\u200B\u2064\uFEFF",
            "\u2062\u200B\u200B\u2064",
            "\u2062\u200B\u200B\u200B",
            "\u2062\u200B\u200B\uFEFF",
            "\u2062\u200B\uFEFF\u2064",
            "\u2062\u200B\uFEFF\u200B",
            "\u2062\u200B\uFEFF\uFEFF",
            "\u2062\uFEFF\u2064\u2064",
            "\u2062\uFEFF\u2064\u200B"
    };
    private static final int MAX_HUD_BOSS_BARS = 30;

    // Exact Java Edition PlayerTabOverlay limits: up to 80 listed players in 1-4 columns x 20 rows.
    private static final int MAX_JAVA_TAB_PLAYERS = 80;
    private static final int MAX_ROWS_PER_COL = 20;
    private static final int MAX_COLUMNS = 4;
    private static final int MAX_CHUNK_CHARS = 150;
    private static final int MAX_GLOBAL_CACHE_ENTRIES = 2048;

    // Custom 5-bar ping glyphs in font/glyph_E0.png (VinixMC.mcpack)
    private static final char PING_5 = '\uE000';       // < 150ms
    private static final char PING_4 = '\uE001';       // 150 - 299ms
    private static final char PING_3 = '\uE002';       // 300 - 599ms
    private static final char PING_2 = '\uE003';       // 600 - 999ms
    private static final char PING_1 = '\uE004';       // >= 1000ms
    private static final char PING_UNKNOWN = '\uE005'; // < 0ms

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final VinixBedrockPlugin plugin;
    private final Map<UUID, PlayerTabState> states = new ConcurrentHashMap<>();
    private final Map<String, String> globalMemberToTeam = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> globalListOrder = new ConcurrentHashMap<>();
    private final Map<String, Integer> globalNameToListOrder = new ConcurrentHashMap<>();
    private final Map<UUID, String> globalIdToName = new ConcurrentHashMap<>();
    private BukkitTask flushTask;
    private int tickCounter = 0;

    // Lazy-cached reflection handles for NEZNAMY TAB's SortingManager (zero compile dependency)
    private volatile boolean tabApiChecked = false;
    private volatile Method tabApiGetInstance;
    private volatile Method tabApiGetPlayer;
    private volatile Method tabApiGetSortingManager;
    private volatile Method sortingGetForcedTeamName;
    private volatile Method sortingGetOriginalTeamName;

    // Lazy-cached reflection handles for LuckPerms API (zero compile dependency, PlugMan-safe rank weight fallback)
    private volatile boolean lpApiChecked = false;
    private volatile Method lpProviderGet;
    private volatile Method lpGetUserManager;
    private volatile Method lpGetGroupManager;
    private volatile Method lpUserManagerGetUser;
    private volatile Method lpUserGetPrimaryGroup;
    private volatile Method lpGroupManagerGetGroup;
    private volatile Method lpGroupGetWeight;

    public BedrockTabListManager(VinixBedrockPlugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isTabBossBarUuid(UUID uuid) {
        return uuid != null && uuid.getMostSignificantBits() == TAB_UUID_MSB;
    }

    private static UUID slotUuid(long slotId) {
        return new UUID(TAB_UUID_MSB, slotId);
    }

    public void start() {
        stop();
        // 2-tick (100ms / 10 FPS) dirty-only diff flush so animated TAB headers, footers & prefixes
        // animate smoothly in real time on Bedrock while sending 0 packets when idle.
        this.flushTask = Bukkit.getScheduler().runTaskTimer(plugin, this::flushDirtyStates, 2L, 2L);
    }

    public void stop() {
        if (this.flushTask != null) {
            this.flushTask.cancel();
            this.flushTask = null;
        }
        clearAll(true);
    }

    public void onConfigReload() {
        if (!plugin.isBedrockTabList()) {
            clearAll(true);
            return;
        }
        for (PlayerTabState state : states.values()) {
            synchronized (state) {
                state.dirty = true;
            }
        }
    }

    public int getTrackedPlayerCount() {
        return states.size();
    }

    public void onJoinGame(UUID viewerUuid) {
        if (viewerUuid == null) {
            return;
        }
        PlayerTabState prev = states.remove(viewerUuid);
        if (prev != null) {
            List<UUID> toRemove;
            synchronized (prev) {
                toRemove = new ArrayList<>(prev.activeBossBars.keySet());
                prev.activeBossBars.clear();
            }
            if (!toRemove.isEmpty()) {
                Player p = Bukkit.getPlayer(viewerUuid);
                if (p != null && p.isOnline()) {
                    for (UUID id : toRemove) {
                        sendRemoveBossBar(p, id);
                    }
                }
            }
        }
    }

    public void removePlayer(UUID viewerUuid) {
        if (viewerUuid == null) {
            return;
        }
        states.remove(viewerUuid);
    }

    public void onGlobalPlayerQuit(UUID playerUuid, String username) {
        if (playerUuid != null) {
            globalListOrder.remove(playerUuid);
            String trackedName = globalIdToName.remove(playerUuid);
            if (trackedName != null) {
                globalNameToListOrder.remove(trackedName);
                globalMemberToTeam.remove(trackedName);
            }
        }
        if (username != null && !username.isEmpty()) {
            globalNameToListOrder.remove(username);
            globalMemberToTeam.remove(username);
        }
    }

    public void clearAll(boolean sendRemovePackets) {
        if (sendRemovePackets) {
            for (Map.Entry<UUID, PlayerTabState> entry : states.entrySet()) {
                PlayerTabState state = entry.getValue();
                List<UUID> toRemove;
                synchronized (state) {
                    toRemove = new ArrayList<>(state.activeBossBars.keySet());
                    state.activeBossBars.clear();
                }
                if (!toRemove.isEmpty()) {
                    Player p = Bukkit.getPlayer(entry.getKey());
                    if (p != null && p.isOnline()) {
                        for (UUID barId : toRemove) {
                            sendRemoveBossBar(p, barId);
                        }
                    }
                }
            }
        }
        states.clear();
        globalMemberToTeam.clear();
        globalListOrder.clear();
        globalNameToListOrder.clear();
        globalIdToName.clear();
    }

    /**
     * Passively mirrors PLAYER_INFO_UPDATE packets sent to Java players so Bedrock viewers always get
     * exact 1.21.2+ listOrder values even when Geyser / ViaVersion strips or zeroes them.
     */
    public void onGlobalPlayerInfoUpdate(WrapperPlayServerPlayerInfoUpdate wrapper) {
        if (!plugin.isBedrockTabList() || wrapper == null) {
            return;
        }
        EnumSet<WrapperPlayServerPlayerInfoUpdate.Action> actions = wrapper.getActions();
        List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> entries = wrapper.getEntries();
        if (actions == null || entries == null || entries.isEmpty()) {
            return;
        }
        boolean addPlayer = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER);
        boolean updateListOrder = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LIST_ORDER);
        if (!addPlayer && !updateListOrder) {
            return;
        }
        boolean changed = false;
        for (WrapperPlayServerPlayerInfoUpdate.PlayerInfo info : entries) {
            UUID profileId = info.getProfileId();
            if (profileId == null) {
                continue;
            }
            if (addPlayer) {
                UserProfile profile = info.getGameProfile();
                if (profile != null && profile.getName() != null && !profile.getName().isEmpty()) {
                    if (globalIdToName.size() >= MAX_GLOBAL_CACHE_ENTRIES) {
                        globalIdToName.clear();
                    }
                    globalIdToName.put(profileId, profile.getName());
                }
            }
            if (updateListOrder) {
                int order = info.getListOrder();
                if (globalListOrder.size() >= MAX_GLOBAL_CACHE_ENTRIES) {
                    globalListOrder.clear();
                    globalNameToListOrder.clear();
                }
                Integer prev = globalListOrder.put(profileId, order);
                if (prev == null || prev != order) {
                    changed = true;
                }
                String name = globalIdToName.get(profileId);
                if (name != null && !name.isEmpty()) {
                    globalNameToListOrder.put(name, order);
                }
            }
        }
        if (changed) {
            for (PlayerTabState s : states.values()) {
                synchronized (s) {
                    s.dirty = true;
                }
            }
        }
    }

    /**
     * Passively mirrors TEAMS packets sent to Java players so Bedrock viewers always get
     * exact TAB / LuckPerms rank sorting even when TAB disables scoreboard-teams for Bedrock.
     */
    public void onGlobalTeamsPacket(WrapperPlayServerTeams wrapper) {
        if (!plugin.isBedrockTabList() || wrapper == null) {
            return;
        }
        String teamName = wrapper.getTeamName();
        WrapperPlayServerTeams.TeamMode mode = wrapper.getTeamMode();
        if (teamName == null || mode == null || isFakeScoreboardMembers(wrapper.getPlayers())) {
            return;
        }
        boolean changed = false;
        switch (mode) {
            case REMOVE -> changed = globalMemberToTeam.values().removeIf(t -> t.equals(teamName));
            case CREATE, ADD_ENTITIES -> {
                Collection<String> players = wrapper.getPlayers();
                if (players != null) {
                    if (globalMemberToTeam.size() >= MAX_GLOBAL_CACHE_ENTRIES) {
                        globalMemberToTeam.clear();
                    }
                    for (String member : players) {
                        if (isRealPlayerMember(member)) {
                            String prev = globalMemberToTeam.put(member, teamName);
                            if (!teamName.equals(prev)) {
                                changed = true;
                            }
                        }
                    }
                }
            }
            case REMOVE_ENTITIES -> {
                Collection<String> players = wrapper.getPlayers();
                if (players != null) {
                    for (String member : players) {
                        if (member != null && globalMemberToTeam.remove(member, teamName)) {
                            changed = true;
                        }
                    }
                }
            }
            default -> {
            }
        }
        if (changed) {
            for (PlayerTabState s : states.values()) {
                synchronized (s) {
                    s.dirty = true;
                }
            }
        }
    }

    public void onHeaderFooter(UUID viewerUuid, Component header, Component footer) {
        if (!plugin.isBedrockTabList() || viewerUuid == null) {
            return;
        }
        PlayerTabState state = states.computeIfAbsent(viewerUuid, k -> new PlayerTabState());
        synchronized (state) {
            state.header = serializeOrEmpty(header);
            state.footer = serializeOrEmpty(footer);
            state.dirty = true;
        }
    }

    public void onPlayerInfoUpdate(UUID viewerUuid, WrapperPlayServerPlayerInfoUpdate wrapper) {
        if (!plugin.isBedrockTabList() || viewerUuid == null) {
            return;
        }
        EnumSet<WrapperPlayServerPlayerInfoUpdate.Action> actions = wrapper.getActions();
        List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> entries = wrapper.getEntries();
        if (actions == null || entries == null || entries.isEmpty()) {
            return;
        }

        boolean addPlayer = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER);
        boolean updateDisplay = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME);
        boolean updateListed = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LISTED);
        boolean updateLatency = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LATENCY);
        boolean updateGameMode = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_GAME_MODE);
        boolean updateListOrder = actions.contains(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LIST_ORDER);

        if (!addPlayer && !updateDisplay && !updateListed && !updateLatency && !updateGameMode && !updateListOrder) {
            return;
        }

        PlayerTabState state = states.computeIfAbsent(viewerUuid, k -> new PlayerTabState());
        synchronized (state) {
            boolean changed = false;
            for (WrapperPlayServerPlayerInfoUpdate.PlayerInfo info : entries) {
                UUID profileId = info.getProfileId();
                if (profileId == null) {
                    continue;
                }
                TabEntry tabEntry = state.entries.get(profileId);
                if (tabEntry == null) {
                    if (!addPlayer && state.entries.size() >= 256) {
                        continue;
                    }
                    tabEntry = new TabEntry(profileId);
                    state.entries.put(profileId, tabEntry);
                }

                if (addPlayer) {
                    UserProfile profile = info.getGameProfile();
                    if (profile != null && profile.getName() != null && !profile.getName().isEmpty()) {
                        tabEntry.username = profile.getName();
                        changed = true;
                    }
                }
                if (updateDisplay) {
                    Component dn = info.getDisplayName();
                    tabEntry.displayName = dn != null ? serializeOrEmpty(dn) : null;
                    changed = true;
                }
                if (updateListed) {
                    tabEntry.listed = info.isListed();
                    changed = true;
                }
                if (updateLatency) {
                    tabEntry.latency = info.getLatency();
                    changed = true;
                }
                if (updateGameMode) {
                    tabEntry.gameMode = info.getGameMode();
                    changed = true;
                }
                if (updateListOrder) {
                    tabEntry.listOrder = info.getListOrder();
                    changed = true;
                }
            }
            if (changed) {
                state.dirty = true;
            }
        }
    }

    public void onPlayerInfoRemove(UUID viewerUuid, WrapperPlayServerPlayerInfoRemove wrapper) {
        if (!plugin.isBedrockTabList() || viewerUuid == null) {
            return;
        }
        List<UUID> ids = wrapper.getProfileIds();
        if (ids == null || ids.isEmpty()) {
            return;
        }
        PlayerTabState state = states.get(viewerUuid);
        if (state == null) {
            return;
        }
        synchronized (state) {
            boolean changed = false;
            for (UUID id : ids) {
                if (state.entries.remove(id) != null) {
                    changed = true;
                }
            }
            if (changed) {
                state.dirty = true;
            }
        }
    }

    public void onTeamsPacket(UUID viewerUuid, WrapperPlayServerTeams wrapper) {
        if (!plugin.isBedrockTabList() || viewerUuid == null) {
            return;
        }
        String teamName = wrapper.getTeamName();
        WrapperPlayServerTeams.TeamMode mode = wrapper.getTeamMode();
        if (teamName == null || mode == null) {
            return;
        }
        // Skip obvious sidebar scoreboard fake-line teams (their members contain § codes)
        if (isFakeScoreboardMembers(wrapper.getPlayers())) {
            return;
        }

        PlayerTabState state = states.computeIfAbsent(viewerUuid, k -> new PlayerTabState());
        synchronized (state) {
            switch (mode) {
                case REMOVE -> {
                    TeamData removed = state.teams.remove(teamName);
                    if (removed != null) {
                        state.memberToTeam.values().removeIf(t -> t.equals(teamName));
                        state.dirty = true;
                    }
                }
                case CREATE, UPDATE -> {
                    TeamData team = state.teams.computeIfAbsent(teamName, TeamData::new);
                    Optional<WrapperPlayServerTeams.ScoreBoardTeamInfo> optInfo = wrapper.getTeamInfo();
                    if (optInfo.isPresent()) {
                        WrapperPlayServerTeams.ScoreBoardTeamInfo info = optInfo.get();
                        team.prefix = serializeOrEmpty(info.getPrefix());
                        team.suffix = serializeOrEmpty(info.getSuffix());
                        team.colorCode = namedColorToLegacy(info.getColor());
                    }
                    if (mode == WrapperPlayServerTeams.TeamMode.CREATE) {
                        Collection<String> players = wrapper.getPlayers();
                        if (players != null) {
                            for (String member : players) {
                                if (isRealPlayerMember(member)) {
                                    state.memberToTeam.put(member, teamName);
                                }
                            }
                        }
                    }
                    state.dirty = true;
                }
                case ADD_ENTITIES -> {
                    Collection<String> players = wrapper.getPlayers();
                    if (players != null && !players.isEmpty()) {
                        boolean added = false;
                        for (String member : players) {
                            if (isRealPlayerMember(member)) {
                                state.memberToTeam.put(member, teamName);
                                added = true;
                            }
                        }
                        if (added) {
                            state.dirty = true;
                        }
                    }
                }
                case REMOVE_ENTITIES -> {
                    Collection<String> players = wrapper.getPlayers();
                    if (players != null && !players.isEmpty()) {
                        boolean removed = false;
                        for (String member : players) {
                            if (member != null && state.memberToTeam.remove(member, teamName)) {
                                removed = true;
                            }
                        }
                        if (removed) {
                            state.dirty = true;
                        }
                    }
                }
            }
        }
    }

    private static boolean isRealPlayerMember(String member) {
        return member != null && !member.isEmpty() && member.indexOf('\u00A7') < 0;
    }

    private static boolean isFakeScoreboardMembers(Collection<String> members) {
        if (members == null || members.isEmpty()) {
            return false;
        }
        for (String m : members) {
            if (isRealPlayerMember(m)) {
                return false;
            }
        }
        return true;
    }

    private void flushDirtyStates() {
        if (!plugin.isBedrockTabList() || states.isEmpty()) {
            return;
        }
        tickCounter++;
        boolean periodicPingRefresh = (tickCounter % 20 == 0);
        boolean showPing = plugin.isTabListShowPing();

        for (Map.Entry<UUID, PlayerTabState> mapEntry : states.entrySet()) {
            UUID viewerUuid = mapEntry.getKey();
            PlayerTabState state = mapEntry.getValue();

            Player viewer = Bukkit.getPlayer(viewerUuid);
            if (viewer == null || !viewer.isOnline()) {
                states.remove(viewerUuid);
                continue;
            }

            List<BossBarOp> ops = null;
            synchronized (state) {
                if (!state.dirty) {
                    if (!periodicPingRefresh || !showPing || !hasPingBucketChanged(state)) {
                        continue;
                    }
                }
                state.dirty = false;

                Map<UUID, String> desired = buildDesiredBossBars(state, viewer, showPing);
                ops = diffBossBars(state.activeBossBars, desired);
            }

            if (ops != null && !ops.isEmpty()) {
                for (BossBarOp op : ops) {
                    if (op.remove) {
                        sendRemoveBossBar(viewer, op.uuid);
                    } else {
                        sendBossBarPayload(viewer, op.uuid, op.title, op.add);
                    }
                }
            }
        }
    }

    private static List<BossBarOp> diffBossBars(Map<UUID, String> active, Map<UUID, String> desired) {
        List<BossBarOp> ops = new ArrayList<>();
        // Remove obsolete slots
        Iterator<Map.Entry<UUID, String>> it = active.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, String> e = it.next();
            if (!desired.containsKey(e.getKey())) {
                ops.add(new BossBarOp(e.getKey(), null, false, true));
                it.remove();
            }
        }
        // Add or update changed slots
        for (Map.Entry<UUID, String> e : desired.entrySet()) {
            UUID id = e.getKey();
            String title = e.getValue();
            String prev = active.get(id);
            if (prev == null) {
                active.put(id, title);
                ops.add(new BossBarOp(id, title, true, false));
            } else if (!prev.equals(title)) {
                active.put(id, title);
                ops.add(new BossBarOp(id, title, false, false));
            }
        }
        return ops;
    }

    private Map<UUID, String> buildDesiredBossBars(PlayerTabState state, Player viewer, boolean showPing) {
        Map<UUID, String> desired = new LinkedHashMap<>();

        List<TabEntry> listed = new ArrayList<>();
        for (TabEntry entry : state.entries.values()) {
            if (entry.listed && (entry.displayName != null || entry.username != null)) {
                listed.add(entry);
            }
        }

        boolean hasHeader = state.header != null && !state.header.isBlank();
        boolean hasFooter = state.footer != null && !state.footer.isBlank();
        if (!hasHeader && !hasFooter && listed.isEmpty()) {
            return desired;
        }

        // 1. Header BossBars (1 BossBar per line -> exact 9px Java lineHeight, preserving trailing
        //    blank lines before player rows so Header -> Row1 matches Java PlayerTabOverlay 1:1)
        List<String> headerLines = hasHeader
                ? splitSectionIntoFixedLines(compactLegacyCodes(trimLeadingNewlines(state.header)), HEADER_LINE_MARKERS.length)
                : List.of();
        List<String> footerLines = hasFooter
                ? splitSectionIntoFixedLines(compactLegacyCodes(trimTrailingNewlines(state.footer)), FOOTER_LINE_MARKERS.length)
                : List.of();

        // Keep total BossBars within ui/hud_screen.json's 30-slot collection range when many rows are active.
        int shownForBudget = Math.min(listed.size(), MAX_JAVA_TAB_PLAYERS);
        int colsForBudget = Math.min(MAX_COLUMNS, Math.max(1, (shownForBudget + MAX_ROWS_PER_COL - 1) / MAX_ROWS_PER_COL));
        int plannedRows = listed.isEmpty() ? 0 : (shownForBudget + colsForBudget - 1) / colsForBudget;
        int budget = Math.max(0, MAX_HUD_BOSS_BARS - plannedRows);
        while (headerLines.size() + footerLines.size() > budget) {
            if (mergeLastPair(footerLines)) {
                continue;
            }
            if (mergeLastPair(headerLines)) {
                continue;
            }
            break;
        }

        for (int i = 0; i < headerLines.size(); i++) {
            String line = headerLines.get(i);
            String payload = isVisiblyBlankLine(line) ? " " : line;
            desired.put(slotUuid(SLOT_HEADER_BASE + i), TAB_MARKER + HEADER_LINE_MARKERS[i] + payload);
        }

        // 2. Player Row BossBars (1 BossBar per player row -> dedicated Java translucent highlight bar + zero truncation)
        if (!listed.isEmpty()) {
            // Pre-resolve exact sort key & listOrder per player (NEZNAMY TAB SortingManager -> TEAMS -> Scoreboard)
            Map<UUID, String> sortKeys = new HashMap<>(listed.size() * 2);
            Map<UUID, Integer> sortOrders = new HashMap<>(listed.size() * 2);
            for (TabEntry e : listed) {
                sortKeys.put(e.profileId, resolveSortTeamKey(state, viewer, e));
                sortOrders.put(e.profileId, resolveEffectiveListOrder(e));
            }
            // Exact Java Edition PlayerTabOverlay comparator:
            //   1. Non-spectators before Spectators
            //   2. listOrder descending (Java 1.21.2+)
            //   3. Scoreboard / TAB sorting team name ascending (exact case-sensitive ASCII order)
            //   4. Player username ascending (case-insensitive)
            listed.sort(Comparator
                    .comparingInt((TabEntry e) -> e.gameMode == GameMode.SPECTATOR ? 1 : 0)
                    .thenComparingInt(e -> -sortOrders.getOrDefault(e.profileId, 0))
                    .thenComparing(e -> sortKeys.getOrDefault(e.profileId, ""))
                    .thenComparing(e -> e.username != null ? e.username : "", String.CASE_INSENSITIVE_ORDER));

            int shown = Math.min(listed.size(), MAX_JAVA_TAB_PLAYERS);
            int cols = Math.min(MAX_COLUMNS, Math.max(1, (shown + MAX_ROWS_PER_COL - 1) / MAX_ROWS_PER_COL));
            int rows = (shown + cols - 1) / cols;

            String[] entryNames = new String[shown];
            int[] entryWidths = new int[shown];
            int maxEntryWidth = 0;
            for (int i = 0; i < shown; i++) {
                TabEntry e = listed.get(i);
                String rowName = compactLegacyCodes(resolveRowDisplayName(state, e));
                if (e.gameMode == GameMode.SPECTATOR) {
                    rowName = applySpectatorItalic(rowName);
                }
                entryNames[i] = rowName;
                int w = estimateVisiblePixelWidth(rowName);
                entryWidths[i] = w;
                if (w > maxEntryWidth) {
                    maxEntryWidth = w;
                }
            }

            // Pack entries into exact Java Edition column-major layout (top-to-bottom per column, left-to-right)
            for (int r = 0; r < rows; r++) {
                StringBuilder row = new StringBuilder(128);
                String rowMarker = r < ROW_LINE_MARKERS.length ? ROW_LINE_MARKERS[r] : String.valueOf(SECTION_ROW);
                row.append(TAB_MARKER).append(rowMarker);
                for (int c = 0; c < cols; c++) {
                    int idx = c * rows + r;
                    if (idx >= shown) {
                        break;
                    }
                    if (c > 0) {
                        row.append("§r   ");
                    }
                    TabEntry e = listed.get(idx);
                    String entryText = entryNames[idx];
                    if (cols == 1) {
                        // Replace leading 2D-UI nether_star glyph (\u9D46) with the 8px invisible spacer (\u9B0C)
                        // so ui/hud_screen.json renders the exact native 16x16 Mojang PNG (immune to smoothstep).
                        entryText = replaceLeadingNetherStarWithSpacer(entryText);
                    }
                    row.append(entryText);
                    if (showPing) {
                        int liveLatency = resolveLiveLatency(e);
                        char glyph = pingGlyph(liveLatency);
                        e.lastPingGlyph = glyph;
                        if (cols == 1) {
                            // Single-column mode: ui/hud_screen.json anchors ping_0..5 pixel-flush to top_right
                            // with ZERO space-padding drift across rows!
                            row.append(glyph);
                        } else {
                            int diffPx = maxEntryWidth - entryWidths[idx];
                            int padSpaces = 1 + Math.max(0, (diffPx + 2) / 4);
                            row.append("§r");
                            for (int s = 0; s < padSpaces; s++) {
                                row.append(' ');
                            }
                            row.append("§f").append(glyph);
                        }
                    } else if (c + 1 < cols) {
                        int diffPx = maxEntryWidth - entryWidths[idx];
                        int padSpaces = Math.max(0, (diffPx + 2) / 4);
                        row.append("§r");
                        for (int s = 0; s < padSpaces; s++) {
                            row.append(' ');
                        }
                    }
                }
                desired.put(slotUuid(SLOT_ROW_BASE + r), row.toString());
            }
        }

        // 3. Footer BossBars (1 BossBar per line -> exact 9px Java lineHeight, preserving leading
        //    blank lines after player rows, isolating §o italic lines, and locking order top-to-bottom)
        for (int i = 0; i < footerLines.size(); i++) {
            String line = footerLines.get(i);
            String payload = isVisiblyBlankLine(line) ? " " : line;
            desired.put(slotUuid(SLOT_FOOTER_BASE + i), TAB_MARKER + FOOTER_LINE_MARKERS[i] + payload);
        }

        return desired;
    }

    private static List<String> splitSectionIntoFixedLines(String text, int maxSlots) {
        List<String> linesOut = new ArrayList<>();
        if (text == null || text.isEmpty() || maxSlots <= 0) {
            return linesOut;
        }
        String normalized = text.replace("\r", "");
        String[] rawLines = normalized.split("\n", -1);
        for (int i = 0; i < rawLines.length; i++) {
            String line = rawLines[i];
            if (line.length() > MAX_CHUNK_CHARS) {
                line = line.substring(0, MAX_CHUNK_CHARS);
            }
            if (linesOut.size() < maxSlots) {
                linesOut.add(line);
            } else {
                int lastIdx = maxSlots - 1;
                String prev = linesOut.get(lastIdx);
                String merged = prev + "\n" + line;
                if (merged.length() <= MAX_CHUNK_CHARS) {
                    linesOut.set(lastIdx, merged);
                }
            }
        }
        return linesOut;
    }

    private static boolean mergeLastPair(List<String> lines) {
        if (lines.size() <= 1) {
            return false;
        }
        int last = lines.size() - 1;
        String tail = lines.remove(last);
        int prev = lines.size() - 1;
        String merged = lines.get(prev) + "\n" + tail;
        if (merged.length() > MAX_CHUNK_CHARS) {
            merged = merged.substring(0, MAX_CHUNK_CHARS);
        }
        lines.set(prev, merged);
        return true;
    }

    private static boolean isVisiblyBlankLine(String line) {
        if (line == null || line.isEmpty()) {
            return true;
        }
        int len = line.length();
        for (int i = 0; i < len; i++) {
            char c = line.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                i++;
                continue;
            }
            if (!Character.isWhitespace(c)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Removes redundant repeated legacy § color/reset codes emitted per-character by Adventure's
     * LegacyComponentSerializer on gradients (cuts BossBar payload length by ~50-65%).
     */
    private static String compactLegacyCodes(String text) {
        if (text == null || text.indexOf('\u00A7') < 0) {
            return text;
        }
        int len = text.length();
        StringBuilder out = new StringBuilder(len);
        char activeColor = 0;
        boolean bold = false;
        boolean italic = false;
        boolean obf = false;

        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\n') {
                out.append('\n');
                activeColor = 0;
                bold = false;
                italic = false;
                obf = false;
                i++;
                continue;
            }
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'r') {
                    if (activeColor != 0 || bold || italic || obf) {
                        out.append("\u00A7r");
                        activeColor = 0;
                        bold = false;
                        italic = false;
                        obf = false;
                    }
                    i += 2;
                    continue;
                }
                if (RgbGlyphMapper.isBedrockColorCode(code)) {
                    if (activeColor != code || bold || italic || obf) {
                        // Emit §r before the color code when leaving §o/§k so shadow_base
                        // (which strips §0..§v color codes) cleanly terminates italic/obfuscated.
                        if (italic || obf) {
                            out.append("\u00A7r");
                        }
                        out.append('\u00A7').append(code);
                        activeColor = code;
                        bold = false;
                        italic = false;
                        obf = false;
                    }
                    i += 2;
                    continue;
                }
                if (code == 'l') {
                    if (!bold) {
                        out.append("\u00A7l");
                        bold = true;
                    }
                    i += 2;
                    continue;
                }
                if (code == 'o') {
                    if (!italic) {
                        out.append("\u00A7o");
                        italic = true;
                    }
                    i += 2;
                    continue;
                }
                if (code == 'k') {
                    if (!obf) {
                        out.append("\u00A7k");
                        obf = true;
                    }
                    i += 2;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static String resolveRowDisplayName(PlayerTabState state, TabEntry entry) {
        if (entry.displayName != null && !entry.displayName.isEmpty()) {
            return entry.displayName;
        }
        String name = entry.username != null ? entry.username : "Player";
        String teamName = state.memberToTeam.get(name);
        if (teamName != null) {
            TeamData team = state.teams.get(teamName);
            if (team != null) {
                StringBuilder sb = new StringBuilder(64);
                if (team.prefix != null && !team.prefix.isEmpty()) {
                    sb.append(team.prefix);
                }
                if (team.colorCode != null && !team.colorCode.isEmpty()) {
                    sb.append(team.colorCode);
                }
                sb.append(name);
                if (team.suffix != null && !team.suffix.isEmpty()) {
                    sb.append(team.suffix);
                }
                return sb.toString();
            }
        }
        return "§f" + name;
    }

    private static String replaceLeadingNetherStarWithSpacer(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int i = 0;
        int len = text.length();
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                i += 2;
                continue;
            }
            if (c == ' ' || c == '\u200C' || c == '\u200D' || c == '\u200B' || c == '\uFEFF') {
                i++;
                continue;
            }
            break;
        }
        if (i < len) {
            char c = text.charAt(i);
            if (c == '\u9D46' || c == '\u9C46' || c == '\u9E46' || c == '\u9F46') {
                return text.substring(0, i) + '\u9B0C' + text.substring(i + 1);
            }
        }
        return text;
    }

    private static int estimateVisiblePixelWidth(String legacyText) {
        if (legacyText == null || legacyText.isEmpty()) {
            return 0;
        }
        int width = 0;
        boolean bold = false;
        int len = legacyText.length();
        for (int i = 0; i < len; i++) {
            char c = legacyText.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(legacyText.charAt(i + 1));
                if (code == 'l') {
                    bold = true;
                } else if (code == 'r' || RgbGlyphMapper.isBedrockColorCode(code)) {
                    bold = false;
                }
                i++;
                continue;
            }
            if (c == '\u200C' || c == '\u200D' || c == '\u200B' || c == '\uFEFF' || c == TAB_MARKER
                    || c == SECTION_HEADER || c == SECTION_ROW || c == SECTION_FOOTER || c == '\u2064'
                    || (c >= '\u9B90' && c <= '\u9B97')) {
                continue;
            }
            // Mojang 16x16 item sprites & emojis render at 8px UI width
            if (c >= 0x8600 && c <= 0x9FFF) {
                width += 8;
                continue;
            }
            int cw = switch (c) {
                case 'i', '!', ':', ';', '.', ',', '|', '\'' -> 2;
                case 'l', '`' -> 3;
                case ' ', 't', 'I', '[', ']', '"', '*' -> 4;
                case 'f', 'k', '<', '>', '(', ')', '{', '}' -> 5;
                default -> 6;
            };
            width += bold ? (cw + 1) : cw;
        }
        return width;
    }

    private int resolveEffectiveListOrder(TabEntry entry) {
        if (entry.listOrder != 0) {
            return entry.listOrder;
        }
        Integer globalById = globalListOrder.get(entry.profileId);
        if (globalById != null) {
            return globalById;
        }
        if (entry.username != null) {
            Integer globalByName = globalNameToListOrder.get(entry.username);
            if (globalByName != null) {
                return globalByName;
            }
        }
        return 0;
    }

    private String resolveSortTeamKey(PlayerTabState state, Player viewer, TabEntry entry) {
        // 1. NEZNAMY TAB SortingManager (works even when TAB disables scoreboard-teams for Bedrock viewers!)
        String tabSort = resolveNeznamyTabTeamName(entry.profileId);
        if (tabSort != null && !tabSort.isEmpty()) {
            return tabSort;
        }
        // 2. Per-viewer TEAMS packet
        if (entry.username != null) {
            String pktTeam = state.memberToTeam.get(entry.username);
            if (pktTeam != null && !pktTeam.isEmpty()) {
                return pktTeam;
            }
            // 3. Mirrored Java viewers' TEAMS packet (works on Proxy & when TAB skips Bedrock teams!)
            String globalTeam = globalMemberToTeam.get(entry.username);
            if (globalTeam != null && !globalTeam.isEmpty()) {
                return globalTeam;
            }
            // 4. Viewer scoreboard team fallback (per-player scoreboard)
            if (viewer != null) {
                try {
                    var viewerSb = viewer.getScoreboard();
                    if (viewerSb != null) {
                        var team = viewerSb.getEntryTeam(entry.username);
                        if (team != null && team.getName() != null && !team.getName().isEmpty()) {
                            return team.getName();
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            // 5. Bukkit main scoreboard team fallback
            try {
                var sbMgr = Bukkit.getScoreboardManager();
                if (sbMgr != null) {
                    var team = sbMgr.getMainScoreboard().getEntryTeam(entry.username);
                    if (team != null && team.getName() != null && !team.getName().isEmpty()) {
                        return team.getName();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        // 6. LuckPerms primary group weight fallback (works even right after PlugMan reload!)
        Integer lpWeight = resolveLuckPermsWeight(entry.profileId);
        if (lpWeight != null) {
            long inverted = (long) Integer.MAX_VALUE - lpWeight;
            return String.format(java.util.Locale.ROOT, "lp_%010d", Math.max(0L, inverted));
        }
        return "\uFFFF";
    }

    public String getTabSortDebugSummary() {
        String apiState = (tabApiGetInstance != null && tabApiGetSortingManager != null) ? "TAB-API" : "packets";
        String lpState = lpProviderGet != null ? "LP-ON" : "LP-OFF";
        if (states.isEmpty()) {
            return "src=" + apiState + "+" + lpState + ", viewers=0, globalTeams=" + globalMemberToTeam.size() + ", globalOrd=" + globalListOrder.size();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("src=").append(apiState).append("+").append(lpState)
                .append(", gTeams=").append(globalMemberToTeam.size())
                .append(", gOrd=").append(globalListOrder.size());
        Map.Entry<UUID, PlayerTabState> first = states.entrySet().iterator().next();
        Player viewer = Bukkit.getPlayer(first.getKey());
        PlayerTabState st = first.getValue();
        synchronized (st) {
            List<TabEntry> listed = new ArrayList<>();
            for (TabEntry e : st.entries.values()) {
                if (e.listed) {
                    listed.add(e);
                }
            }
            listed.sort(Comparator
                    .comparingInt((TabEntry e) -> e.gameMode == GameMode.SPECTATOR ? 1 : 0)
                    .thenComparingInt(e -> -resolveEffectiveListOrder(e))
                    .thenComparing(e -> resolveSortTeamKey(st, viewer, e))
                    .thenComparing(e -> e.username != null ? e.username : "", String.CASE_INSENSITIVE_ORDER));
            int limit = Math.min(listed.size(), 6);
            sb.append(" | ");
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append(", ");
                TabEntry e = listed.get(i);
                String t = resolveSortTeamKey(st, viewer, e);
                if ("\uFFFF".equals(t)) t = "none";
                sb.append(e.username != null ? e.username : "?")
                        .append("[o=").append(resolveEffectiveListOrder(e))
                        .append(",t=").append(t)
                        .append(e.gameMode == GameMode.SPECTATOR ? ",spec" : "")
                        .append("]");
            }
        }
        return sb.toString();
    }

    /**
     * Audits every active Tab List player row for the first online Bedrock viewer:
     * verifies ordered row markers, checks for raw §l/§L leaks (which desync shadow width),
     * and reports 24-bit JSON UI color markers (\u9B90..\u9B97) and shadow sync status.
     */
    public String getTabRowColorAndShadowAudit() {
        if (states.isEmpty()) {
            return "viewers=0 (join with Bedrock to audit live Tab rows)";
        }
        Map.Entry<UUID, PlayerTabState> first = states.entrySet().iterator().next();
        PlayerTabState st = first.getValue();
        StringBuilder sb = new StringBuilder();
        synchronized (st) {
            int rowCount = 0;
            int boldLeaks = 0;
            int orderOk = 0;
            int italicLines = 0;
            int italicBleeds = 0;
            for (Map.Entry<UUID, String> e : st.activeBossBars.entrySet()) {
                String payload = e.getValue();
                if (payload == null) {
                    continue;
                }
                if (payload.indexOf("\u00A7o") >= 0 || payload.indexOf("\u00A7O") >= 0) {
                    italicLines++;
                    if (hasUnresetItalicColorTransition(payload)) {
                        italicBleeds++;
                    }
                }
                if (payload.indexOf(SECTION_ROW) < 0) {
                    continue;
                }
                int rowIdx = -1;
                for (int r = 0; r < ROW_LINE_MARKERS.length; r++) {
                    if (payload.contains(ROW_LINE_MARKERS[r])) {
                        rowIdx = r;
                        break;
                    }
                }
                if (rowIdx >= 0) orderOk++;
                boolean hasRawBold = payload.contains("\u00A7l") || payload.contains("\u00A7L");
                if (hasRawBold) boldLeaks++;
                String colorTag = "vanilla/glyph";
                for (int i = 0; i < payload.length(); i++) {
                    char c = payload.charAt(i);
                    if (c >= '\u9B90' && c <= '\u9B97') {
                        colorTag = String.format(java.util.Locale.ROOT, "24bit(\\u%04X)", (int) c);
                        break;
                    }
                }
                boolean hasBakedBold = false;
                for (int i = 0; i < payload.length(); i++) {
                    char c = payload.charAt(i);
                    if (c >= '\u1421' && c <= '\u147E') {
                        hasBakedBold = true;
                        break;
                    }
                }
                if (rowCount < 6) {
                    if (rowCount > 0) sb.append(" | ");
                    sb.append("r").append(rowIdx >= 0 ? rowIdx : "?")
                            .append("[").append(colorTag)
                            .append(",bakedBold=").append(hasBakedBold)
                            .append(",rawBoldLeak=").append(hasRawBold)
                            .append("]");
                }
                rowCount++;
            }
            String status = (rowCount > 0 && boldLeaks == 0 && italicBleeds == 0 && orderOk == rowCount)
                    ? "[PASS]" : (rowCount == 0 ? "[NO_ROWS]" : "[ISSUE!]");
            return status + " rows=" + rowCount + " ordered=" + orderOk + "/" + rowCount
                    + " rawBoldLeaks=" + boldLeaks
                    + " italicLines=" + italicLines + " italicBleeds=" + italicBleeds
                    + (sb.length() > 0 ? " | " + sb : "");
        }
    }

    /**
     * Applies Java Edition spectator italic styling across the entire player row so every colored
     * segment stays italic (matching {@code PlayerTabOverlay}) and never triggers italic shadow bleed.
     */
    private static String applySpectatorItalic(String text) {
        if (text == null || text.isEmpty()) {
            return "\u00A77\u00A7o";
        }
        int len = text.length();
        StringBuilder out = new StringBuilder(len + 16);
        int i = 0;
        // Preserve leading color code if present, otherwise default to §7 (Java spectator gray)
        if (len >= 2 && text.charAt(0) == '\u00A7' && RgbGlyphMapper.isBedrockColorCode(Character.toLowerCase(text.charAt(1)))) {
            out.append('\u00A7').append(Character.toLowerCase(text.charAt(1))).append("\u00A7o");
            i = 2;
        } else {
            out.append("\u00A77\u00A7o");
        }
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'o') {
                    // Already italic — skip redundant §o
                    i += 2;
                    continue;
                }
                if (code == 'r' || RgbGlyphMapper.isBedrockColorCode(code)) {
                    out.append('\u00A7').append(code).append("\u00A7o");
                    i += 2;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static boolean hasUnresetItalicColorTransition(String text) {
        boolean inItalic = false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                inItalic = false;
                continue;
            }
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'o') {
                    inItalic = true;
                } else if (code == 'r') {
                    inItalic = false;
                } else if (inItalic && RgbGlyphMapper.isBedrockColorCode(code)) {
                    // If the color code is immediately followed by §o (e.g. colored spectator row),
                    // both main_lbl and shadow_base stay italic continuously (zero desync!).
                    boolean reopensItalic = (i + 3 < len)
                            && text.charAt(i + 2) == '\u00A7'
                            && Character.toLowerCase(text.charAt(i + 3)) == 'o';
                    if (!reopensItalic) {
                        return true;
                    }
                }
                i++;
            }
        }
        return false;
    }

    private String resolveNeznamyTabTeamName(UUID profileId) {
        if (profileId == null) {
            return null;
        }
        if (!tabApiChecked) {
            tabApiChecked = true;
            try {
                Class<?> tabApiClass = Class.forName("me.neznamy.tab.api.TabAPI");
                Class<?> tabPlayerClass = Class.forName("me.neznamy.tab.api.TabPlayer");
                tabApiGetInstance = tabApiClass.getMethod("getInstance");
                tabApiGetPlayer = tabApiClass.getMethod("getPlayer", UUID.class);
                tabApiGetSortingManager = tabApiClass.getMethod("getSortingManager");
                Class<?> sortingClass = tabApiGetSortingManager.getReturnType();
                try {
                    sortingGetForcedTeamName = sortingClass.getMethod("getForcedTeamName", tabPlayerClass);
                } catch (NoSuchMethodException ignored) {
                }
                try {
                    sortingGetOriginalTeamName = sortingClass.getMethod("getOriginalTeamName", tabPlayerClass);
                } catch (NoSuchMethodException ignored) {
                }
            } catch (Throwable ignored) {
                // NEZNAMY TAB not installed
            }
        }
        if (tabApiGetInstance == null || tabApiGetPlayer == null || tabApiGetSortingManager == null) {
            return null;
        }
        try {
            Object api = tabApiGetInstance.invoke(null);
            if (api == null) return null;
            Object sorting = tabApiGetSortingManager.invoke(api);
            if (sorting == null) return null;
            Object tabPlayer = tabApiGetPlayer.invoke(api, profileId);
            if (tabPlayer == null) return null;
            if (sortingGetForcedTeamName != null) {
                Object forced = sortingGetForcedTeamName.invoke(sorting, tabPlayer);
                if (forced instanceof String s && !s.isEmpty()) {
                    return s;
                }
            }
            if (sortingGetOriginalTeamName != null) {
                Object orig = sortingGetOriginalTeamName.invoke(sorting, tabPlayer);
                if (orig instanceof String s && !s.isEmpty()) {
                    return s;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private Integer resolveLuckPermsWeight(UUID profileId) {
        if (profileId == null) {
            return null;
        }
        if (!lpApiChecked) {
            lpApiChecked = true;
            try {
                Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
                lpProviderGet = providerClass.getMethod("get");
                Class<?> lpClass = lpProviderGet.getReturnType();
                lpGetUserManager = lpClass.getMethod("getUserManager");
                lpGetGroupManager = lpClass.getMethod("getGroupManager");
                Class<?> userMgrClass = lpGetUserManager.getReturnType();
                Class<?> groupMgrClass = lpGetGroupManager.getReturnType();
                lpUserManagerGetUser = userMgrClass.getMethod("getUser", UUID.class);
                lpUserGetPrimaryGroup = Class.forName("net.luckperms.api.model.user.User").getMethod("getPrimaryGroup");
                lpGroupManagerGetGroup = groupMgrClass.getMethod("getGroup", String.class);
                lpGroupGetWeight = Class.forName("net.luckperms.api.model.group.Group").getMethod("getWeight");
            } catch (Throwable ignored) {
                lpProviderGet = null;
            }
        }
        if (lpProviderGet == null || lpUserManagerGetUser == null || lpGroupManagerGetGroup == null || lpGroupGetWeight == null) {
            return null;
        }
        try {
            Object lp = lpProviderGet.invoke(null);
            if (lp == null) return null;
            Object userMgr = lpGetUserManager.invoke(lp);
            Object groupMgr = lpGetGroupManager.invoke(lp);
            if (userMgr == null || groupMgr == null) return null;
            Object user = lpUserManagerGetUser.invoke(userMgr, profileId);
            if (user == null) return null;
            Object primaryGroup = lpUserGetPrimaryGroup.invoke(user);
            if (!(primaryGroup instanceof String groupName) || groupName.isEmpty()) return null;
            Object group = lpGroupManagerGetGroup.invoke(groupMgr, groupName);
            if (group == null) return null;
            Object weightObj = lpGroupGetWeight.invoke(group);
            if (weightObj instanceof java.util.OptionalInt oi) {
                return oi.isPresent() ? oi.getAsInt() : 0;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int resolveLiveLatency(TabEntry entry) {
        if (entry.profileId != null) {
            Player online = Bukkit.getPlayer(entry.profileId);
            if (online != null && online.isOnline()) {
                int ping = online.getPing();
                if (ping >= 0) {
                    return ping;
                }
            }
        }
        return entry.latency;
    }

    private static char pingGlyph(int latencyMs) {
        if (latencyMs < 0) return PING_UNKNOWN;
        if (latencyMs < 150) return PING_5;
        if (latencyMs < 300) return PING_4;
        if (latencyMs < 600) return PING_3;
        if (latencyMs < 1000) return PING_2;
        return PING_1;
    }

    private static boolean hasPingBucketChanged(PlayerTabState state) {
        for (TabEntry entry : state.entries.values()) {
            if (!entry.listed) {
                continue;
            }
            char nextGlyph = pingGlyph(resolveLiveLatency(entry));
            if (entry.lastPingGlyph != nextGlyph) {
                return true;
            }
        }
        return false;
    }

    private void sendBossBarPayload(Player viewer, UUID barUuid, String payload, boolean add) {
        try {
            WrapperPlayServerBossBar packet;
            if (add) {
                packet = new WrapperPlayServerBossBar(barUuid, WrapperPlayServerBossBar.Action.ADD);
                packet.setTitle(Component.text(payload));
                packet.setHealth(1.0f);
                packet.setColor(BossBar.Color.PURPLE);
                packet.setOverlay(BossBar.Overlay.PROGRESS);
                packet.setFlags(EnumSet.noneOf(BossBar.Flag.class));
            } else {
                packet = new WrapperPlayServerBossBar(barUuid, WrapperPlayServerBossBar.Action.UPDATE_TITLE);
                packet.setTitle(Component.text(payload));
            }
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(viewer, packet);
        } catch (Throwable ignored) {
        }
    }

    private void sendRemoveBossBar(Player viewer, UUID barUuid) {
        try {
            WrapperPlayServerBossBar packet = new WrapperPlayServerBossBar(
                    barUuid,
                    WrapperPlayServerBossBar.Action.REMOVE
            );
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(viewer, packet);
        } catch (Throwable ignored) {
        }
    }

    private static String serializeOrEmpty(Component component) {
        if (component == null) {
            return "";
        }
        String raw = LEGACY.serialize(component);
        return raw.replace(String.valueOf(TAB_MARKER), "")
                .replace(String.valueOf(SECTION_HEADER), "")
                .replace(String.valueOf(SECTION_ROW), "")
                .replace(String.valueOf(SECTION_FOOTER), "")
                .replace("\u2064", "")
                .replace("\u200B", "")
                .replace("\uFEFF", "")
                .replace("\u200C", "")
                .replace("\u200D", "");
    }

    private static String trimLeadingNewlines(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && (text.charAt(start) == '\n' || text.charAt(start) == '\r')) {
            start++;
        }
        return text.substring(start, end);
    }

    private static String trimTrailingNewlines(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) {
            end--;
        }
        return text.substring(0, end);
    }

    private static String namedColorToLegacy(NamedTextColor color) {
        if (color == null) return "";
        if (color == NamedTextColor.BLACK) return "§0";
        if (color == NamedTextColor.DARK_BLUE) return "§1";
        if (color == NamedTextColor.DARK_GREEN) return "§2";
        if (color == NamedTextColor.DARK_AQUA) return "§3";
        if (color == NamedTextColor.DARK_RED) return "§4";
        if (color == NamedTextColor.DARK_PURPLE) return "§5";
        if (color == NamedTextColor.GOLD) return "§6";
        if (color == NamedTextColor.GRAY) return "§7";
        if (color == NamedTextColor.DARK_GRAY) return "§8";
        if (color == NamedTextColor.BLUE) return "§9";
        if (color == NamedTextColor.GREEN) return "§a";
        if (color == NamedTextColor.AQUA) return "§b";
        if (color == NamedTextColor.RED) return "§c";
        if (color == NamedTextColor.LIGHT_PURPLE) return "§d";
        if (color == NamedTextColor.YELLOW) return "§e";
        if (color == NamedTextColor.WHITE) return "§f";
        return "";
    }

    private record BossBarOp(UUID uuid, String title, boolean add, boolean remove) {
    }

    private static final class PlayerTabState {
        String header = "";
        String footer = "";
        final Map<UUID, TabEntry> entries = new HashMap<>();
        final Map<String, TeamData> teams = new HashMap<>();
        final Map<String, String> memberToTeam = new HashMap<>();
        final Map<UUID, String> activeBossBars = new LinkedHashMap<>();
        boolean dirty = false;
    }

    private static final class TabEntry {
        final UUID profileId;
        String username;
        String displayName;
        boolean listed = true;
        int latency = 0;
        char lastPingGlyph = 0;
        int listOrder = 0;
        GameMode gameMode = GameMode.SURVIVAL;

        TabEntry(UUID profileId) {
            this.profileId = profileId;
        }
    }

    private static final class TeamData {
        final String name;
        String prefix = "";
        String suffix = "";
        String colorCode = "";

        TeamData(String name) {
            this.name = name;
        }
    }
}
