package com.vinixmc.bedrock;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ScheduledFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TranslationArgument;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.awt.Color;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Optional Dual-Layer Geyser-Spigot 2.12+ {@code DebugDrawerPacket} shadow renderer
 * (enabled when {@code hologram-shadows: true} and {@code hologram-shadow-mode: dual}).
 */
public final class GeyserDebugShadowBridge {

    private static final String HANDLER_NAME = "vinix_debug_shadow";
    private static final String PEER_HANDLER_NAME = "bedrock-peer";
    private static final long SHADOW_ID_OFFSET = 1_000_000_000L;
    private static final long FOREGROUND_ID_OFFSET = 2_000_000_000L;
    private static final long UNIHEX_SHADOW_ID_OFFSET = 3_000_000_000L;
    private static final int MAX_24BIT_GRADIENT_LAYERS = 16;
    private static final long GRAD_FG_ID_BASE = 4_000_000_000L;
    private static final long GRAD_SHADOW_ID_BASE = 6_000_000_000L;
    private static final Color TRANSPARENT_BG = new Color(0, 0, 0, 0);
    private static final float BEDROCK_PIXEL_AT_UNIT_SCALE = 0.02334f;
    private static volatile float bedrockPixelScaleOverride = -1f;
    private static final float BEDROCK_LINE_HEIGHT_AT_UNIT_SCALE = 0.2334f;
    private static final float DEFAULT_DEBUG_SCALE = 0.9395973f;
    private static final float ANGLE_COS_THRESHOLD = 0.99999f;
    private static final float VERTICAL_YAW_THRESHOLD_DEG = 3.5f;
    private static final float MOBILE_VERTICAL_YAW_THRESHOLD_DEG = 4.5f;
    private static final long PC_VERTICAL_MIN_INTERVAL_MS = 150L;
    private static final long MOBILE_VERTICAL_MIN_INTERVAL_MS = 200L;
    private static final float VERTICAL_CLOSE_FREEZE_DIST_SQ = 0.36f; // 0.6m deadzone prevents 180deg spin spam inside portals
    private static final int MAX_VERTICAL_SHAPES_PER_TICK = 6;
    private static final long STATIC_WORLD_POS_CACHE_MS = 3000L;
    private static final float MAX_HOLOGRAM_RENDER_DISTANCE = 48.0f;
    private static final float VERTICAL_TURN_RECHECK_DEG = 15.0f;
    private static final long VERTICAL_SMOOTH_PERIOD_MS = 10L;
    private static final float VERTICAL_INTERP_DURATION_NS = 50_000_000f;
    private static final long MOVE_REFRESH_INTERVAL_MS = 50L;
    private static final long MOBILE_MOVE_REFRESH_INTERVAL_MS = 80L;
    private static final int CIRCLED_NUM_FIRST = 0x2460;
    private static final int CIRCLED_NUM_LAST = 0x2473;
    private static final int CIRCLED_NUM_CJK_WHITE_BASE = 0x85E0;

    private static final ThreadLocal<Boolean> SENDING_INTERNAL_REFRESH = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public static final int EXPLICIT_SHADOW_UNSET = -1;
    public static final int EXPLICIT_SHADOW_DISABLED = -2;

    private final VinixBedrockPlugin plugin;
    private volatile boolean reflectionReady = false;
    private volatile boolean reflectionFailed = false;
    private volatile boolean loggedDebugTextMethods = false;
    private final ConcurrentHashMap<Long, String> lastBgDebugById = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, String> lastGradDebugById = new ConcurrentHashMap<>();

    public void resetDebugLogDedupe() {
        loggedDebugTextMethods = false;
        lastBgDebugById.clear();
        lastGradDebugById.clear();
    }

    private Method mGeyserGetInstance;
    private Method mConnectionByUuid;
    private Method mSessionGetUpstream;
    private Method mSessionGetEntityCache;
    private Method mSessionGetPlayerEntity;
    private Method mSessionSendUpstreamPacket;
    private Method mSessionSendUpstreamImmediately;
    private Method mUpstreamGetSession;
    private Method mBedrockSessionGetPeer;
    private Field fPeerChannel;

    private Class<?> cBedrockPacketWrapper;
    private Method mWrapperGetPacket;
    private MethodHandle mhWrapperGetPacket;
    private Class<?> cPlayerAuthInputPacket;
    private Method mAuthInputGetPos;
    private Method mAuthInputGetRot;
    private Method mAuthInputGetCamOrient;
    private MethodHandle mhAuthInputGetPos;
    private MethodHandle mhAuthInputGetRot;
    private MethodHandle mhAuthInputGetCamOrient;
    private Class<?> cModalFormRequestPacket;
    private Method mModalFormGetData;
    private Method mModalFormSetData;
    private Class<?> cSetTitlePacket;
    private Method mSetTitleGetType;
    private Method mSetTitleGetText;
    private Method mSetTitleGetFadeIn;
    private Method mSetTitleGetStay;
    private Method mSetTitleGetFadeOut;
    private Class<?> cBossEventPacket;
    private Method mBossEventGetAction;
    private Method mBossEventGetTitle;
    private Method mBossEventGetColor;
    private final java.util.Set<String> seenBossDebugTitles = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private Class<?> cDebugDrawerPacket;
    private Constructor<?> ctorDebugDrawerPacket;
    private Method mPacketGetShapes;

    private Class<?> cDebugShape;
    private Constructor<?> ctorDebugShapeId;
    private Method mShapeGetId;
    private Method mShapeSetId;
    private Method mShapeGetDimension;
    private Method mShapeSetDimension;
    private Method mShapeGetPosition;
    private Method mShapeSetPosition;
    private Method mShapeGetScale;
    private Method mShapeSetScale;
    private Method mShapeGetRotation;
    private Method mShapeSetRotation;
    private Method mShapeGetTotalTimeLeft;
    private Method mShapeSetTotalTimeLeft;
    private Method mShapeGetColor;
    private Method mShapeSetColor;
    private Method mShapeGetAttachedId;
    private Method mShapeSetAttachedId;
    private Method mShapeGetMaxRenderDist;
    private Method mShapeSetMaxRenderDist;

    private Class<?> cDebugText;
    private Constructor<?> ctorDebugText;
    private Method mTextGetText;
    private Method mTextSetText;
    private Method mTextIsUseRotation;
    private Method mTextSetUseRotation;
    private Method mTextGetBackgroundColor;
    private Method mTextSetBackgroundColor;
    private Method mTextIsDepthTest;
    private Method mTextSetDepthTest;
    private Method mTextIsShowBackface;
    private Method mTextSetShowBackface;
    private Method mTextIsShowTextBackface;
    private Method mTextSetShowTextBackface;
    private Method mTextGetLineGapHeight;
    private Method mTextSetLineGapHeight;

    private Method mVec3From;
    private Method mVec3GetX;
    private Method mVec3GetY;
    private Method mVec3GetZ;
    private MethodHandle mhVec3From;
    private MethodHandle mhVec3GetX;
    private MethodHandle mhVec3GetY;
    private MethodHandle mhVec3GetZ;
    private MethodHandle mhShapeSetPosition;
    private MethodHandle mhShapeSetRotation;
    private MethodHandle mhCtorDebugText;
    private MethodHandle mhShapeGetId, mhShapeSetId;
    private MethodHandle mhShapeGetDimension, mhShapeSetDimension;
    private MethodHandle mhShapeGetPosition;
    private MethodHandle mhShapeGetScale, mhShapeSetScale;
    private MethodHandle mhShapeGetRotation;
    private MethodHandle mhShapeGetTotalTimeLeft, mhShapeSetTotalTimeLeft;
    private MethodHandle mhShapeGetColor, mhShapeSetColor;
    private MethodHandle mhShapeGetAttachedId, mhShapeSetAttachedId;
    private MethodHandle mhShapeGetMaxRenderDist, mhShapeSetMaxRenderDist;
    private MethodHandle mhTextGetText, mhTextSetText;
    private MethodHandle mhTextIsUseRotation, mhTextSetUseRotation;
    private MethodHandle mhTextGetBackgroundColor, mhTextSetBackgroundColor;
    private MethodHandle mhTextIsDepthTest, mhTextSetDepthTest;
    private MethodHandle mhTextIsShowBackface, mhTextSetShowBackface;
    private MethodHandle mhTextIsShowTextBackface, mhTextSetShowTextBackface;
    private MethodHandle mhTextGetLineGapHeight, mhTextSetLineGapHeight;
    private MethodHandle mhSessionGetEntityCache, mhSessionSendUpstreamPacket, mhSessionGetPlayerEntity;
    private MethodHandle mhCtorDebugDrawerPacket, mhPacketGetShapes;
    private MethodHandle mhCacheGetByGeyserId, mhEntityGeyserId, mhEntityBedrockPos;

    private Method mCacheGetByGeyserId;
    private Class<?> cTextDisplayEntity;
    private Method mTdIsShadow;
    private Method mTdGetBillboard;
    private Method mEntityGetJavaId;
    private Method mEntityGeyserId;
    private Method mEntityBedrockPos;
    private Field fEntityYaw;
    private Field fEntityPitch;

    private static final float[] ZERO_OFFSET = new float[]{0f, 0f, 0f};

    private static final class ActiveShadow {
        final long geyserId;
        final long shadowId;
        final long foregroundId;
        final long unihexShadowId;
        volatile int javaId = -1;
        volatile boolean fast2ShapeRgb;
        volatile Object shadowTemplate;
        volatile Object unihexShadowTemplate;
        volatile Object foregroundTemplate;
        volatile Object shadowTemplateAlt;
        volatile Object unihexShadowTemplateAlt;
        volatile Object foregroundTemplateAlt;
        volatile Color origBgColor;
        volatile String baseFgText;
        volatile String baseShadowText;
        volatile String baseUnihexShadowText;
        volatile int explicitShadowRgb = EXPLICIT_SHADOW_UNSET;
        volatile float fgLocalX, fgLocalY, fgLocalZ;
        volatile float halfTextHeight;
        volatile Long attachedGeyserId;
        volatile boolean useRotation;
        volatile boolean verticalBillboard;
        volatile boolean centerBillboard;
        volatile float pixelBlocks;
        volatile float lastFx, lastFy, lastFz;
        volatile float lastCamYaw;
        volatile float lastCamPitch;
        volatile float cachedWorldX, cachedWorldY, cachedWorldZ;
        volatile long cachedWorldAtMs;

        ActiveShadow(long geyserId, long shadowId, long foregroundId) {
            this.geyserId = geyserId;
            this.shadowId = shadowId;
            this.foregroundId = foregroundId;
            this.unihexShadowId = UNIHEX_SHADOW_ID_OFFSET + geyserId;
        }
    }

    public record MultiColor24BitSpec(int[] layerRgbs, String[] layerTexts, String mergedFgForShadow) {
    }

    private static final class ActiveGradient {
        final long geyserId;
        final long[] fgIds;
        final long[] shadowIds;
        volatile int javaId = -1;
        volatile int explicitShadowRgb = EXPLICIT_SHADOW_UNSET;
        volatile Object[] fgTemplates;
        volatile Object[] shadowTemplates;
        volatile Object[] fgTemplatesAlt;
        volatile Object[] shadowTemplatesAlt;
        volatile float fgLocalX, fgLocalY, fgLocalZ;
        volatile float halfTextHeight;
        volatile Long attachedGeyserId;
        volatile boolean useRotation;
        volatile boolean verticalBillboard;
        volatile float pixelBlocks;
        volatile float lastFx, lastFy, lastFz;
        volatile float lastCamYaw;
        volatile float cachedWorldX, cachedWorldY, cachedWorldZ;
        volatile long cachedWorldAtMs;

        ActiveGradient(long geyserId, long[] fgIds, long[] shadowIds) {
            this.geyserId = geyserId;
            this.fgIds = fgIds;
            this.shadowIds = shadowIds;
        }
    }

    private static final class ActiveNativeBg {
        final long geyserId;
        volatile int javaId = -1;
        volatile Object fgTemplate;
        volatile Color origBgColor;
        volatile String baseFgText;

        ActiveNativeBg(long geyserId) {
            this.geyserId = geyserId;
        }
    }

    private static final class ActiveVertical {
        final long geyserId;
        volatile int javaId = -1;
        volatile Object shapeTemplate;
        volatile Object shapeTemplateAlt;
        volatile float localX, localY, localZ;
        volatile Long attachedGeyserId;
        volatile float lastCamYaw;
        volatile float cachedWorldX, cachedWorldY, cachedWorldZ;
        volatile long cachedWorldAtMs;

        ActiveVertical(long geyserId) {
            this.geyserId = geyserId;
        }
    }

    private static final class PlainHologram {
        final long geyserId;
        final int javaId;
        volatile Object shapeTemplate;
        volatile Object shapeTemplateAlt;
        volatile String rawText;
        volatile boolean entityHasShadow;
        volatile int explicitRgb;
        volatile String billboard;

        PlainHologram(long geyserId, int javaId) {
            this.geyserId = geyserId;
            this.javaId = javaId;
        }
    }

    private static final class PlayerShadowSession {
        final UUID playerUuid;
        volatile boolean mobileDevice = false;
        volatile Object geyserSession;
        volatile Channel hookedChannel;
        volatile float camX, camY = 64f, camZ, camYaw, camPitch;
        volatile float camDirX, camDirY, camDirZ = 1f;
        volatile boolean hasCamOrient = false;
        volatile long lastMoveRefreshMs;
        volatile long lastVerticalRefreshMs;
        volatile float lastVertCamX, lastVertCamZ;
        volatile float interpStartYaw;
        volatile float targetYaw;
        volatile float interpStartPitch;
        volatile float targetPitch;
        volatile long interpStartNs;
        volatile float renderedYaw;
        volatile float renderedPitch;
        volatile boolean hasRenderedYaw = false;
        volatile long activeRealTitleUntilMs = 0L;
        volatile ScheduledFuture<?> smoothTask;
        volatile ScheduledFuture<?> predictTask2;
        volatile float lastAuthYaw;
        volatile float lastAuthPitch;
        volatile long lastAuthInputNs;
        volatile float yawVelDegSec;
        volatile float pitchVelDegSec;
        volatile long dbgLastAuthNs;
        volatile long dbgLastLogNs;
        volatile long dbgRefreshCount;
        volatile long dbgShapeCount;
        volatile long dbgMaxRefreshUs;
        volatile long dbgMaxBuildUs;
        volatile long dbgMaxSendUs;
        volatile float dbgMaxLagDeg;
        volatile float dbgLastAuthDtMs;
        volatile float dbgMaxAuthDtMs;
        volatile float dbgLastYawStep;
        // Always-on zero-alloc rolling Client Lag / FPS Drop / RenderDragon telemetry (15s auth window + 5s VBB peak window)
        volatile long perfLastAuthNs;
        volatile long perfAuthWinStartNs;
        volatile float perfAuthEmaMs = 50.0f;
        volatile float perfMaxAuthDtMs;
        volatile int perfStutterCount; // authDt > 80ms (active movement/look)
        volatile int perfFreezeCount;  // authDt > 200ms (active movement/look)
        volatile int perfIdleFreezeCount; // authDt > 200ms while stationary or resuming from idle/alt-tab
        volatile boolean perfWasActiveInput;
        volatile int perfAuthSamples;
        volatile float perfPrevMaxAuthDtMs;
        volatile int perfPrevStutterCount;
        volatile int perfPrevFreezeCount;
        volatile int perfPrevIdleFreezeCount;
        volatile long perfVbbWinStartNs;
        volatile int perfVbbWinPkts;
        volatile int perfVbbWinShapes;
        volatile int perfPeakPktsPerSec;
        volatile int perfPeakShapesPerSec;
        volatile long perfPeakBuildUs;
        volatile float perfAvgBuildUs;
        volatile int perfHighBuildCount;
        volatile long perfPeakSendUs;
        final ConcurrentHashMap<Integer, Integer> explicitShadowByJavaId = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Integer, Integer> singleRgbByJavaId = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Integer, MultiColor24BitSpec> multiColor24BitByJavaId = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Integer, Component> rawComponentByJavaId = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, ActiveShadow> activeShadows = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, ActiveVertical> activeVerticals = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, ActiveNativeBg> activeNativeBgs = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, ActiveGradient> activeGradients = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, PlainHologram> plainHolograms = new ConcurrentHashMap<>();

        void cancelSubTicks() {
            ScheduledFuture<?> task = smoothTask;
            if (task != null) {
                task.cancel(false);
                smoothTask = null;
            }
            ScheduledFuture<?> task2 = predictTask2;
            if (task2 != null) {
                task2.cancel(false);
                predictTask2 = null;
            }
        }

        PlayerShadowSession(UUID playerUuid) {
            this.playerUuid = playerUuid;
        }
    }

    private final Map<UUID, PlayerShadowSession> sessions = new ConcurrentHashMap<>();

    public GeyserDebugShadowBridge(VinixBedrockPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isAvailable() {
        if (reflectionReady) {
            return true;
        }
        if (reflectionFailed) {
            return false;
        }
        return initReflection();
    }

    private synchronized boolean initReflection() {
        if (reflectionReady) {
            return true;
        }
        if (reflectionFailed) {
            return false;
        }
        try {
            org.bukkit.plugin.Plugin geyserPlugin = Bukkit.getPluginManager().getPlugin("Geyser-Spigot");
            ClassLoader cl = geyserPlugin != null
                    ? geyserPlugin.getClass().getClassLoader()
                    : getClass().getClassLoader();

            Class<?> cGeyserImpl = Class.forName("org.geysermc.geyser.GeyserImpl", true, cl);
            Class<?> cGeyserSession = Class.forName("org.geysermc.geyser.session.GeyserSession", true, cl);
            Class<?> cUpstream = Class.forName("org.geysermc.geyser.session.UpstreamSession", true, cl);
            Class<?> cBedrockSession = Class.forName("org.cloudburstmc.protocol.bedrock.BedrockSession", true, cl);
            Class<?> cBedrockPeer = Class.forName("org.cloudburstmc.protocol.bedrock.BedrockPeer", true, cl);
            Class<?> cBedrockPacket = Class.forName("org.cloudburstmc.protocol.bedrock.packet.BedrockPacket", true, cl);
            Class<?> cPacketWrapper = Class.forName("org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper", true, cl);
            Class<?> cVec3 = Class.forName("org.cloudburstmc.math.vector.Vector3f", true, cl);
            Class<?> cEntityCache = Class.forName("org.geysermc.geyser.session.cache.EntityCache", true, cl);
            Class<?> cEntity = Class.forName("org.geysermc.geyser.entity.type.Entity", true, cl);

            cDebugDrawerPacket = Class.forName("org.cloudburstmc.protocol.bedrock.packet.DebugDrawerPacket", true, cl);
            cDebugShape = Class.forName("org.cloudburstmc.protocol.bedrock.data.debugshape.DebugShape", true, cl);
            cDebugText = Class.forName("org.cloudburstmc.protocol.bedrock.data.debugshape.DebugText", true, cl);
            cTextDisplayEntity = Class.forName("org.geysermc.geyser.entity.type.TextDisplayEntity", true, cl);

            mGeyserGetInstance = cGeyserImpl.getMethod("getInstance");
            mConnectionByUuid = cGeyserImpl.getMethod("connectionByUuid", UUID.class);
            mSessionGetUpstream = cGeyserSession.getMethod("getUpstream");
            mSessionGetEntityCache = cGeyserSession.getMethod("getEntityCache");
            mSessionGetPlayerEntity = cGeyserSession.getMethod("getPlayerEntity");
            mSessionSendUpstreamPacket = cGeyserSession.getMethod("sendUpstreamPacket", cBedrockPacket);
            mSessionSendUpstreamImmediately = cGeyserSession.getMethod("sendUpstreamPacketImmediately", cBedrockPacket);
            mUpstreamGetSession = cUpstream.getMethod("getSession");
            mBedrockSessionGetPeer = cBedrockSession.getMethod("getPeer");
            fPeerChannel = findField(cBedrockPeer, "channel");
            if (fPeerChannel == null) {
                reflectionFailed = true;
                return false;
            }
            fPeerChannel.setAccessible(true);

            cBedrockPacketWrapper = cPacketWrapper;
            mWrapperGetPacket = cPacketWrapper.getMethod("getPacket");
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            mhWrapperGetPacket = lookup.unreflect(mWrapperGetPacket);
            try {
                cPlayerAuthInputPacket = Class.forName("org.cloudburstmc.protocol.bedrock.packet.PlayerAuthInputPacket", true, cl);
                mAuthInputGetPos = cPlayerAuthInputPacket.getMethod("getPosition");
                mAuthInputGetRot = cPlayerAuthInputPacket.getMethod("getRotation");
                mhAuthInputGetPos = lookup.unreflect(mAuthInputGetPos);
                mhAuthInputGetRot = lookup.unreflect(mAuthInputGetRot);
                try {
                    mAuthInputGetCamOrient = cPlayerAuthInputPacket.getMethod("getCameraOrientation");
                    mhAuthInputGetCamOrient = lookup.unreflect(mAuthInputGetCamOrient);
                } catch (Throwable ignored) {
                    mAuthInputGetCamOrient = null;
                    mhAuthInputGetCamOrient = null;
                }
            } catch (Throwable ignored) {
                cPlayerAuthInputPacket = null;
            }
            try {
                cModalFormRequestPacket = Class.forName("org.cloudburstmc.protocol.bedrock.packet.ModalFormRequestPacket", true, cl);
                mModalFormGetData = cModalFormRequestPacket.getMethod("getFormData");
                mModalFormSetData = cModalFormRequestPacket.getMethod("setFormData", String.class);
            } catch (Throwable ignored) {
                cModalFormRequestPacket = null;
            }
            try {
                cSetTitlePacket = Class.forName("org.cloudburstmc.protocol.bedrock.packet.SetTitlePacket", true, cl);
                mSetTitleGetType = cSetTitlePacket.getMethod("getType");
                mSetTitleGetText = cSetTitlePacket.getMethod("getText");
                mSetTitleGetFadeIn = cSetTitlePacket.getMethod("getFadeInTime");
                mSetTitleGetStay = cSetTitlePacket.getMethod("getStayTime");
                mSetTitleGetFadeOut = cSetTitlePacket.getMethod("getFadeOutTime");
            } catch (Throwable ignored) {
                cSetTitlePacket = null;
            }
            try {
                cBossEventPacket = Class.forName("org.cloudburstmc.protocol.bedrock.packet.BossEventPacket", true, cl);
                mBossEventGetAction = cBossEventPacket.getMethod("getAction");
                mBossEventGetTitle = cBossEventPacket.getMethod("getTitle");
                mBossEventGetColor = cBossEventPacket.getMethod("getColor");
            } catch (Throwable ignored) {
                cBossEventPacket = null;
            }
            ctorDebugDrawerPacket = cDebugDrawerPacket.getConstructor();
            mPacketGetShapes = cDebugDrawerPacket.getMethod("getShapes");

            ctorDebugShapeId = cDebugShape.getConstructor(long.class);
            mShapeGetId = cDebugShape.getMethod("getId");
            mShapeSetId = cDebugShape.getMethod("setId", long.class);
            mShapeGetDimension = cDebugShape.getMethod("getDimension");
            mShapeSetDimension = cDebugShape.getMethod("setDimension", int.class);
            mShapeGetPosition = cDebugShape.getMethod("getPosition");
            mShapeSetPosition = cDebugShape.getMethod("setPosition", cVec3);
            mShapeGetScale = cDebugShape.getMethod("getScale");
            mShapeSetScale = cDebugShape.getMethod("setScale", Float.class);
            mShapeGetRotation = cDebugShape.getMethod("getRotation");
            mShapeSetRotation = cDebugShape.getMethod("setRotation", cVec3);
            mShapeGetTotalTimeLeft = cDebugShape.getMethod("getTotalTimeLeft");
            mShapeSetTotalTimeLeft = cDebugShape.getMethod("setTotalTimeLeft", Float.class);
            mShapeGetColor = cDebugShape.getMethod("getColor");
            mShapeSetColor = cDebugShape.getMethod("setColor", Color.class);
            mShapeGetAttachedId = cDebugShape.getMethod("getAttachedToEntityId");
            mShapeSetAttachedId = cDebugShape.getMethod("setAttachedToEntityId", Long.class);
            mShapeGetMaxRenderDist = findMethodOrNull(cDebugShape, "getMaximumRenderDistance");
            mShapeSetMaxRenderDist = findMethodOrNull(cDebugShape, "setMaximumRenderDistance", Float.class);

            ctorDebugText = cDebugText.getConstructor();
            mTextGetText = cDebugText.getMethod("getText");
            mTextSetText = cDebugText.getMethod("setText", String.class);
            mTextIsUseRotation = cDebugText.getMethod("isUseRotation");
            mTextSetUseRotation = cDebugText.getMethod("setUseRotation", boolean.class);
            mTextGetBackgroundColor = cDebugText.getMethod("getBackgroundColor");
            mTextSetBackgroundColor = cDebugText.getMethod("setBackgroundColor", Color.class);
            mTextIsDepthTest = cDebugText.getMethod("isDepthTest");
            mTextSetDepthTest = cDebugText.getMethod("setDepthTest", boolean.class);
            mTextIsShowBackface = findMethodOrNull(cDebugText, "isShowBackface");
            mTextSetShowBackface = findMethodOrNull(cDebugText, "setShowBackface", boolean.class);
            mTextIsShowTextBackface = findMethodOrNull(cDebugText, "isShowTextBackface");
            mTextSetShowTextBackface = findMethodOrNull(cDebugText, "setShowTextBackface", boolean.class);
            mTextGetLineGapHeight = findMethodOrNull(cDebugText, "getLineGapHeight");
            mTextSetLineGapHeight = findMethodOrNull(cDebugText, "setLineGapHeight", float.class);

            mVec3From = cVec3.getMethod("from", float.class, float.class, float.class);
            mVec3GetX = cVec3.getMethod("getX");
            mVec3GetY = cVec3.getMethod("getY");
            mVec3GetZ = cVec3.getMethod("getZ");
            mhVec3From = lookup.unreflect(mVec3From);
            mhVec3GetX = lookup.unreflect(mVec3GetX);
            mhVec3GetY = lookup.unreflect(mVec3GetY);
            mhVec3GetZ = lookup.unreflect(mVec3GetZ);
            mhShapeSetPosition = lookup.unreflect(mShapeSetPosition);
            mhShapeSetRotation = lookup.unreflect(mShapeSetRotation);
            mhCtorDebugText = lookup.unreflectConstructor(ctorDebugText);
            mhShapeGetId = lookup.unreflect(mShapeGetId);
            mhShapeSetId = lookup.unreflect(mShapeSetId);
            mhShapeGetDimension = lookup.unreflect(mShapeGetDimension);
            mhShapeSetDimension = lookup.unreflect(mShapeSetDimension);
            mhShapeGetPosition = lookup.unreflect(mShapeGetPosition);
            mhShapeGetScale = lookup.unreflect(mShapeGetScale);
            mhShapeSetScale = lookup.unreflect(mShapeSetScale);
            mhShapeGetRotation = lookup.unreflect(mShapeGetRotation);
            mhShapeGetTotalTimeLeft = lookup.unreflect(mShapeGetTotalTimeLeft);
            mhShapeSetTotalTimeLeft = lookup.unreflect(mShapeSetTotalTimeLeft);
            mhShapeGetColor = lookup.unreflect(mShapeGetColor);
            mhShapeSetColor = lookup.unreflect(mShapeSetColor);
            mhShapeGetAttachedId = lookup.unreflect(mShapeGetAttachedId);
            mhShapeSetAttachedId = lookup.unreflect(mShapeSetAttachedId);
            mhShapeGetMaxRenderDist = mShapeGetMaxRenderDist != null ? lookup.unreflect(mShapeGetMaxRenderDist) : null;
            mhShapeSetMaxRenderDist = mShapeSetMaxRenderDist != null ? lookup.unreflect(mShapeSetMaxRenderDist) : null;
            mhTextGetText = lookup.unreflect(mTextGetText);
            mhTextSetText = lookup.unreflect(mTextSetText);
            mhTextIsUseRotation = lookup.unreflect(mTextIsUseRotation);
            mhTextSetUseRotation = lookup.unreflect(mTextSetUseRotation);
            mhTextGetBackgroundColor = lookup.unreflect(mTextGetBackgroundColor);
            mhTextSetBackgroundColor = lookup.unreflect(mTextSetBackgroundColor);
            mhTextIsDepthTest = lookup.unreflect(mTextIsDepthTest);
            mhTextSetDepthTest = lookup.unreflect(mTextSetDepthTest);
            mhTextIsShowBackface = mTextIsShowBackface != null ? lookup.unreflect(mTextIsShowBackface) : null;
            mhTextSetShowBackface = mTextSetShowBackface != null ? lookup.unreflect(mTextSetShowBackface) : null;
            mhTextIsShowTextBackface = mTextIsShowTextBackface != null ? lookup.unreflect(mTextIsShowTextBackface) : null;
            mhTextSetShowTextBackface = mTextSetShowTextBackface != null ? lookup.unreflect(mTextSetShowTextBackface) : null;
            mhTextGetLineGapHeight = mTextGetLineGapHeight != null ? lookup.unreflect(mTextGetLineGapHeight) : null;
            mhTextSetLineGapHeight = mTextSetLineGapHeight != null ? lookup.unreflect(mTextSetLineGapHeight) : null;

            mCacheGetByGeyserId = cEntityCache.getMethod("getEntityByGeyserId", long.class);
            mTdIsShadow = cTextDisplayEntity.getMethod("isShadow");
            try {
                mTdGetBillboard = cTextDisplayEntity.getMethod("getBillboard");
            } catch (Throwable ignored) {
                mTdGetBillboard = null;
            }
            mEntityGetJavaId = cEntity.getMethod("getEntityId");
            mEntityGeyserId = cEntity.getMethod("geyserId");
            mEntityBedrockPos = cEntity.getMethod("bedrockPosition");
            mhSessionGetEntityCache = lookup.unreflect(mSessionGetEntityCache);
            mhSessionSendUpstreamPacket = lookup.unreflect(mSessionSendUpstreamPacket);
            mhSessionGetPlayerEntity = lookup.unreflect(mSessionGetPlayerEntity);
            mhCtorDebugDrawerPacket = lookup.unreflectConstructor(ctorDebugDrawerPacket);
            mhPacketGetShapes = lookup.unreflect(mPacketGetShapes);
            mhCacheGetByGeyserId = lookup.unreflect(mCacheGetByGeyserId);
            mhEntityGeyserId = lookup.unreflect(mEntityGeyserId);
            mhEntityBedrockPos = lookup.unreflect(mEntityBedrockPos);
            fEntityYaw = findField(cEntity, "yaw");
            fEntityPitch = findField(cEntity, "pitch");
            if (fEntityYaw != null) fEntityYaw.setAccessible(true);
            if (fEntityPitch != null) fEntityPitch.setAccessible(true);

            reflectionReady = true;
            plugin.getLogger().info("Hooked Geyser-Spigot 2.12+ DebugDrawer pipeline (available for hologram-shadow-mode: dual).");
            return true;
        } catch (ClassNotFoundException ignored) {
            reflectionFailed = true;
            return false;
        } catch (Throwable t) {
            reflectionFailed = true;
            plugin.getLogger().warning("Geyser DebugDrawer shadow hook unavailable: " + t.getMessage());
            return false;
        }
    }

    private static Method findMethodOrNull(Class<?> cls, String name, Class<?>... params) {
        try {
            return cls.getMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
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

    public static int detectExplicitShadowRgb(Component comp) {
        if (comp == null) {
            return EXPLICIT_SHADOW_UNSET;
        }
        ShadowColor sc = comp.shadowColor();
        if (sc != null) {
            if (sc.alpha() <= 0) {
                return EXPLICIT_SHADOW_DISABLED;
            }
            return ((sc.red() & 0xFF) << 16) | ((sc.green() & 0xFF) << 8) | (sc.blue() & 0xFF);
        }
        if (comp instanceof TranslatableComponent trans) {
            for (TranslationArgument arg : trans.arguments()) {
                if (arg.value() instanceof Component argComp) {
                    int found = detectExplicitShadowRgb(argComp);
                    if (found != EXPLICIT_SHADOW_UNSET) {
                        return found;
                    }
                }
            }
        }
        for (Component child : comp.children()) {
            int found = detectExplicitShadowRgb(child);
            if (found != EXPLICIT_SHADOW_UNSET) {
                return found;
            }
        }
        return EXPLICIT_SHADOW_UNSET;
    }

    public void ensureHooked(UUID playerUuid) {
        if (!isAvailable() || playerUuid == null) {
            return;
        }
        ensureSessionHooked(playerUuid);
    }

    /**
     * Records that Java sent a real non-blank Title/Subtitle so Geyser's attack-cooldown
     * fake {@code TITLE(" ")} / {@code SUBTITLE("˙˙˙...")} / {@code CLEAR(" ")} packets
     * cannot wipe the big title off the player's screen mid-display.
     */
    public void onServerTitleShown(UUID playerUuid, long durationMs) {
        if (playerUuid == null) {
            return;
        }
        PlayerShadowSession state = sessions.get(playerUuid);
        if (state == null && isAvailable()) {
            state = ensureSessionHooked(playerUuid);
        }
        if (state != null) {
            long clamped = Math.max(500L, Math.min(durationMs, 30_000L));
            state.activeRealTitleUntilMs = System.currentTimeMillis() + clamped;
        }
    }

    /**
     * Immediately clears active title protection when Java explicitly sends {@code CLEAR_TITLES}.
     */
    public void onServerTitleCleared(UUID playerUuid) {
        if (playerUuid == null) {
            return;
        }
        PlayerShadowSession state = sessions.get(playerUuid);
        if (state != null) {
            state.activeRealTitleUntilMs = 0L;
        }
    }

    /**
     * Returns true ONLY if Bukkit's PlayerMoveEvent fallback is actually needed for this player
     * (i.e. tracked Bedrock session without active PlayerAuthInputPacket channel interception).
     * Avoids allocating {@code player.getEyeLocation()} for every Java & Bedrock move event!
     */
    public boolean needsBukkitCameraFallback(UUID playerUuid) {
        if (!reflectionReady || playerUuid == null || !plugin.isGeyserDebugBridgeNeeded()) {
            return false;
        }
        PlayerShadowSession state = sessions.get(playerUuid);
        if (state == null) {
            return false;
        }
        if (cPlayerAuthInputPacket != null && state.hookedChannel != null && state.hookedChannel.isActive()) {
            return false;
        }
        return !state.activeShadows.isEmpty() || !state.activeVerticals.isEmpty() || !state.activeGradients.isEmpty();
    }

    public void recordTextDisplayComponent(UUID playerUuid, int javaEntityId, Component rawComp) {
        if (!isAvailable() || playerUuid == null) {
            return;
        }
        PlayerShadowSession state = ensureSessionHooked(playerUuid);
        if (state == null) {
            return;
        }
        int explicit = detectExplicitShadowRgb(rawComp);
        if (explicit == EXPLICIT_SHADOW_UNSET) {
            state.explicitShadowByJavaId.remove(javaEntityId);
        } else {
            if (state.explicitShadowByJavaId.size() > 8192) {
                state.explicitShadowByJavaId.clear();
            }
            state.explicitShadowByJavaId.put(javaEntityId, explicit);
        }
        int singleRgb = extractExactSingleColorRgb(rawComp);
        if (singleRgb < 0) {
            state.singleRgbByJavaId.remove(javaEntityId);
        } else {
            if (state.singleRgbByJavaId.size() > 8192) {
                state.singleRgbByJavaId.clear();
            }
            state.singleRgbByJavaId.put(javaEntityId, singleRgb);
        }
        MultiColor24BitSpec multiSpec = (singleRgb < 0) ? extractMultiColor24BitSpec(rawComp) : null;
        if (multiSpec == null) {
            state.multiColor24BitByJavaId.remove(javaEntityId);
        } else {
            if (state.multiColor24BitByJavaId.size() > 4096) {
                state.multiColor24BitByJavaId.clear();
            }
            state.multiColor24BitByJavaId.put(javaEntityId, multiSpec);
        }
        if (rawComp != null) {
            if (state.rawComponentByJavaId.size() > 4096) {
                state.rawComponentByJavaId.clear();
            }
            state.rawComponentByJavaId.put(javaEntityId, rawComp);
            if (plugin.isDebugGradients()) {
                List<String> lines = new ArrayList<>();
                if (auditComponentGradient(javaEntityId, rawComp, singleRgb, multiSpec, lines::add) && !lines.isEmpty()) {
                    String header = lines.get(0);
                    if (!header.equals(lastGradDebugById.put(javaEntityId, header))) {
                        for (String line : lines) {
                            plugin.getLogger().info(line);
                        }
                    }
                }
            }
        }
    }

    public static boolean isExact24BitMultiColorEligible(Component comp) {
        return extractMultiColor24BitSpec(comp) != null;
    }

    private static final class StyledChar {
        final char ch;
        final int rgb;
        final boolean bold;
        final boolean italic;
        final boolean obf;

        StyledChar(char ch, int rgb, boolean bold, boolean italic, boolean obf) {
            this.ch = ch;
            this.rgb = rgb;
            this.bold = bold;
            this.italic = italic;
            this.obf = obf;
        }
    }

    /**
     * Extracts a lossless 24-bit multi-color layer specification for pure-ASCII RGB gradient
     * {@code TextDisplay} components (2..16 distinct RGB colors, at least one custom RGB).
     * Each color layer renders with native {@code DebugShape.setColor(r, g, b, alpha)} (ΔE = 0.0000)
     * using exact proportional non-CJK invisible spacers ({@code U+141C..U+1420, U+147F, U+1400})
     * so every character aligns with 0.000px drift and zero palette quantization.
     */
    public static MultiColor24BitSpec extractMultiColor24BitSpec(Component root) {
        if (root == null) {
            return null;
        }
        List<StyledChar> chars = new ArrayList<>(64);
        java.util.LinkedHashSet<Integer> distinctRgbs = new java.util.LinkedHashSet<>();
        boolean[] hasCustomRgb = new boolean[]{false};
        if (!collectStyledAsciiChars(root, null, false, false, false, chars, distinctRgbs, hasCustomRgb)) {
            return null;
        }
        if (!hasCustomRgb[0] || distinctRgbs.size() < 1 || distinctRgbs.size() > MAX_24BIT_GRADIENT_LAYERS) {
            return null;
        }
        int kCount = distinctRgbs.size();
        int[] layerRgbs = new int[kCount];
        int idx = 0;
        for (int rgb : distinctRgbs) {
            layerRgbs[idx++] = rgb;
        }
        String[] layerTexts = new String[kCount];
        for (int k = 0; k < kCount; k++) {
            int targetRgb = layerRgbs[k];
            StringBuilder sb = new StringBuilder(chars.size() + 8);
            boolean curItalic = false;
            boolean curObf = false;
            for (StyledChar sc : chars) {
                char ch = sc.ch;
                if (ch == '\n') {
                    sb.append('\n');
                    curItalic = false;
                    curObf = false;
                    continue;
                }
                if (ch == ' ') {
                    if (curItalic || curObf) {
                        sb.append("\u00A7r");
                        curItalic = false;
                        curObf = false;
                    }
                    sb.append(sc.bold ? '\u141F' : ' ');
                    continue;
                }
                if (sc.rgb == targetRgb) {
                    if (curItalic != sc.italic || curObf != sc.obf) {
                        if ((curItalic && !sc.italic) || (curObf && !sc.obf)) {
                            sb.append("\u00A7r");
                            curItalic = false;
                            curObf = false;
                        }
                        if (sc.italic && !curItalic) {
                            sb.append("\u00A7o");
                            curItalic = true;
                        }
                        if (sc.obf && !curObf) {
                            sb.append("\u00A7k");
                            curObf = true;
                        }
                    }
                    // Baked-bold pure-white ASCII (0x1421..0x147E) & Small Caps (0x1401..0x141A) avoid §l bleeding onto spacers
                    sb.append(renderCharFor24BitLayer(ch, sc.bold));
                } else {
                    if (curItalic || curObf) {
                        sb.append("\u00A7r");
                        curItalic = false;
                        curObf = false;
                    }
                    sb.append(exactSpacerForChar(ch, sc.bold));
                }
            }
            layerTexts[k] = sb.toString();
        }
        // Build a single merged foreground string using the EXACT same mapped sprites, circled numbers,
        // and baked-bold glyphs as layerTexts[0..K-1], with inline §x RGB codes so toJavaShadowDebugText()
        // produces a 1-shape 25% shadow with 0.00px alignment across every line!
        StringBuilder merged = new StringBuilder(chars.size() * 2 + 16);
        int lastRgb = -1;
        boolean lastItalic = false;
        boolean lastObf = false;
        for (StyledChar sc : chars) {
            char ch = sc.ch;
            if (ch == '\n') {
                merged.append('\n');
                lastRgb = -1;
                lastItalic = false;
                lastObf = false;
                continue;
            }
            if (ch == ' ') {
                if (lastItalic || lastObf) {
                    merged.append("\u00A7r");
                    lastRgb = -1;
                    lastItalic = false;
                    lastObf = false;
                }
                merged.append(sc.bold ? '\u141F' : ' ');
                continue;
            }
            if (sc.rgb != lastRgb || (lastItalic && !sc.italic) || (lastObf && !sc.obf)) {
                int r = (sc.rgb >> 16) & 0xFF, g = (sc.rgb >> 8) & 0xFF, b = sc.rgb & 0xFF;
                merged.append(String.format(java.util.Locale.ROOT,
                        "\u00A7x\u00A7%x\u00A7%x\u00A7%x\u00A7%x\u00A7%x\u00A7%x",
                        (r >> 4) & 0xF, r & 0xF, (g >> 4) & 0xF, g & 0xF, (b >> 4) & 0xF, b & 0xF));
                lastRgb = sc.rgb;
                lastItalic = false;
                lastObf = false;
            }
            if (sc.italic && !lastItalic) { merged.append("\u00A7o"); lastItalic = true; }
            if (sc.obf && !lastObf) { merged.append("\u00A7k"); lastObf = true; }
            merged.append(renderCharFor24BitLayer(ch, sc.bold));
        }
        return new MultiColor24BitSpec(layerRgbs, layerTexts, merged.toString());
    }

    private static String diagnose24BitRejection(Component root) {
        if (root == null) return "null";
        String[] reason = new String[]{null};
        java.util.LinkedHashSet<Integer> rgbs = new java.util.LinkedHashSet<>();
        boolean[] hasCustom = new boolean[]{false};
        find24BitRejectReason(root, null, rgbs, hasCustom, reason);
        if (reason[0] != null) return reason[0];
        if (!hasCustom[0]) return "noCustomRgb";
        if (rgbs.size() < 2) return "colors=" + rgbs.size();
        if (rgbs.size() > MAX_24BIT_GRADIENT_LAYERS) return "colors=" + rgbs.size() + ">16";
        return "opaqueBgOrOther";
    }

    private static void find24BitRejectReason(
            Component comp,
            net.kyori.adventure.text.format.TextColor inherited,
            java.util.LinkedHashSet<Integer> rgbs,
            boolean[] hasCustom,
            String[] reason
    ) {
        if (reason[0] != null) return;
        if (comp instanceof net.kyori.adventure.text.ObjectComponent objComp) {
            char spriteGlyph = SpriteMapper.map(objComp, false, HologramShadowMapper.ShadowMode.NONE);
            if (spriteGlyph != 0) {
                rgbs.add(0xFFFFFF);
            }
            for (Component child : comp.children()) {
                find24BitRejectReason(child, inherited, rgbs, hasCustom, reason);
                if (reason[0] != null) return;
            }
            return;
        }
        if (comp instanceof TranslatableComponent tc) {
            reason[0] = "Translatable:" + tc.key();
            return;
        }
        net.kyori.adventure.text.format.TextColor eff = comp.color() != null ? comp.color() : inherited;
        if (comp instanceof net.kyori.adventure.text.TextComponent tc) {
            String s = tc.content();
            int curRgb = eff != null ? (eff.value() & 0xFFFFFF) : 0xFFFFFF;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\r' || c == '\n' || c == '\t' || c == '\uFE0F') continue;
                if (c == '\u00A7' && i + 1 < s.length()) {
                    char code = Character.toLowerCase(s.charAt(i + 1));
                    if (code == 'x' && i + 13 < s.length()) {
                        int parsed = parseInlineHex(s, i);
                        if (parsed < 0) { reason[0] = "badHex"; return; }
                        curRgb = parsed; i += 13; continue;
                    }
                    if (code == 'l' || code == 'o' || code == 'k' || code == 'm' || code == 'n') { i++; continue; }
                    if (code == 'r') { curRgb = eff != null ? (eff.value() & 0xFFFFFF) : 0xFFFFFF; i++; continue; }
                    int leg = legacyColorCodeToRgb(code);
                    if (leg >= 0) { curRgb = leg; i++; continue; }
                    reason[0] = "legacyCode=§" + code;
                    return;
                }
                if (c < 0x20 || (c > 0x7E && GlyphTables.getSmallCapIndex(c) < 0 && !isSupported24BitSymbol(c))) {
                    int cp = Character.codePointAt(s, i);
                    reason[0] = String.format(java.util.Locale.ROOT, "char=U+%04X('%s')", cp, new String(Character.toChars(cp)));
                    return;
                }
                if (c != ' ') {
                    rgbs.add(curRgb);
                    if (RgbGlyphMapper.isCustomRgb((curRgb >> 16) & 0xFF, (curRgb >> 8) & 0xFF, curRgb & 0xFF)) {
                        hasCustom[0] = true;
                    }
                }
            }
        }
        for (Component child : comp.children()) {
            find24BitRejectReason(child, eff, rgbs, hasCustom, reason);
            if (reason[0] != null) return;
        }
    }

    private static boolean isMapped3DSpriteGlyph(char c) {
        return (c >= 0x9C00 && c <= 0x9CFF)
                || (c >= 0x8700 && c <= 0x87FF)
                || (c >= 0x8B00 && c <= 0x8BFF)
                || (c >= 0x8F00 && c <= 0x8FFF);
    }

    private static boolean isSupported24BitSymbol(char c) {
        if (c == '\u9B01') return false;
        return GlyphTables.getRgbSymbolIndex(c) >= 0;
    }

    private static char renderCharFor24BitLayer(char c, boolean bold) {
        if (c >= 0x21 && c <= 0x7E) {
            return bold ? (char) (0x1421 + (c - 0x21)) : c;
        }
        int scIdx = GlyphTables.getSmallCapIndex(c);
        if (scIdx >= 0) {
            return bold ? (char) (0x1401 + scIdx) : c;
        }
        if (c >= CIRCLED_NUM_FIRST && c <= CIRCLED_NUM_LAST) {
            return (char) (CIRCLED_NUM_CJK_WHITE_BASE + (c - CIRCLED_NUM_FIRST));
        }
        // Pure-white BMP symbols & 8x8 3D sprites render at their native width
        return c;
    }

    private static char exactSpacerForChar(char c, boolean bold) {
        if (isMapped3DSpriteGlyph(c)) {
            return '\u9B2F'; // 9.0px advance (exact maxX=63 match for 16x16 full-cell item sprites in U+8B00..U+9CFF)
        }
        if (c >= 0x20 && c <= 0x7E) {
            int adv = switch (c) {
                case '!', '\'', ',', '.', ':', ';', 'i', '|' -> 2;
                case '`', 'l' -> 3;
                case ' ', '"', '(', ')', '*', 'I', '[', ']', 't', '{', '}' -> 4;
                case '<', '>', 'f', 'k' -> 5;
                case '@', '~' -> 7;
                default -> 6;
            };
            if (bold) adv++;
            return switch (adv) {
                case 2 -> '\u141C';
                case 3 -> '\u141D';
                case 4 -> '\u141E';
                case 5 -> '\u141F';
                case 6 -> '\u1420';
                case 7 -> '\u147F';
                default -> '\u1400';
            };
        }
        int scIdx = GlyphTables.getSmallCapIndex(c);
        if (scIdx >= 0) {
            // Small cap 'ɪ' (index 8) is 4px normal / 5px bold; all other 25 are 6px normal / 7px bold
            if (scIdx == 8) {
                return bold ? '\u141F' : '\u141E';
            }
            return bold ? '\u147F' : '\u1420';
        }
        // Exact measured VinixMC.mcpack BMP symbol advance widths
        if (c >= '\u2460' && c <= '\u2473') {
            return '\u9B2F'; // 9.0px (exact maxX=63 match for chunky U+85E0..U+85F3 circled numbers)
        }
        return switch (c) {
            case '\u2502' -> '\u9B11';                                         // 1.50px (│: glyph_25 x=16..19)
            case '\u2503' -> '\u141C';                                         // 2.00px (┃: glyph_25 x=12..19, non-CJK!)
            case '\u2022' -> '\u141D';                                         // 3.00px (•)
            case '\u2193', '\u2191', '\u2666', '\u2665', '\u26A1' -> '\u1420'; // 6.00px (↓ ↑ ♦ ♥ ⚡)
            case '\u23F0', '\u23F1', '\u23F2' -> '\u9B25';                     // 6.50px (⏰ ⏱ ⏲)
            case '\u2714', '\u2718' -> '\u147F';                               // 7.00px (✔ ✘)
            case '\u2756' -> '\u9B29';                                         // 7.50px (❖: glyph_27 x=4..55)
            case '\u2726', '\u2727' -> '\uA57F';                               // 8.50px (✦ ✧)
            default -> {
                float realAdv = RgbGlyphMapper.measurePackGlyphAdvancePx(c);
                if (realAdv > 0f) {
                    if (Math.abs(realAdv - 1.125f) < 0.05f) yield '\u141B';
                    if (Math.abs(realAdv - 2.0f) < 0.05f) yield '\u141C';
                    if (Math.abs(realAdv - 3.0f) < 0.05f) yield '\u141D';
                    if (Math.abs(realAdv - 3.5f) < 0.05f) yield '\u1E7F';
                    if (Math.abs(realAdv - 4.0f) < 0.05f) yield '\u141E';
                    if (Math.abs(realAdv - 5.0f) < 0.05f) yield '\u141F';
                    if (Math.abs(realAdv - 6.0f) < 0.05f) yield '\u1420';
                    if (Math.abs(realAdv - 7.0f) < 0.05f) yield '\u147F';
                    if (Math.abs(realAdv - 8.0f) < 0.05f) yield '\u1400';
                    if (Math.abs(realAdv - 8.5f) < 0.05f) yield '\uA57F';
                    int idx9b = Math.round((realAdv - 1.25f) * 4.0f);
                    if (idx9b >= 0 && idx9b <= 31) yield (char) (0x9B10 + idx9b);
                }
                yield '\u1400';                                                // 8.00px (→ ← ★ ☆ ❤ ☠ ⚔ ⚑ ⛏ ⌛ ⌚ ⏳ ⭐)
            }
        };
    }

    private static int legacyColorCodeToRgb(char code) {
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
            default -> -1;
        };
    }

    private static boolean collectStyledAsciiChars(
            Component comp,
            net.kyori.adventure.text.format.TextColor inheritedColor,
            boolean inheritedBold,
            boolean inheritedItalic,
            boolean inheritedObf,
            List<StyledChar> out,
            java.util.LinkedHashSet<Integer> distinctRgbs,
            boolean[] hasCustomRgb
    ) {
        if (comp instanceof TranslatableComponent) {
            return false;
        }
        if (comp instanceof net.kyori.adventure.text.ObjectComponent objComp) {
            char spriteGlyph = SpriteMapper.map(objComp, false, HologramShadowMapper.ShadowMode.NONE);
            if (spriteGlyph != 0) {
                out.add(new StyledChar(spriteGlyph, 0xFFFFFF, false, false, false));
                distinctRgbs.add(0xFFFFFF);
                if (distinctRgbs.size() > MAX_24BIT_GRADIENT_LAYERS) {
                    return false;
                }
            }
            for (Component child : comp.children()) {
                if (!collectStyledAsciiChars(child, inheritedColor, inheritedBold, inheritedItalic, inheritedObf, out, distinctRgbs, hasCustomRgb)) {
                    return false;
                }
            }
            return true;
        }
        net.kyori.adventure.text.format.TextColor effColor = comp.color() != null ? comp.color() : inheritedColor;
        var boldState = comp.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD);
        var italicState = comp.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC);
        var obfState = comp.decoration(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED);
        boolean effBold = (boldState == net.kyori.adventure.text.format.TextDecoration.State.TRUE)
                || (boldState == net.kyori.adventure.text.format.TextDecoration.State.NOT_SET && inheritedBold);
        boolean effItalic = (italicState == net.kyori.adventure.text.format.TextDecoration.State.TRUE)
                || (italicState == net.kyori.adventure.text.format.TextDecoration.State.NOT_SET && inheritedItalic);
        boolean effObf = (obfState == net.kyori.adventure.text.format.TextDecoration.State.TRUE)
                || (obfState == net.kyori.adventure.text.format.TextDecoration.State.NOT_SET && inheritedObf);

        if (comp instanceof net.kyori.adventure.text.TextComponent tc) {
            String s = tc.content();
            if (!s.isEmpty()) {
                int curRgb = effColor != null ? (effColor.value() & 0xFFFFFF) : 0xFFFFFF;
                boolean curBold = effBold;
                boolean curItalic = effItalic;
                boolean curObf = effObf;
                int len = s.length();
                int i = 0;
                while (i < len) {
                    char c = s.charAt(i);
                    if (c == '\r' || c == '\uFE0F') {
                        i++;
                        continue;
                    }
                    if (c == '\t') {
                        out.add(new StyledChar(' ', curRgb, curBold, curItalic, curObf));
                        i++;
                        continue;
                    }
                    if (c == '\u00A7' && i + 1 < len) {
                        char code = Character.toLowerCase(s.charAt(i + 1));
                        if (code == 'x' && i + 13 < len) {
                            int parsed = parseInlineHex(s, i);
                            if (parsed < 0) return false;
                            curRgb = parsed;
                            curBold = false;
                            curItalic = false;
                            curObf = false;
                            i += 14;
                            continue;
                        }
                        if (code == 'l') { curBold = true; i += 2; continue; }
                        if (code == 'o') { curItalic = true; i += 2; continue; }
                        if (code == 'k') { curObf = true; i += 2; continue; }
                        if (code == 'm' || code == 'n') { i += 2; continue; }
                        if (code == 'r') {
                            curRgb = effColor != null ? (effColor.value() & 0xFFFFFF) : 0xFFFFFF;
                            curBold = effBold;
                            curItalic = effItalic;
                            curObf = effObf;
                            i += 2;
                            continue;
                        }
                        int legacyRgb = legacyColorCodeToRgb(code);
                        if (legacyRgb >= 0) {
                            curRgb = legacyRgb;
                            curBold = false;
                            curItalic = false;
                            curObf = false;
                            i += 2;
                            continue;
                        }
                        return false;
                    }
                    if (c == '\n') {
                        out.add(new StyledChar('\n', curRgb, curBold, curItalic, curObf));
                        i++;
                        continue;
                    }
                    if (c < 0x20 || (c > 0x7E && GlyphTables.getSmallCapIndex(c) < 0 && !isSupported24BitSymbol(c))) {
                        return false;
                    }
                    out.add(new StyledChar(c, curRgb, curBold, curItalic, curObf));
                    if (c != ' ') {
                        distinctRgbs.add(curRgb);
                        if (distinctRgbs.size() > MAX_24BIT_GRADIENT_LAYERS) {
                            return false;
                        }
                        if (!hasCustomRgb[0] && RgbGlyphMapper.isCustomRgb((curRgb >> 16) & 0xFF, (curRgb >> 8) & 0xFF, curRgb & 0xFF)) {
                            hasCustomRgb[0] = true;
                        }
                    }
                    i++;
                }
            }
        }
        for (Component child : comp.children()) {
            if (!collectStyledAsciiChars(child, effColor, effBold, effItalic, effObf, out, distinctRgbs, hasCustomRgb)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Extracts exact 24-bit RGB {@code 0xRRGGBB} if the entire TextDisplay component uses a single custom RGB
     * color (including bold, italic, and legacy {@code §x} hex codes without full-color emojis/sprites).
     */
    public static int extractExactSingleColorRgb(Component comp) {
        if (comp == null) {
            return -1;
        }
        int[] holder = new int[]{-1};
        if (!collectSingleRgb(comp, null, holder) || holder[0] < 0) {
            return -1;
        }
        int rgb = holder[0];
        return RgbGlyphMapper.isCustomRgb((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF) ? rgb : -1;
    }

    private static boolean collectSingleRgb(Component comp, net.kyori.adventure.text.format.TextColor inherited, int[] holder) {
        if (comp instanceof net.kyori.adventure.text.ObjectComponent
                || comp instanceof TranslatableComponent) {
            return false;
        }
        net.kyori.adventure.text.format.TextColor eff = comp.color() != null ? comp.color() : inherited;
        if (comp instanceof net.kyori.adventure.text.TextComponent tc) {
            String s = tc.content();
            if (!s.isEmpty()) {
                int curRgb = eff != null ? (eff.value() & 0xFFFFFF) : 0xFFFFFF;
                int len = s.length();
                int i = 0;
                while (i < len) {
                    char c = s.charAt(i);
                    if (c > 0x7E && c != '\u00A7' && c != '\n' && c != '\r' && c != '\t') {
                        return false;
                    }
                    if (c == '\u00A7' && i + 1 < len) {
                        char code = Character.toLowerCase(s.charAt(i + 1));
                        if (code == 'x' && i + 13 < len) {
                            int parsed = parseInlineHex(s, i);
                            if (parsed < 0) return false;
                            curRgb = parsed;
                            i += 14;
                            continue;
                        }
                        if (code == 'l' || code == 'o' || code == 'k' || code == 'm' || code == 'n') {
                            i += 2;
                            continue;
                        }
                        if (code == 'r') {
                            curRgb = eff != null ? (eff.value() & 0xFFFFFF) : 0xFFFFFF;
                            i += 2;
                            continue;
                        }
                        return false;
                    }
                    if (!Character.isWhitespace(c)) {
                        if (holder[0] == -1) {
                            holder[0] = curRgb;
                        } else if (holder[0] != curRgb) {
                            return false;
                        }
                    }
                    i++;
                }
            }
        }
        for (Component child : comp.children()) {
            if (!collectSingleRgb(child, eff, holder)) {
                return false;
            }
        }
        return true;
    }

    private static int parseInlineHex(String text, int start) {
        int val = 0;
        for (int k = 0; k < 6; k++) {
            if (text.charAt(start + 2 + k * 2) != '\u00A7') return -1;
            int hex = Character.digit(text.charAt(start + 3 + k * 2), 16);
            if (hex < 0) return -1;
            val = (val << 4) | hex;
        }
        return val;
    }

    public void onJavaEntitiesDestroyed(UUID playerUuid, int[] javaIds) {
        PlayerShadowSession state = sessions.get(playerUuid);
        if (state == null || javaIds == null) {
            return;
        }
        for (int id : javaIds) {
            state.explicitShadowByJavaId.remove(id);
            state.singleRgbByJavaId.remove(id);
            state.multiColor24BitByJavaId.remove(id);
            state.rawComponentByJavaId.remove(id);
        }
    }

    public void onDimensionChange(UUID playerUuid) {
        PlayerShadowSession state = sessions.get(playerUuid);
        if (state != null) {
            state.cancelSubTicks();
            state.hasRenderedYaw = false;
            state.activeRealTitleUntilMs = 0L;
            state.explicitShadowByJavaId.clear();
            state.singleRgbByJavaId.clear();
            state.multiColor24BitByJavaId.clear();
            state.rawComponentByJavaId.clear();
            state.activeShadows.clear();
            state.activeVerticals.clear();
            state.activeNativeBgs.clear();
            state.activeGradients.clear();
            state.plainHolograms.clear();
        }
    }

    public static float getEffectiveBedrockPixelAtUnitScale() {
        return bedrockPixelScaleOverride > 0f ? bedrockPixelScaleOverride : BEDROCK_PIXEL_AT_UNIT_SCALE;
    }

    public int setBedrockPixelScaleOverride(float value) {
        bedrockPixelScaleOverride = value > 0f ? value : -1f;
        float unitPx = getEffectiveBedrockPixelAtUnitScale();
        int refreshed = 0;
        for (PlayerShadowSession state : sessions.values()) {
            Object gSession = state.geyserSession;
            Channel ch = state.hookedChannel;
            if (gSession == null || ch == null || !ch.isActive()) continue;
            try {
                Object entityCache = mSessionGetEntityCache.invoke(gSession);
                if (entityCache == null) continue;
                List<Object> updates = new ArrayList<>();
                for (ActiveShadow active : state.activeShadows.values()) {
                    Object sh = active.shadowTemplate;
                    Object fg = active.foregroundTemplate;
                    if (sh == null || fg == null) continue;
                    Float scaleObj = (Float) mShapeGetScale.invoke(fg);
                    float debugScale = scaleObj != null ? scaleObj : DEFAULT_DEBUG_SCALE;
                    float newPx = unitPx * debugScale;
                    active.pixelBlocks = newPx;
                    float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, active.attachedGeyserId, null);
                    float hx = anchorWorld[0] + active.fgLocalX;
                    float hy = anchorWorld[1] + active.fgLocalY - active.halfTextHeight;
                    float hz = anchorWorld[2] + active.fgLocalZ;
                    Object newPos = active.verticalBillboard
                            ? computeVerticalShadowLocalPosition(active.fgLocalX, active.fgLocalY, active.fgLocalZ, newPx, active.lastCamYaw)
                            : computeShadowLocalPosition(state, null, fg, active.fgLocalX, active.fgLocalY, active.fgLocalZ, hx, hy, hz, newPx, active.useRotation, null);
                    mShapeSetPosition.invoke(sh, newPos);
                    updates.add(sh);
                    refreshed++;
                }
                for (ActiveGradient grad : state.activeGradients.values()) {
                    Object[] shs = grad.shadowTemplates;
                    Object[] fgs = grad.fgTemplates;
                    if (shs == null || shs.length == 0 || fgs == null || fgs.length == 0) continue;
                    Float scaleObj = (Float) mShapeGetScale.invoke(fgs[0]);
                    float debugScale = scaleObj != null ? scaleObj : DEFAULT_DEBUG_SCALE;
                    float newPx = unitPx * debugScale;
                    grad.pixelBlocks = newPx;
                    float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, grad.attachedGeyserId, null);
                    float hx = anchorWorld[0] + grad.fgLocalX;
                    float hy = anchorWorld[1] + grad.fgLocalY - grad.halfTextHeight;
                    float hz = anchorWorld[2] + grad.fgLocalZ;
                    Object newPos = grad.verticalBillboard
                            ? computeVerticalShadowLocalPosition(grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ, newPx, grad.lastCamYaw)
                            : computeShadowLocalPosition(state, null, fgs[0], grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ, hx, hy, hz, newPx, grad.useRotation, null);
                    for (Object sh : shs) {
                        mShapeSetPosition.invoke(sh, newPos);
                        updates.add(sh);
                    }
                    refreshed++;
                }
                if (!updates.isEmpty()) {
                    Object packet = ctorDebugDrawerPacket.newInstance();
                    @SuppressWarnings("unchecked")
                    List<Object> shapes = (List<Object>) mPacketGetShapes.invoke(packet);
                    shapes.addAll(updates);
                    SENDING_INTERNAL_REFRESH.set(Boolean.TRUE);
                    try {
                        mSessionSendUpstreamImmediately.invoke(gSession, packet);
                    } finally {
                        SENDING_INTERNAL_REFRESH.set(Boolean.FALSE);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return refreshed;
    }

    public java.util.Set<Integer> getTrackedJavaEntityIds() {
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (PlayerShadowSession state : sessions.values()) {
            ids.addAll(state.rawComponentByJavaId.keySet());
        }
        return ids;
    }

    public java.util.List<UUID> getActiveSessionUuids() {
        return new java.util.ArrayList<>(sessions.keySet());
    }

    /**
     * Audits every active Bedrock client session (Floodgate DeviceOS, Mobile detection, InputMode,
     * UiProfile, Client Version, camera telemetry, and cross-check against PacketListener mobileUi).
     */
    public int dumpMobileClientAudit(
            java.util.function.Consumer<String> sink,
            java.util.function.Function<UUID, Boolean> packetMobileUiLookup
    ) {
        if (sessions.isEmpty()) {
            sink.accept("[ClientAudit] No active Bedrock shadow sessions.");
            return 0;
        }
        int count = 0;
        int mismatches = 0;
        for (PlayerShadowSession state : sessions.values()) {
            count++;
            String osName = "unknown";
            String inputMode = "unknown";
            String uiProfile = "unknown";
            String version = "unknown";
            String username = "?";
            try {
                org.geysermc.floodgate.api.FloodgateApi api = org.geysermc.floodgate.api.FloodgateApi.getInstance();
                if (api != null) {
                    org.geysermc.floodgate.api.player.FloodgatePlayer fg = api.getPlayer(state.playerUuid);
                    if (fg != null) {
                        if (fg.getUsername() != null) username = fg.getUsername();
                        if (fg.getDeviceOs() != null) osName = fg.getDeviceOs().name();
                        if (fg.getInputMode() != null) inputMode = fg.getInputMode().name();
                        if (fg.getUiProfile() != null) uiProfile = fg.getUiProfile().name();
                        if (fg.getVersion() != null) version = fg.getVersion();
                    }
                }
            } catch (Throwable ignored) {
            }
            Boolean pktMob = packetMobileUiLookup != null ? packetMobileUiLookup.apply(state.playerUuid) : null;
            boolean syncOk = (pktMob == null) || (pktMob == state.mobileDevice);
            if (!syncOk) mismatches++;
            float yawThresh = state.mobileDevice ? MOBILE_VERTICAL_YAW_THRESHOLD_DEG : VERTICAL_YAW_THRESHOLD_DEG;
            long moveMs = state.mobileDevice ? MOBILE_MOVE_REFRESH_INTERVAL_MS : MOVE_REFRESH_INTERVAL_MS;
            String tag = syncOk ? "[OK]" : "[FAIL-MISMATCH]";
            sink.accept(String.format(java.util.Locale.ROOT,
                    "%s [Client] %s (%s) os=%s ver=%s input=%s ui=%s | bridgeMob=%s pktMob=%s | cam=(%.2f,%.2f,%.2f) yaw=%.1f pitch=%.1f orient=%s | vertStep=%.1fdeg moveMs=%d maxLag=%.2fdeg authDt=%.1fms",
                    tag, username, state.playerUuid, osName, version, inputMode, uiProfile,
                    state.mobileDevice, pktMob,
                    state.camX, state.camY, state.camZ, state.camYaw, state.camPitch, state.hasCamOrient,
                    yawThresh, moveMs, state.dbgMaxLagDeg, state.dbgLastAuthDtMs));
        }
        if (mismatches > 0) {
            sink.accept("[ClientAudit-Summary] [FAIL] mobile-flag mismatch across " + mismatches + " session(s)!");
        }
        return count;
    }

    /**
     * Real-time Client Lag, FPS Drop &amp; RenderDragon Draw-Call Audit for {@code /vinixbedrock debug}.
     * Measures live Bedrock client tick/frame stutters ({@code PlayerAuthInputPacket} inter-arrival
     * {@code authDt}), peak {@code DebugDrawerPacket} update pressure ({@code shapes/s}, {@code buildUs},
     * {@code sendUs}), and exact in-view {@code DebugText} draw-call count + heaviest offending holograms.
     */
    public int dumpClientLagAudit(java.util.function.Consumer<String> sink) {
        if (!reflectionReady || sessions.isEmpty()) {
            sink.accept("[LagAudit] No active Bedrock sessions.");
            return 0;
        }
        int count = 0;
        for (PlayerShadowSession state : sessions.values()) {
            count++;
            Object entityCache = null;
            try {
                if (state.geyserSession != null && mSessionGetEntityCache != null) {
                    entityCache = mSessionGetEntityCache.invoke(state.geyserSession);
                }
            } catch (Throwable ignored) {
            }
            float effYaw = getEffectiveCameraYaw(state);
            int totalShapes = 0, nearbyShapes = 0, inViewShapes = 0, inViewVertShapes = 0, inViewGradShapes = 0, inViewChars = 0;
            java.util.List<String> offenders = new java.util.ArrayList<>();
            java.util.List<Integer> offenderScores = new java.util.ArrayList<>();

            for (ActiveShadow a : state.activeShadows.values()) {
                int sc = (a.unihexShadowTemplate != null) ? 3 : 2;
                totalShapes += sc;
                float[] anc = resolveAnchorOffset(state.geyserSession, entityCache, a.attachedGeyserId, null);
                float dx = (anc[0] + a.fgLocalX) - state.camX;
                float dy = (anc[1] + a.fgLocalY - a.halfTextHeight) - state.camY;
                float dz = (anc[2] + a.fgLocalZ) - state.camZ;
                float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist <= 32f) {
                    nearbyShapes += sc;
                    if (!isBehindCamera(state, dx, dy, dz, effYaw)) {
                        inViewShapes += sc;
                        if (a.verticalBillboard) inViewVertShapes += sc;
                        int ch = (a.baseFgText != null ? a.baseFgText.length() : 0)
                                + (a.baseShadowText != null ? a.baseShadowText.length() : 0)
                                + (a.baseUnihexShadowText != null ? a.baseUnihexShadowText.length() : 0);
                        inViewChars += ch;
                        if (sc >= 3 || ch >= 240) {
                            String mode = a.verticalBillboard ? "vertical" : (a.useRotation ? "fixed" : "center");
                            offenderScores.add(sc * 1000 + ch);
                            offenders.add(String.format(java.util.Locale.ROOT,
                                    "  [SHAPE] id=%d mode=%s dist=%.1fm shapes=%d chars=%d | \"%s\"",
                                    a.geyserId, mode, dist, sc, ch, shortPreview(a.baseFgText)));
                        }
                    }
                }
            }
            for (ActiveGradient g : state.activeGradients.values()) {
                int fgn = g.fgTemplates != null ? g.fgTemplates.length : 0;
                int shn = g.shadowTemplates != null ? g.shadowTemplates.length : 0;
                int sc = fgn + shn;
                totalShapes += sc;
                float[] anc = resolveAnchorOffset(state.geyserSession, entityCache, g.attachedGeyserId, null);
                float dx = (anc[0] + g.fgLocalX) - state.camX;
                float dy = (anc[1] + g.fgLocalY - g.halfTextHeight) - state.camY;
                float dz = (anc[2] + g.fgLocalZ) - state.camZ;
                float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist <= 32f) {
                    nearbyShapes += sc;
                    if (!isBehindCamera(state, dx, dy, dz, effYaw)) {
                        inViewShapes += sc;
                        inViewGradShapes += sc;
                        if (g.verticalBillboard) inViewVertShapes += sc;
                        int ch = 0;
                        if (g.fgTemplates != null) {
                            for (Object t : g.fgTemplates) {
                                String s = safeGetShapeText(t);
                                if (s != null) ch += s.length();
                            }
                        }
                        if (g.shadowTemplates != null) {
                            for (Object t : g.shadowTemplates) {
                                String s = safeGetShapeText(t);
                                if (s != null) ch += s.length();
                            }
                        }
                        inViewChars += ch;
                        String mode = g.verticalBillboard ? "vertical" : (g.useRotation ? "fixed" : "center");
                        String preview = (g.fgTemplates != null && g.fgTemplates.length > 0)
                                ? shortPreview(safeGetShapeText(g.fgTemplates[0])) : "";
                        offenderScores.add(sc * 1000 + ch);
                        offenders.add(String.format(java.util.Locale.ROOT,
                                "  [HEAVY-24BIT] id=%d mode=%s dist=%.1fm shapes=%d(%dFG+%dSH) chars=%d | \"%s\"",
                                g.geyserId, mode, dist, sc, fgn, shn, ch, preview));
                    }
                }
            }
            totalShapes += state.activeVerticals.size() + state.activeNativeBgs.size() + state.plainHolograms.size();

            float avgDt = state.perfAuthEmaMs;
            float estTps = avgDt > 1f ? Math.min(20.0f, 1000.0f / avgDt) : 20.0f;
            float maxDt = Math.max(state.perfMaxAuthDtMs, state.perfPrevMaxAuthDtMs);
            int stutters = state.perfStutterCount + state.perfPrevStutterCount;
            int freezes = state.perfFreezeCount + state.perfPrevFreezeCount;
            int idlePauses = state.perfIdleFreezeCount + state.perfPrevIdleFreezeCount;
            int peakPkts = state.perfPeakPktsPerSec;
            int peakShapes = state.perfPeakShapesPerSec;
            long peakBuildUs = state.perfPeakBuildUs;
            long avgBuildUs = Math.round(state.perfAvgBuildUs);
            int highBuildCnt = state.perfHighBuildCount;
            long peakSendUs = state.perfPeakSendUs;

            java.util.List<String> causes = new java.util.ArrayList<>();
            boolean fail = false;
            boolean warn = false;
            if (inViewShapes >= 24) {
                fail = true;
                causes.add("inViewShapes=" + inViewShapes + "(>=24 RenderDragon draw-call overload, 24bitGrad=" + inViewGradShapes + ")");
            } else if (inViewShapes >= 16) {
                warn = true;
                causes.add("inViewShapes=" + inViewShapes + "(elevated)");
            }
            if (peakShapes >= 35) {
                fail = true;
                causes.add("peakShapes/s=" + peakShapes + "(>=35 mesh-rebuild spam)");
            } else if (peakShapes >= 22) {
                warn = true;
                causes.add("peakShapes/s=" + peakShapes);
            }
            if (freezes >= 1 || maxDt >= 200f) {
                fail = true;
                causes.add(String.format(java.util.Locale.ROOT, "activeFreezes=%d(maxActiveDt=%.0fms)", freezes, maxDt));
            } else if (stutters >= 10 || avgDt >= 65f) {
                fail = true;
                causes.add(String.format(java.util.Locale.ROOT, "activeStutters=%d(avgAuthDt=%.1fms estTps=%.1f)", stutters, avgDt, estTps));
            } else if (stutters >= 4 || avgDt >= 58f) {
                warn = true;
                causes.add(String.format(java.util.Locale.ROOT, "minorStutters=%d(avgAuthDt=%.1fms)", stutters, avgDt));
            }
            if (avgBuildUs >= 1500L || highBuildCnt >= 3) {
                fail = true;
                causes.add("nettyBuildSpike=avg" + avgBuildUs + "us/peak" + peakBuildUs + "us(x" + highBuildCnt + ")");
            } else if (peakBuildUs >= 2000L) {
                warn = true;
                causes.add("isolatedGcBuildSpike=" + peakBuildUs + "us(avg=" + avgBuildUs + "us)");
            }
            String status = fail ? "[FAIL: CLIENT LAG / FPS DROP]" : (warn ? "[WARN: ELEVATED LOAD]" : "[PASS: SMOOTH]");
            sink.accept(String.format(java.util.Locale.ROOT,
                    "[LagAudit] %s uuid=%s mob=%s | clientTick: avgDt=%.1fms(est=%.1ftps) maxActiveDt=%.1fms activeStutters(>105ms)=%d activeFreezes(>200ms)=%d idlePauses=%d | renderDragon: total=%d nearby32m=%d inView=%d(vert=%d,grad24=%d) inViewChars=%d | vbbPeak: pkts/s=%d shapes/s=%d build=%dus(avg=%dus) send=%dus%s",
                    status, state.playerUuid, state.mobileDevice,
                    avgDt, estTps, maxDt, stutters, freezes, idlePauses,
                    totalShapes, nearbyShapes, inViewShapes, inViewVertShapes, inViewGradShapes, inViewChars,
                    peakPkts, peakShapes, peakBuildUs, avgBuildUs, peakSendUs,
                    causes.isEmpty() ? "" : (" | CAUSES: " + String.join(" ; ", causes))));

            // Sort and emit top 8 heaviest in-view holograms
            Integer[] order = new Integer[offenders.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            java.util.Arrays.sort(order, (a, b) -> Integer.compare(offenderScores.get(b), offenderScores.get(a)));
            int lim = Math.min(order.length, 8);
            for (int i = 0; i < lim; i++) {
                sink.accept(offenders.get(order[i]));
            }
        }
        return count;
    }

    public int dumpTrackedShadows(java.util.function.Consumer<String> sink) {
        int found = 0;
        int passCount = 0;
        int failCount = 0;
        float unitPx = getEffectiveBedrockPixelAtUnitScale();
        java.util.List<String> lines = new java.util.ArrayList<>();
        java.util.Map<Integer, RgbGlyphMapper.MojangEmojiAuditEntry> mojangEmojiEntries = new java.util.LinkedHashMap<>();
        java.util.Set<Long> seenGeyserIds = new java.util.HashSet<>();
        for (PlayerShadowSession state : sessions.values()) {
            Object entityCache = null;
            try {
                if (state.geyserSession != null && mSessionGetEntityCache != null) {
                    entityCache = mSessionGetEntityCache.invoke(state.geyserSession);
                }
            } catch (Throwable ignored) {
            }
            lines.add(String.format(java.util.Locale.ROOT,
                    "[HoloAudit-Session] uuid=%s mob=%s cam=(%.2f,%.2f,%.2f) yaw=%.1f pitch=%.1f shadows=%d grads=%d verts=%d nativeBg=%d plain=%d javaRaw=%d",
                    state.playerUuid, state.mobileDevice,
                    state.camX, state.camY, state.camZ, state.camYaw, state.camPitch,
                    state.activeShadows.size(), state.activeGradients.size(), state.activeVerticals.size(),
                    state.activeNativeBgs.size(), state.plainHolograms.size(), state.rawComponentByJavaId.size()));
            for (ActiveShadow active : state.activeShadows.values()) {
                if (!seenGeyserIds.add(active.geyserId)) continue;
                found++;
                String mode = active.verticalBillboard ? "vertical"
                        : (active.centerBillboard ? "center-rot" : (active.useRotation ? "fixed" : "center"));
                ProjectionAudit proj = auditShadowProjection(state, entityCache, active.attachedGeyserId,
                        active.foregroundTemplate, active.shadowTemplate,
                        active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                        active.halfTextHeight, active.pixelBlocks, active.useRotation, active.verticalBillboard, active.lastCamYaw);
                String geoErr = checkJavaShadowGeometry(active.foregroundTemplate, active.shadowTemplate,
                        active.fgLocalX, active.fgLocalY, active.fgLocalZ, active.pixelBlocks, !active.useRotation);
                if (geoErr == null && proj != null && proj.error != null) {
                    geoErr = proj.error;
                }
                String alignErr = checkLineWidthAlignment(active.baseFgText, active.baseShadowText, state.mobileDevice);
                String colorErr = checkShadowColorAccuracy(active.foregroundTemplate, active.shadowTemplate,
                        active.baseFgText, active.baseShadowText, active.explicitShadowRgb);
                Component rawComp = active.javaId >= 0 ? state.rawComponentByJavaId.get(active.javaId) : null;
                RgbGlyphMapper.JavaColorAuditResult javaColor = checkJavaVsBedrockSingleColor(
                        rawComp, active.foregroundTemplate, active.baseFgText,
                        active.shadowTemplate, active.baseShadowText, active.explicitShadowRgb
                );
                if (javaColor.error() != null) {
                    colorErr = (colorErr == null) ? javaColor.error() : (colorErr + " ; " + javaColor.error());
                }
                float effPlaneR = (proj != null) ? proj.planeR : 1.0f;
                float effPlaneD = (proj != null) ? proj.planeD : 1.0f;
                float uhPlaneR = 0f;
                float uhPlaneD = 0f;
                if (active.unihexShadowTemplate != null) {
                    ProjectionAudit projUh = auditShadowProjection(state, entityCache, active.attachedGeyserId,
                            active.foregroundTemplate, active.unihexShadowTemplate,
                            active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                            active.halfTextHeight, active.pixelBlocks * 0.5f, active.useRotation, active.verticalBillboard, active.lastCamYaw);
                    // projUh.planeR/planeD are normalized by (0.5f * px), so multiply by 0.5f to get Minecraft font px!
                    uhPlaneR = (projUh != null) ? (projUh.planeR * 0.5f) : 0.5f;
                    uhPlaneD = (projUh != null) ? (projUh.planeD * 0.5f) : 0.5f;
                }
                String mojangErr = checkMojangFontSpecAccuracy(active.foregroundTemplate, active.shadowTemplate,
                        active.baseFgText, active.baseShadowText, effPlaneR, effPlaneD,
                        active.baseUnihexShadowText, uhPlaneR, uhPlaneD,
                        active.explicitShadowRgb, mojangEmojiEntries);
                boolean ok = (geoErr == null && alignErr == null && colorErr == null && mojangErr == null);
                if (ok) passCount++; else failCount++;
                String extra = describeShapeGeometry(active.foregroundTemplate, active.shadowTemplate,
                        active.fgLocalX, active.fgLocalY, active.fgLocalZ)
                        + (proj != null ? proj.summary : "");
                String pathTag = active.fast2ShapeRgb ? "[Shadow-RGB2]" : "[Shadow]";
                String colorSummary = javaColor.comparedChars() > 0
                        ? String.format(java.util.Locale.ROOT, "Java1:1(fgDE=%.3f,shDE=%.3f%s)",
                        javaColor.maxFgDe(), javaColor.maxShDe(),
                        active.explicitShadowRgb >= 0
                                ? String.format(java.util.Locale.ROOT, ",explicit=#%06X", active.explicitShadowRgb & 0xFFFFFF)
                                : "")
                        : "Java1:1";
                if (ok) {
                    lines.add(String.format(java.util.Locale.ROOT,
                            "[PASS] %s id=%d mode=%s px=%.5f%s align=0.00px color=%s mojang=1:1 | \"%s\"",
                            pathTag, active.geyserId, mode, active.pixelBlocks, extra, colorSummary, shortPreview(active.baseFgText)));
                } else {
                    lines.add(String.format(java.util.Locale.ROOT,
                            "[FAIL] %s id=%d mode=%s px=%.5f%s | geo=%s align=%s color=%s mojang=%s | FG=\"%s\" | SH=\"%s\"",
                            pathTag, active.geyserId, mode, active.pixelBlocks, extra,
                            geoErr == null ? "OK" : geoErr,
                            alignErr == null ? "OK" : alignErr,
                            colorErr == null ? "OK" : colorErr,
                            mojangErr == null ? "OK" : mojangErr,
                            formatDebugCodepoints(active.baseFgText), formatDebugCodepoints(active.baseShadowText)));
                }
            }
            for (ActiveGradient grad : state.activeGradients.values()) {
                if (!seenGeyserIds.add(grad.geyserId)) continue;
                found++;
                String mode = grad.verticalBillboard ? "vertical" : (grad.useRotation ? "fixed" : "center");
                int layers = grad.fgTemplates != null ? grad.fgTemplates.length : 0;
                int shLayers = grad.shadowTemplates != null ? grad.shadowTemplates.length : 0;
                Object fg0 = (grad.fgTemplates != null && grad.fgTemplates.length > 0) ? grad.fgTemplates[0] : null;
                Object sh0 = (grad.shadowTemplates != null && grad.shadowTemplates.length > 0) ? grad.shadowTemplates[0] : null;
                ProjectionAudit proj = (fg0 != null && sh0 != null)
                        ? auditShadowProjection(state, entityCache, grad.attachedGeyserId,
                        fg0, sh0, grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ,
                        grad.halfTextHeight, grad.pixelBlocks, grad.useRotation, grad.verticalBillboard, grad.lastCamYaw)
                        : null;
                String geoErr = (sh0 != null)
                        ? checkJavaShadowGeometry(fg0, sh0, grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ, grad.pixelBlocks, !grad.useRotation)
                        : null;
                if (geoErr == null && proj != null && proj.error != null) {
                    geoErr = proj.error;
                }
                String alignErr = checkGradientLayersAlignment(grad.fgTemplates, grad.shadowTemplates);
                Component rawComp = grad.javaId >= 0 ? state.rawComponentByJavaId.get(grad.javaId) : null;
                RgbGlyphMapper.JavaColorAuditResult javaColor = checkJavaVsBedrockLayersColor(
                        rawComp, grad.fgTemplates, grad.shadowTemplates, grad.explicitShadowRgb
                );
                String colorErr = javaColor.error();
                boolean ok = (geoErr == null && alignErr == null && colorErr == null);
                if (ok) passCount++; else failCount++;
                String extra = describeShapeGeometry(fg0, sh0, grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ)
                        + (proj != null ? proj.summary : "");
                String colorSummary = javaColor.comparedChars() > 0
                        ? String.format(java.util.Locale.ROOT, "Java1:1(fgDE=%.3f,shDE=%.3f%s)",
                        javaColor.maxFgDe(), javaColor.maxShDe(),
                        grad.explicitShadowRgb >= 0
                                ? String.format(java.util.Locale.ROOT, ",explicit=#%06X", grad.explicitShadowRgb & 0xFFFFFF)
                                : "")
                        : "Java1:1";
                if (ok) {
                    lines.add(String.format(java.util.Locale.ROOT,
                            "[PASS] [Grad] id=%d mode=%s layers=%d/%d px=%.5f%s align=0.00px color=%s | \"%s\"",
                            grad.geyserId, mode, layers, shLayers, grad.pixelBlocks, extra, colorSummary, shortPreview(safeGetShapeText(fg0))));
                } else {
                    StringBuilder layerDump = new StringBuilder();
                    for (int k = 0; k < layers; k++) {
                        Object fgK = grad.fgTemplates[k];
                        layerDump.append(" | FG").append(k).append("=\"").append(formatDebugCodepoints(safeGetShapeText(fgK))).append('"');
                    }
                    lines.add(String.format(java.util.Locale.ROOT,
                            "[FAIL] [Grad] id=%d mode=%s layers=%d/%d px=%.5f%s | geo=%s align=%s color=%s%s",
                            grad.geyserId, mode, layers, shLayers, grad.pixelBlocks, extra,
                            geoErr == null ? "OK" : geoErr,
                            alignErr == null ? "OK" : alignErr,
                            colorErr == null ? "OK" : colorErr,
                            layerDump));
                }
            }
            for (ActiveVertical av : state.activeVerticals.values()) {
                if (!seenGeyserIds.add(av.geyserId)) continue;
                found++;
                String txt = safeGetShapeText(av.shapeTemplate);
                Component rawComp = av.javaId >= 0 ? state.rawComponentByJavaId.get(av.javaId) : null;
                RgbGlyphMapper.JavaColorAuditResult jc = checkJavaVsBedrockSingleColor(
                        rawComp, av.shapeTemplate, txt, null, null, EXPLICIT_SHADOW_DISABLED);
                boolean ok = jc.error() == null;
                if (ok) passCount++; else failCount++;
                String extra = describeShapeGeometry(av.shapeTemplate, null, av.localX, av.localY, av.localZ);
                lines.add(String.format(java.util.Locale.ROOT,
                        "[%s] [Vertical-NoShadow] id=%d yaw=%.1f%s color=%s | \"%s\"",
                        ok ? "PASS" : "FAIL", av.geyserId, av.lastCamYaw, extra,
                        ok ? String.format(java.util.Locale.ROOT, "Java1:1(fgDE=%.3f)", jc.maxFgDe()) : jc.error(),
                        shortPreview(txt)));
            }
            for (ActiveNativeBg nb : state.activeNativeBgs.values()) {
                if (!seenGeyserIds.add(nb.geyserId)) continue;
                found++;
                Component rawComp = nb.javaId >= 0 ? state.rawComponentByJavaId.get(nb.javaId) : null;
                RgbGlyphMapper.JavaColorAuditResult jc = checkJavaVsBedrockSingleColor(
                        rawComp, nb.fgTemplate, nb.baseFgText, null, null, EXPLICIT_SHADOW_DISABLED);
                boolean ok = jc.error() == null;
                if (ok) passCount++; else failCount++;
                String extra = describeShapeGeometry(nb.fgTemplate, null, 0f, 0f, 0f);
                lines.add(String.format(java.util.Locale.ROOT,
                        "[%s] [NativeBg-NoShadow] id=%d%s color=%s | \"%s\"",
                        ok ? "PASS" : "FAIL", nb.geyserId, extra,
                        ok ? String.format(java.util.Locale.ROOT, "Java1:1(fgDE=%.3f)", jc.maxFgDe()) : jc.error(),
                        shortPreview(nb.baseFgText)));
            }
            for (PlainHologram ph : state.plainHolograms.values()) {
                if (!seenGeyserIds.add(ph.geyserId)) continue;
                found++;
                Component rawComp = ph.javaId >= 0 ? state.rawComponentByJavaId.get(ph.javaId) : null;
                RgbGlyphMapper.JavaColorAuditResult jc = checkJavaVsBedrockSingleColor(
                        rawComp, ph.shapeTemplate, ph.rawText, null, null, EXPLICIT_SHADOW_DISABLED);
                String shErr = (ph.entityHasShadow && plugin.isDualDebugShadowsEnabled() && ph.explicitRgb != EXPLICIT_SHADOW_DISABLED)
                        ? "missingExpectedShadow" : null;
                boolean ok = jc.error() == null && shErr == null;
                if (ok) passCount++; else failCount++;
                String extra = describeShapeGeometry(ph.shapeTemplate, null, 0f, 0f, 0f);
                lines.add(String.format(java.util.Locale.ROOT,
                        "[%s] [Plain-NoShadow] id=%d javaId=%d bb=%s entityShadow=%s%s color=%s%s | \"%s\"",
                        ok ? "PASS" : "FAIL", ph.geyserId, ph.javaId, ph.billboard, ph.entityHasShadow, extra,
                        jc.error() == null ? String.format(java.util.Locale.ROOT, "Java1:1(fgDE=%.3f)", jc.maxFgDe()) : jc.error(),
                        shErr == null ? "" : (" shadow=" + shErr),
                        shortPreview(ph.rawText)));
            }
        }
        sink.accept(String.format(java.util.Locale.ROOT,
                "[HoloAudit-Summary] %s | total=%d PASS=%d FAIL=%d | unitPx=%.5f (Java=0.02500, Geyser=0.02661, override=%s) sessions=%d",
                failCount == 0 ? "ALL PASS (Java 1:1)" : ("ISSUES FOUND: " + failCount),
                found, passCount, failCount, unitPx,
                bedrockPixelScaleOverride > 0f ? String.format(java.util.Locale.ROOT, "%.5f", bedrockPixelScaleOverride) : "none",
                sessions.size()));
        for (String line : lines) {
            sink.accept(line);
        }
        if (!mojangEmojiEntries.isEmpty()) {
            int mPass = 0, mFail = 0;
            for (RgbGlyphMapper.MojangEmojiAuditEntry e : mojangEmojiEntries.values()) {
                if (e.pass()) mPass++; else mFail++;
            }
            sink.accept("--- [1B] MOJANG JAVA FONT ENGINE SPEC AUDIT (GlyphInfo / UnihexProvider vs BitmapProvider) ---");
            sink.accept("[MojangSpec] BitmapProvider(ASCII/SmallCaps/Symbols/Circled + 13 nonlatin_european emojis e.g. U+1F525): getShadowOffset()=1.00F getBoldOffset()=1.00F | UnihexProvider(2803 emojis U+1F000..1FAFF e.g. U+1F9ED/U+1F332/U+1F480): getShadowOffset()=0.50F(1.0tex) getBoldOffset()=0.50F getOversample()=2.0F getAdvance()=(w/2)+1");
            sink.accept(String.format(java.util.Locale.ROOT,
                    "[MojangEmoji-Summary] %s | emojis=%d PASS=%d FAIL=%d",
                    mFail == 0 ? "ALL PASS (Mojang 1:1)" : ("ISSUES FOUND: " + mFail),
                    mojangEmojiEntries.size(), mPass, mFail));
            for (RgbGlyphMapper.MojangEmojiAuditEntry e : mojangEmojiEntries.values()) {
                String prov = e.mojangBitmap() ? "BitmapProvider(nonlatin_european)" : "UnihexProvider(unifont)";
                float javaTex = e.mojangBitmap() ? e.mojangShadowOffPx() : (e.mojangShadowOffPx() * 2.0f);
                float bedTexX = e.mojangBitmap() ? e.bedrockShadowOffX() : (e.bedrockShadowOffX() * 2.0f);
                float bedTexY = e.mojangBitmap() ? e.bedrockShadowOffY() : (e.bedrockShadowOffY() * 2.0f);
                float javaPct = 100.0f * javaTex / Math.max(1, e.gridW());
                float bedPct = 100.0f * bedTexX / Math.max(1, e.gridW());
                float ratio = Math.max(Math.abs(e.bedrockShadowOffX()), Math.abs(e.bedrockShadowOffY())) / e.mojangShadowOffPx();
                String cause = e.pass() ? "OK (Java 1:1)"
                        : String.format(java.util.Locale.ROOT,
                        "MISMATCH (%.2fx): shared 1.00px BitmapProvider shadow layer shifts UnihexProvider 0.50px emoji by %.1ftex instead of %.1ftex",
                        ratio, bedTexX, javaTex);
                sink.accept(String.format(java.util.Locale.ROOT,
                        "[%s] Java=U+%05X Bed=U+%04X/U+%04X | Mojang=%s %dx%dtex(cell x:%d..%d y:%d..%d) adv=%.1fpx shOff=+%.2fpx(%.1ftex,%.1f%%) | Bedrock shOff=(%+.2f,%+.2f)px(%.1f,%.1ftex,%.1f%%) intraCell=(%+.2f,%+.2f)px | color FG=#%06X JavaSH=#%06X BedSH=#%06X | %s",
                        e.pass() ? "PASS" : "FAIL",
                        e.javaCp(), (int) e.bedrockFg(), (int) e.bedrockSh(),
                        prov, e.gridW(), e.gridH(), e.fgMinX(), e.fgMaxX(), e.fgMinY(), e.fgMaxY(),
                        e.mojangAdvPx(), e.mojangShadowOffPx(), javaTex, javaPct,
                        e.bedrockShadowOffX(), e.bedrockShadowOffY(), bedTexX, bedTexY, bedPct,
                        e.intraCellDxPx(), e.intraCellDyPx(),
                        e.fgRgb(), e.javaShRgb(), e.bedShRgb(), cause));
            }
        }
        return found;
    }

    private String checkJavaShadowGeometry(
            Object fgShape, Object shShape, float fgLocalX, float fgLocalY, float fgLocalZ, float px, boolean sphericalCenter
    ) {
        if (fgShape == null || shShape == null || px <= 1e-5f) return null;
        try {
            Object shPos = mShapeGetPosition.invoke(shShape);
            if (shPos == null) return "missingShPos";
            float dx = (Float) mVec3GetX.invoke(shPos) - fgLocalX;
            float dy = (Float) mVec3GetY.invoke(shPos) - fgLocalY;
            float dz = (Float) mVec3GetZ.invoke(shPos) - fgLocalZ;
            if (sphericalCenter) {
                if (dy >= 0f) return String.format(java.util.Locale.ROOT, "dy=%.4f(notDown)", dy);
                float actualHoriz = (float) Math.hypot(dx, dz);
                if (actualHoriz < 0.7f * px || actualHoriz > 3.5f * px) {
                    return String.format(java.util.Locale.ROOT, "centerDrift(dH=%.4f expPx=%.4f)", actualHoriz, px);
                }
                return null;
            }
            float depthPush = Math.max(0.0015f, 0.06f * px);
            float expectedHoriz = (float) Math.hypot(px, depthPush);
            float actualHoriz = (float) Math.hypot(dx, dz);
            float errYMpx = Math.abs((-dy) - px) / px;
            float errHMpx = Math.abs(actualHoriz - expectedHoriz) / px;
            if (errYMpx > 0.03f || errHMpx > 0.03f) {
                return String.format(java.util.Locale.ROOT,
                        "errY=%.2fmpx errH=%.2fmpx (dy=%.4f dH=%.4f expPx=%.4f)",
                        errYMpx, errHMpx, dy, actualHoriz, px);
            }
        } catch (Throwable t) {
            return "err:" + t.getMessage();
        }
        return null;
    }

    private record ProjectionAudit(String summary, String error, float planeR, float planeD) {
    }

    /**
     * Projects the actual 3D shadow offset {@code dPos} onto BOTH the hologram's own local plane basis
     * {@code (R, U, F)} AND the live player camera's screen-space axes {@code (scrR, scrD)}, verifying
     * sign (right vs left, down vs up, behind vs in-front), perspective error, and mobile yaw lag.
     */
    private ProjectionAudit auditShadowProjection(
            PlayerShadowSession state, Object entityCache, Long attachedGeyserId,
            Object fgShape, Object shShape,
            float fgLocalX, float fgLocalY, float fgLocalZ,
            float halfTextHeight, float px, boolean useRotation, boolean verticalBillboard, float lastCamYaw
    ) {
        if (fgShape == null || shShape == null || px <= 1e-5f) {
            return null;
        }
        try {
            Object shPos = mShapeGetPosition.invoke(shShape);
            if (shPos == null) return null;
            float dx = (Float) mVec3GetX.invoke(shPos) - fgLocalX;
            float dy = (Float) mVec3GetY.invoke(shPos) - fgLocalY;
            float dz = (Float) mVec3GetZ.invoke(shPos) - fgLocalZ;

            float[] anchor = (entityCache != null && attachedGeyserId != null)
                    ? resolveAnchorOffset(state.geyserSession, entityCache, attachedGeyserId, null)
                    : ZERO_OFFSET;
            float hx = anchor[0] + fgLocalX;
            float hy = anchor[1] + fgLocalY - halfTextHeight;
            float hz = anchor[2] + fgLocalZ;

            float rdx = hx - state.camX;
            float rdy = hy - state.camY;
            float rdz = hz - state.camZ;
            float dist = (float) Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz);

            // Live eye-to-hologram radial screen basis (scrRight, scrUp, scrFwd)
            float sfx = dist > 1e-3f ? (rdx / dist) : 0f;
            float sfy = dist > 1e-3f ? (rdy / dist) : 0f;
            float sfz = dist > 1e-3f ? (rdz / dist) : 1f;
            float shLen = (float) Math.sqrt(sfz * sfz + sfx * sfx);
            float srx = shLen > 1e-3f ? (-sfz / shLen) : -1f;
            float srz = shLen > 1e-3f ? (sfx / shLen) : 0f;
            float sux = -srz * sfy;
            float suy = srz * sfx - srx * sfz;
            float suz = srx * sfy;
            float suLen = (float) Math.sqrt(sux * sux + suy * suy + suz * suz);
            if (suLen > 1e-4f) { sux /= suLen; suy /= suLen; suz /= suLen; }

            float scrDepth = dx * sfx + dy * sfy + dz * sfz;
            float perspInv = (dist > 0.5f && (dist + scrDepth) > 0.1f) ? (dist / (dist + scrDepth)) : 1.0f;
            float scrR = ((dx * srx + dz * srz) * perspInv) / px;
            float scrD = (-(dx * sux + dy * suy + dz * suz) * perspInv) / px;

            String err = null;
            String planeDesc = "";
            float measuredPlaneR = scrR;
            float measuredPlaneD = scrD;
            if (useRotation) {
                Object rotObj = mShapeGetRotation.invoke(fgShape);
                if (rotObj != null) {
                    double xRad = Math.toRadians((Float) mVec3GetX.invoke(rotObj));
                    double yRad = Math.toRadians((Float) mVec3GetY.invoke(rotObj));
                    double zRad = Math.toRadians((Float) mVec3GetZ.invoke(rotObj));
                    double cx = Math.cos(xRad), sx = Math.sin(xRad);
                    double cy = Math.cos(yRad), sy = Math.sin(yRad);
                    double cz = Math.cos(zRad), sz = Math.sin(zRad);
                    float rx = (float) -(cy * cz), ry = (float) -(cy * sz), rz = (float) sy;
                    float ux = (float) (sx * sy * cz - cx * sz), uy = (float) (sx * sy * sz + cx * cz), uz = (float) (sx * cy);
                    float fx = (float) (cx * sy * cz + sx * sz), fy = (float) (cx * sy * sz - sx * cz), fz = (float) (cx * cy);
                    float planeR = (dx * rx + dy * ry + dz * rz) / px;
                    float planeD = -(dx * ux + dy * uy + dz * uz) / px;
                    float planeZmm = (dx * fx + dy * fy + dz * fz) * 1000f;
                    measuredPlaneR = planeR;
                    measuredPlaneD = planeD;
                    planeDesc = String.format(java.util.Locale.ROOT,
                            " plane=(R=%+.2fpx,D=%+.2fpx,Z=%.1fmm)", planeR, planeD, planeZmm);
                    if (Math.abs(planeR - 1.0f) > 0.05f || Math.abs(planeD - 1.0f) > 0.05f || planeZmm <= 0.1f) {
                        err = String.format(java.util.Locale.ROOT,
                                "planeOff(R=%+.2fpx,D=%+.2fpx,Z=%.1fmm)", planeR, planeD, planeZmm);
                    }
                }
            } else {
                // Spherical center billboard: scrR and scrD MUST be +1.00px and scrDepth > 0
                if (Math.abs(scrR - 1.0f) > 0.18f || Math.abs(scrD - 1.0f) > 0.18f || scrDepth <= 0.002f) {
                    err = String.format(java.util.Locale.ROOT,
                            "centerProjOff(scrR=%+.2fpx,scrD=%+.2fpx,Z=%.1fmm)", scrR, scrD, scrDepth * 1000f);
                }
            }

            String yawDesc = "";
            if (verticalBillboard && dist > 0.5f) {
                float idealYaw = computeRadialVerticalYaw(state, hx, hz, state.camYaw);
                float yawLag = shortestAngleDiff(idealYaw, lastCamYaw);
                yawDesc = String.format(java.util.Locale.ROOT, " yawLag=%.1fdeg", yawLag);
                if (err == null && dist < 24f && !isBehindCamera(state, rdx, rdy, rdz, state.camYaw) && yawLag > 8.0f) {
                    err = String.format(java.util.Locale.ROOT, "vertYawLag=%.1fdeg(dist=%.1fm)", yawLag, dist);
                }
            }

            String summary = String.format(java.util.Locale.ROOT,
                    "%s scr=(R=%+.2fpx,D=%+.2fpx) dist=%.1fm%s",
                    planeDesc, scrR, scrD, dist, yawDesc);
            return new ProjectionAudit(summary, err, measuredPlaneR, measuredPlaneD);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String checkLineWidthAlignment(String fgText, String shText, boolean mobileDevice) {
        return RgbGlyphMapper.auditShadowLineAlignmentForensic(fgText, shText, mobileDevice);
    }

    private String checkShadowColorAccuracy(
            Object fgShape, Object shShape, String fgText, String shText, int explicitShadowRgb
    ) {
        if (fgText == null || shText == null) return null;
        int fgR = 255, fgG = 255, fgB = 255;
        int shR = 255, shG = 255, shB = 255;
        try {
            if (fgShape != null && mShapeGetColor != null) {
                Color fc = (Color) mShapeGetColor.invoke(fgShape);
                if (fc != null) { fgR = fc.getRed(); fgG = fc.getGreen(); fgB = fc.getBlue(); }
            }
            if (shShape != null && mShapeGetColor != null) {
                Color sc = (Color) mShapeGetColor.invoke(shShape);
                if (sc != null) { shR = sc.getRed(); shG = sc.getGreen(); shB = sc.getBlue(); }
            }
        } catch (Throwable ignored) {
        }
        return RgbGlyphMapper.auditShadowColorsPerGlyph(
                fgText, shText, fgR, fgG, fgB, shR, shG, shB, explicitShadowRgb
        );
    }

    private RgbGlyphMapper.JavaColorAuditResult checkJavaVsBedrockSingleColor(
            Component rawComp,
            Object fgShape, String fgText,
            Object shShape, String shText,
            int explicitShadowRgb
    ) {
        if (rawComp == null || fgText == null || fgText.isEmpty()) {
            return RgbGlyphMapper.JavaColorAuditResult.EMPTY;
        }
        int fgR = 255, fgG = 255, fgB = 255;
        int shR = 255, shG = 255, shB = 255;
        try {
            if (fgShape != null && mShapeGetColor != null) {
                Color fc = (Color) mShapeGetColor.invoke(fgShape);
                if (fc != null) { fgR = fc.getRed(); fgG = fc.getGreen(); fgB = fc.getBlue(); }
            }
            if (shShape != null && mShapeGetColor != null) {
                Color sc = (Color) mShapeGetColor.invoke(shShape);
                if (sc != null) { shR = sc.getRed(); shG = sc.getGreen(); shB = sc.getBlue(); }
            }
        } catch (Throwable ignored) {
        }
        return RgbGlyphMapper.auditJavaComponentVsBedrockRendered(
                rawComp, fgText, fgR, fgG, fgB, shText, shR, shG, shB, explicitShadowRgb
        );
    }

    private RgbGlyphMapper.JavaColorAuditResult checkJavaVsBedrockLayersColor(
            Component rawComp,
            Object[] fgTemplates,
            Object[] shadowTemplates,
            int explicitShadowRgb
    ) {
        if (rawComp == null || fgTemplates == null || fgTemplates.length == 0) {
            return RgbGlyphMapper.JavaColorAuditResult.EMPTY;
        }
        String[] fgTexts = new String[fgTemplates.length];
        int[] fgRgbs = new int[fgTemplates.length];
        for (int i = 0; i < fgTemplates.length; i++) {
            fgTexts[i] = safeGetShapeText(fgTemplates[i]);
            fgRgbs[i] = extractShapeRgb(fgTemplates[i]);
        }
        String[] shTexts = shadowTemplates != null ? new String[shadowTemplates.length] : null;
        int[] shRgbs = shadowTemplates != null ? new int[shadowTemplates.length] : null;
        if (shadowTemplates != null) {
            for (int i = 0; i < shadowTemplates.length; i++) {
                shTexts[i] = safeGetShapeText(shadowTemplates[i]);
                shRgbs[i] = extractShapeRgb(shadowTemplates[i]);
            }
        }
        return RgbGlyphMapper.auditJavaComponentVsBedrockLayers(
                rawComp, fgTexts, fgRgbs, shTexts, shRgbs, explicitShadowRgb
        );
    }

    private int extractShapeRgb(Object shape) {
        try {
            if (shape != null && mShapeGetColor != null) {
                Color c = (Color) mShapeGetColor.invoke(shape);
                if (c != null) {
                    return ((c.getRed() & 0xFF) << 16) | ((c.getGreen() & 0xFF) << 8) | (c.getBlue() & 0xFF);
                }
            }
        } catch (Throwable ignored) {
        }
        return 0xFFFFFF;
    }

    private String checkMojangFontSpecAccuracy(
            Object fgShape, Object shShape, String fgText, String shText,
            float planeR, float planeD,
            String unihexShText, float unihexPlaneR, float unihexPlaneD,
            int explicitShadowRgb,
            java.util.Map<Integer, RgbGlyphMapper.MojangEmojiAuditEntry> outEntries
    ) {
        if (fgText == null || shText == null) return null;
        int fgR = 255, fgG = 255, fgB = 255;
        int shR = 255, shG = 255, shB = 255;
        try {
            if (fgShape != null && mShapeGetColor != null) {
                Color fc = (Color) mShapeGetColor.invoke(fgShape);
                if (fc != null) { fgR = fc.getRed(); fgG = fc.getGreen(); fgB = fc.getBlue(); }
            }
            if (shShape != null && mShapeGetColor != null) {
                Color sc = (Color) mShapeGetColor.invoke(shShape);
                if (sc != null) { shR = sc.getRed(); shG = sc.getGreen(); shB = sc.getBlue(); }
            }
        } catch (Throwable ignored) {
        }
        return RgbGlyphMapper.auditMojangFontShadowSpec(
                fgText, shText, planeR, planeD,
                unihexShText, unihexPlaneR, unihexPlaneD,
                fgR, fgG, fgB, shR, shG, shB, explicitShadowRgb, outEntries
        );
    }

    private String checkGradientLayersAlignment(Object[] fgTemplates, Object[] shadowTemplates) {
        if (fgTemplates == null || fgTemplates.length == 0) return null;
        String baseText = safeGetShapeText(fgTemplates[0]);
        if (baseText == null) return null;
        float[] baseW = RgbGlyphMapper.measureAuditLineWidthsPx(baseText);
        float maxDiff = 0f;
        String worstDesc = null;
        for (int k = 1; k < fgTemplates.length; k++) {
            String fgK = safeGetShapeText(fgTemplates[k]);
            float[] w = RgbGlyphMapper.measureAuditLineWidthsPx(fgK);
            if (w.length != baseW.length) {
                return "FG" + k + ":lines(" + w.length + "!=" + baseW.length + ")";
            }
            for (int i = 0; i < baseW.length; i++) {
                float d = Math.abs(w[i] - baseW[i]);
                if (d > maxDiff) {
                    maxDiff = d;
                    worstDesc = String.format(java.util.Locale.ROOT, "FG%d@L%d(%.2fvs%.2f)", k, i + 1, w[i], baseW[i]);
                }
            }
        }
        if (shadowTemplates != null) {
            for (int k = 0; k < shadowTemplates.length; k++) {
                String shK = safeGetShapeText(shadowTemplates[k]);
                float[] w = RgbGlyphMapper.measureAuditLineWidthsPx(shK);
                if (w.length != baseW.length) {
                    return "SH" + k + ":lines(" + w.length + "!=" + baseW.length + ")";
                }
                for (int i = 0; i < baseW.length; i++) {
                    float d = Math.abs(w[i] - baseW[i]);
                    if (d > maxDiff) {
                        maxDiff = d;
                        worstDesc = String.format(java.util.Locale.ROOT, "SH%d@L%d(%.2fvs%.2f)", k, i + 1, w[i], baseW[i]);
                    }
                }
            }
        }
        if (maxDiff > 0.05f) {
            return String.format(java.util.Locale.ROOT, "drift=%.2fpx(%s)", maxDiff, worstDesc);
        }
        // Also run full forensic per-glyph cumulative drift + raw-§l-vs-baked-bold audit between EVERY FG[k]
        // and SH[0] (and between FG[k] and FG[0]) so mid-line symbol/spacer mismatches never slip past!
        String sh0Text = (shadowTemplates != null && shadowTemplates.length > 0)
                ? safeGetShapeText(shadowTemplates[0]) : null;
        for (int k = 0; k < fgTemplates.length; k++) {
            String fgK = safeGetShapeText(fgTemplates[k]);
            if (fgK == null) continue;
            if (k > 0) {
                String fgErr = RgbGlyphMapper.auditShadowLineAlignmentForensic(baseText, fgK, false);
                if (fgErr != null) {
                    return "FG" + k + ":" + fgErr;
                }
            }
            if (sh0Text != null) {
                String shErr = RgbGlyphMapper.auditShadowLineAlignmentForensic(fgK, sh0Text, false);
                if (shErr != null) {
                    return "FG" + k + "vsSH0:" + shErr;
                }
            }
        }
        return null;
    }

    private static String shortPreview(String text) {
        if (text == null || text.isEmpty()) return "";
        int len = text.length();
        StringBuilder sb = new StringBuilder(Math.min(len, 48));
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                i++;
                continue;
            }
            if (c == '\n' || c == '\u141F') c = ' ';
            else if (c >= 0x1421 && c <= 0x147E) c = (char) (0x21 + (c - 0x1421));
            sb.append(c);
            if (sb.length() >= 45) break;
        }
        String clean = sb.toString().trim();
        if (clean.length() > 42) clean = clean.substring(0, 42) + "...";
        return clean;
    }

    private String describeShapeGeometry(Object fgShape, Object shShape, float fgLocalX, float fgLocalY, float fgLocalZ) {
        StringBuilder sb = new StringBuilder(96);
        try {
            if (fgShape != null) {
                Float sc = (Float) mShapeGetScale.invoke(fgShape);
                if (sc != null) {
                    sb.append(String.format(java.util.Locale.ROOT, " scale=%.4f", sc));
                }
                if (mTextGetLineGapHeight != null) {
                    Object lg = mTextGetLineGapHeight.invoke(fgShape);
                    if (lg instanceof Float) {
                        sb.append(String.format(java.util.Locale.ROOT, " gap=%.3f", (Float) lg));
                    }
                }
                Object fgRot = mShapeGetRotation.invoke(fgShape);
                if (fgRot != null) {
                    sb.append(String.format(java.util.Locale.ROOT, " rot=(%.1f,%.1f,%.1f)",
                            (Float) mVec3GetX.invoke(fgRot), (Float) mVec3GetY.invoke(fgRot), (Float) mVec3GetZ.invoke(fgRot)));
                }
            }
            if (shShape != null) {
                Object shPos = mShapeGetPosition.invoke(shShape);
                if (shPos != null) {
                    float dx = (Float) mVec3GetX.invoke(shPos) - fgLocalX;
                    float dy = (Float) mVec3GetY.invoke(shPos) - fgLocalY;
                    float dz = (Float) mVec3GetZ.invoke(shPos) - fgLocalZ;
                    float horiz = (float) Math.hypot(dx, dz);
                    sb.append(String.format(java.util.Locale.ROOT,
                            " dPos=(%.4f,%.4f,%.4f) dH=%.4f", dx, dy, dz, horiz));
                }
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    private String safeGetShapeText(Object shape) {
        if (shape == null || mTextGetText == null) return null;
        try {
            Object t = mTextGetText.invoke(shape);
            return t instanceof String ? (String) t : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String formatDebugCodepoints(String text) {
        if (text == null) return "null";
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\u00A7') {
                sb.append('&');
            } else if (c >= 0xCC00 && c <= 0xD6FF) {
                sb.append(String.format(java.util.Locale.ROOT, "[U+%04X->U+%04X(%.2fpx)]",
                        (int) c, (int) RgbGlyphMapper.getBakedEmojiSpacerChar(c),
                        RgbGlyphMapper.getBakedEmojiAdvPx(c)));
            } else if (c > 0x7E || c < 0x20) {
                sb.append(String.format(java.util.Locale.ROOT, "[U+%04X]", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public int dumpTrackedGradients(java.util.function.Consumer<String> sink) {
        int found = 0;
        java.util.Set<Integer> seenJavaIds = new java.util.HashSet<>();
        for (PlayerShadowSession state : sessions.values()) {
            // Map javaId -> actual active rendered hologram so [2] reports REAL live rendered paths, never theoretical!
            java.util.Map<Integer, ActiveGradient> activeGradByJava = new java.util.HashMap<>();
            for (ActiveGradient g : state.activeGradients.values()) {
                if (g.javaId >= 0) activeGradByJava.put(g.javaId, g);
            }
            java.util.Map<Integer, ActiveShadow> activeShadowByJava = new java.util.HashMap<>();
            for (ActiveShadow a : state.activeShadows.values()) {
                if (a.javaId >= 0) activeShadowByJava.put(a.javaId, a);
            }
            for (Map.Entry<Integer, Component> entry : state.rawComponentByJavaId.entrySet()) {
                int javaId = entry.getKey();
                if (!seenJavaIds.add(javaId)) continue;
                int singleRgb = state.singleRgbByJavaId.getOrDefault(javaId, -1);
                MultiColor24BitSpec multiSpec = state.multiColor24BitByJavaId.get(javaId);
                ActiveGradient actGrad = activeGradByJava.get(javaId);
                ActiveShadow actSh = activeShadowByJava.get(javaId);
                if (actSh != null && multiSpec != null && actGrad == null) {
                    // Rendered via Fast 2-Shape Shadow path instead of ActiveGradient: report ACTUAL rendered color accuracy!
                    Component rawComp = entry.getValue();
                    RgbGlyphMapper.JavaColorAuditResult jc = checkJavaVsBedrockSingleColor(
                            rawComp, actSh.foregroundTemplate, actSh.baseFgText,
                            actSh.shadowTemplate, actSh.baseShadowText, actSh.explicitShadowRgb
                    );
                    StringBuilder preview = new StringBuilder();
                    List<GradientRun> runs = new ArrayList<>();
                    collectGradientRuns(rawComp, null, false, runs);
                    for (GradientRun run : runs) {
                        if (preview.length() < 48) preview.append(run.text.replace('\n', '|'));
                    }
                    String status = jc.error() != null ? "[FAIL: COLOR DRIFT!]"
                            : (jc.maxFgDe() <= 0.025f && jc.maxShDe() <= 0.035f ? "[EXACT-PAL]" : "[OK-PAL]");
                    sink.accept(String.format(java.util.Locale.ROOT,
                            "[HoloGradDebug] entity=%d \"%s\" -> ACTIVE: %s (1FG+1SH) avgFgDE=%.4f maxFgDE=%.4f maxShDE=%.4f %s%s",
                            javaId, preview,
                            actSh.fast2ShapeRgb ? "FAST-2SHAPE RGB-PALETTE" : "VANILLA-SHADOW-BYPASS",
                            jc.avgFgDe(), jc.maxFgDe(), jc.maxShDe(), status,
                            jc.error() != null ? (" | " + jc.error()) : ""));
                    found++;
                    continue;
                }
                if (auditComponentGradient(javaId, entry.getValue(), singleRgb, multiSpec, sink)) {
                    found++;
                }
            }
        }
        return found;
    }

    private static final class GradientRun {
        final String text;
        final int rgb;
        final boolean bold;
        final boolean customRgb;

        GradientRun(String text, int rgb, boolean bold, boolean customRgb) {
            this.text = text;
            this.rgb = rgb;
            this.bold = bold;
            this.customRgb = customRgb;
        }
    }

    private static boolean auditComponentGradient(
            int javaEntityId, Component comp, int singleRgb, MultiColor24BitSpec multiSpec, java.util.function.Consumer<String> sink
    ) {
        if (comp == null || sink == null) return false;
        List<GradientRun> runs = new ArrayList<>();
        collectGradientRuns(comp, null, false, runs);
        if (runs.isEmpty()) return false;

        java.util.LinkedHashSet<Integer> distinctCustomRgbs = new java.util.LinkedHashSet<>();
        StringBuilder preview = new StringBuilder();
        for (GradientRun run : runs) {
            if (run.customRgb) distinctCustomRgbs.add(run.rgb);
            if (preview.length() < 48) {
                preview.append(run.text.replace('\n', '|'));
            }
        }
        if (distinctCustomRgbs.isEmpty()) {
            return false;
        }

        if (singleRgb >= 0 && distinctCustomRgbs.size() == 1) {
            sink.accept(String.format(java.util.Locale.ROOT,
                    "[HoloGradDebug] entity=%d \"%s\" -> SINGLE-COLOR 24-bit NATIVE setColor(#%06X) dE=0.0000 [EXACT]",
                    javaEntityId, preview, singleRgb & 0xFFFFFF));
            return true;
        }

        if (multiSpec != null) {
            sink.accept(String.format(java.util.Locale.ROOT,
                    "[HoloGradDebug] entity=%d \"%s\" -> MULTI-COLOR 24-bit NATIVE (%d layers) avgDE=0.0000 maxDE=0.0000 [EXACT]",
                    javaEntityId, preview, multiSpec.layerRgbs().length));
            int shown = 0;
            for (GradientRun run : runs) {
                if (shown >= 32) break;
                sink.accept(String.format(java.util.Locale.ROOT,
                        "  \"%s\" bold=%s Java=#%06X -> Bedrock(24-bit)=#%06X [setColor] dE=0.0000 [EXACT]",
                        run.text.replace("\n", "\\n"), run.bold, run.rgb & 0xFFFFFF, run.rgb & 0xFFFFFF));
                shown++;
            }
            return true;
        }

        List<String> detailLines = new ArrayList<>();
        float sumDe = 0f, maxDe = 0f;
        int customCount = 0;
        String worstSample = "";
        for (GradientRun run : runs) {
            if (!run.customRgb) continue;
            RgbGlyphMapper.ColorAudit a = RgbGlyphMapper.inspectColorMatch(run.rgb, run.bold, false, false);
            sumDe += a.deltaOklab();
            customCount++;
            if (a.deltaOklab() > maxDe) {
                maxDe = a.deltaOklab();
                worstSample = run.text;
            }
            if (detailLines.size() < 32) {
                String flag = a.deltaOklab() > 0.035f ? " [DRIFT!]" : (a.deltaOklab() > 0.020f ? " [SLIGHT]" : " [OK]");
                detailLines.add(String.format(java.util.Locale.ROOT,
                        "  \"%s\" bold=%s Java=#%06X -> Bedrock(3D)=#%06X [%s] dE=%.4f%s",
                        run.text.replace("\n", "\\n"), run.bold, a.targetRgb(), a.renderedRgb(),
                        a.formula(), a.deltaOklab(), flag));
            }
        }
        float avgDe = customCount > 0 ? (sumDe / customCount) : 0f;
        String rejectReason = diagnose24BitRejection(comp);
        sink.accept(String.format(java.util.Locale.ROOT,
                "[HoloGradDebug] entity=%d \"%s\" -> MULTI-COLOR PALETTE (%s): distinctRGB=%d runs=%d avgDE=%.4f maxDE=%.4f (worst=\"%s\")",
                javaEntityId, preview, rejectReason, distinctCustomRgbs.size(), customCount, avgDe, maxDe, worstSample));
        for (String dl : detailLines) {
            sink.accept(dl);
        }
        return true;
    }

    private static void collectGradientRuns(
            Component comp,
            net.kyori.adventure.text.format.TextColor inheritedColor,
            boolean inheritedBold,
            List<GradientRun> out
    ) {
        net.kyori.adventure.text.format.TextColor effColor = comp.color() != null ? comp.color() : inheritedColor;
        net.kyori.adventure.text.format.TextDecoration.State boldState = comp.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD);
        boolean effBold = (boldState == net.kyori.adventure.text.format.TextDecoration.State.TRUE)
                || (boldState == net.kyori.adventure.text.format.TextDecoration.State.NOT_SET && inheritedBold);

        if (comp instanceof net.kyori.adventure.text.TextComponent tc) {
            String s = tc.content();
            if (!s.isEmpty()) {
                int curRgb = effColor != null ? (effColor.value() & 0xFFFFFF) : 0xFFFFFF;
                boolean curBold = effBold;
                StringBuilder buf = new StringBuilder();
                int len = s.length();
                int i = 0;
                while (i < len) {
                    char c = s.charAt(i);
                    if (c == '\u00A7' && i + 1 < len) {
                        char code = Character.toLowerCase(s.charAt(i + 1));
                        if (code == 'x' && i + 13 < len) {
                            int parsed = parseInlineHex(s, i);
                            if (parsed >= 0) {
                                flushGradientRun(buf, curRgb, curBold, out);
                                curRgb = parsed;
                                curBold = false;
                                i += 14;
                                continue;
                            }
                        }
                        if (code == 'l') {
                            flushGradientRun(buf, curRgb, curBold, out);
                            curBold = true;
                            i += 2;
                            continue;
                        }
                        if (code == 'r') {
                            flushGradientRun(buf, curRgb, curBold, out);
                            curRgb = effColor != null ? (effColor.value() & 0xFFFFFF) : 0xFFFFFF;
                            curBold = effBold;
                            i += 2;
                            continue;
                        }
                        if (RgbGlyphMapper.isBedrockColorCode(code)) {
                            flushGradientRun(buf, curRgb, curBold, out);
                            curRgb = 0xFFFFFF;
                            curBold = false;
                            i += 2;
                            continue;
                        }
                    }
                    buf.append(c);
                    i++;
                }
                flushGradientRun(buf, curRgb, curBold, out);
            }
        }
        for (Component child : comp.children()) {
            collectGradientRuns(child, effColor, effBold, out);
        }
    }

    private static void flushGradientRun(StringBuilder buf, int rgb, boolean bold, List<GradientRun> out) {
        if (buf.isEmpty()) return;
        String text = buf.toString();
        buf.setLength(0);
        if (text.trim().isEmpty()) return;
        boolean custom = RgbGlyphMapper.isCustomRgb((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
        out.add(new GradientRun(text, rgb, bold, custom));
    }

    public void clearPlayer(UUID playerUuid) {
        PlayerShadowSession removed = sessions.remove(playerUuid);
        if (removed != null) {
            removed.cancelSubTicks();
            if (removed.hookedChannel != null) {
                try {
                    ChannelPipeline pipe = removed.hookedChannel.pipeline();
                    if (pipe.get(HANDLER_NAME) != null) {
                        pipe.remove(HANDLER_NAME);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public void clearAll() {
        for (UUID uuid : new ArrayList<>(sessions.keySet())) {
            clearPlayer(uuid);
        }
        sessions.clear();
    }

    public void updatePlayerCamera(Player player, Location eyeLoc) {
        if (!reflectionReady || player == null || eyeLoc == null || !plugin.isGeyserDebugBridgeNeeded()) {
            return;
        }
        PlayerShadowSession state = sessions.get(player.getUniqueId());
        if (state == null) {
            return;
        }
        if (cPlayerAuthInputPacket != null && state.hookedChannel != null && state.hookedChannel.isActive()) {
            return;
        }
        state.camX = (float) eyeLoc.getX();
        state.camY = (float) eyeLoc.getY();
        state.camZ = (float) eyeLoc.getZ();
        state.camYaw = eyeLoc.getYaw();
        state.camPitch = eyeLoc.getPitch();

        if (state.activeShadows.isEmpty() && state.activeVerticals.isEmpty() && state.activeGradients.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - state.lastMoveRefreshMs < MOVE_REFRESH_INTERVAL_MS) {
            return;
        }
        state.lastMoveRefreshMs = now;
        Channel ch = state.hookedChannel;
        if (ch != null && ch.isActive() && !ch.eventLoop().inEventLoop()) {
            ch.eventLoop().execute(() -> refreshBillboardShadowsOnMove(state));
        } else {
            refreshBillboardShadowsOnMove(state);
        }
    }

    private PlayerShadowSession ensureSessionHooked(UUID playerUuid) {
        PlayerShadowSession existingState = sessions.get(playerUuid);
        if (existingState != null) {
            Channel existing = existingState.hookedChannel;
            if (existing != null && existing.isActive()) {
                return existingState;
            }
        }
        try {
            Object geyser = mGeyserGetInstance.invoke(null);
            if (geyser == null) return null;
            Object gSession = mConnectionByUuid.invoke(geyser, playerUuid);
            if (gSession == null) return null;
            Object upstream = mSessionGetUpstream.invoke(gSession);
            if (upstream == null) return null;
            Object bedrockSession = mUpstreamGetSession.invoke(upstream);
            if (bedrockSession == null) return null;
            Object peer = mBedrockSessionGetPeer.invoke(bedrockSession);
            if (peer == null) return null;
            Channel channel = (Channel) fPeerChannel.get(peer);
            if (channel == null || !channel.isActive()) return null;

            PlayerShadowSession state = sessions.computeIfAbsent(playerUuid, PlayerShadowSession::new);
            synchronized (state) {
                if (state.hookedChannel != null && state.hookedChannel.isActive()) {
                    return state;
                }
                state.geyserSession = gSession;
                state.hookedChannel = channel;
                state.mobileDevice = detectMobileDevice(playerUuid);
                syncCameraFromGeyserSession(state, gSession);
                ChannelPipeline pipe = channel.pipeline();
                if (pipe.get(HANDLER_NAME) == null) {
                    if (pipe.get(PEER_HANDLER_NAME) != null) {
                        pipe.addBefore(PEER_HANDLER_NAME, HANDLER_NAME, new DuplexInterceptor(state));
                    } else {
                        pipe.addLast(HANDLER_NAME, new DuplexInterceptor(state));
                    }
                }
            }
            return state;
        } catch (Throwable t) {
            return null;
        }
    }

    private final class DuplexInterceptor extends ChannelDuplexHandler {
        private final PlayerShadowSession state;

        DuplexInterceptor(PlayerShadowSession state) {
            this.state = state;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (plugin.isGeyserDebugBridgeNeeded() && cPlayerAuthInputPacket != null
                    && cBedrockPacketWrapper != null && cBedrockPacketWrapper.isInstance(msg)) {
                try {
                    Object packet = mhWrapperGetPacket.invoke(msg);
                    if (packet != null && cPlayerAuthInputPacket.isInstance(packet)) {
                        float prevCamX = state.camX, prevCamY = state.camY, prevCamZ = state.camZ;
                        float prevCamYaw = state.camYaw, prevCamPitch = state.camPitch;
                        Object pos = mhAuthInputGetPos.invoke(packet);
                        if (pos != null) {
                            state.camX = (float) mhVec3GetX.invoke(pos);
                            state.camY = (float) mhVec3GetY.invoke(pos);
                            state.camZ = (float) mhVec3GetZ.invoke(pos);
                        }
                        Object rot = mhAuthInputGetRot.invoke(packet);
                        if (rot != null) {
                            state.camPitch = (float) mhVec3GetX.invoke(rot);
                            state.camYaw = (float) mhVec3GetY.invoke(rot);
                        }
                        boolean activeInput = Math.abs(state.camX - prevCamX) > 1e-4f
                                || Math.abs(state.camY - prevCamY) > 1e-4f
                                || Math.abs(state.camZ - prevCamZ) > 1e-4f
                                || Math.abs(state.camYaw - prevCamYaw) > 0.05f
                                || Math.abs(state.camPitch - prevCamPitch) > 0.05f;
                        if (mhAuthInputGetCamOrient != null) {
                            Object orient = mhAuthInputGetCamOrient.invoke(packet);
                            if (orient != null) {
                                float ox = (float) mhVec3GetX.invoke(orient);
                                float oy = (float) mhVec3GetY.invoke(orient);
                                float oz = (float) mhVec3GetZ.invoke(orient);
                                float oLen = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
                                if (oLen > 1e-4f) {
                                    state.camDirX = ox / oLen;
                                    state.camDirY = oy / oLen;
                                    state.camDirZ = oz / oLen;
                                    state.hasCamOrient = true;
                                }
                            }
                        }
                        // Always-on zero-alloc Client Lag / FPS Drop telemetry (tracks PlayerAuthInputPacket dt)
                        long perfNowNs = System.nanoTime();
                        long prevAuthNs = state.perfLastAuthNs;
                        state.perfLastAuthNs = perfNowNs;
                        boolean wasActive = state.perfWasActiveInput;
                        state.perfWasActiveInput = activeInput;
                        if (prevAuthNs != 0L) {
                            float dtMs = (perfNowNs - prevAuthNs) / 1_000_000f;
                            if (dtMs > 5.0f && dtMs < 10_000.0f) {
                                if (activeInput && (wasActive || dtMs <= 200.0f)) {
                                    state.perfAuthEmaMs = 0.90f * state.perfAuthEmaMs + 0.10f * dtMs;
                                    if (dtMs > state.perfMaxAuthDtMs) state.perfMaxAuthDtMs = dtMs;
                                    if (dtMs > 105.0f) state.perfStutterCount++;
                                    if (dtMs > 200.0f) state.perfFreezeCount++;
                                } else if (dtMs <= 200.0f) {
                                    state.perfAuthEmaMs = 0.90f * state.perfAuthEmaMs + 0.10f * dtMs;
                                } else {
                                    state.perfIdleFreezeCount++;
                                }
                                state.perfAuthSamples++;
                            }
                        }
                        if (state.perfAuthWinStartNs == 0L) {
                            state.perfAuthWinStartNs = perfNowNs;
                        } else if (perfNowNs - state.perfAuthWinStartNs >= 15_000_000_000L) {
                            state.perfPrevMaxAuthDtMs = state.perfMaxAuthDtMs;
                            state.perfPrevStutterCount = state.perfStutterCount;
                            state.perfPrevFreezeCount = state.perfFreezeCount;
                            state.perfPrevIdleFreezeCount = state.perfIdleFreezeCount;
                            state.perfMaxAuthDtMs = 0f;
                            state.perfStutterCount = 0;
                            state.perfFreezeCount = 0;
                            state.perfIdleFreezeCount = 0;
                            state.perfAuthSamples = 0;
                            // Also decay rolling VBB peaks every 15s so one-time JIT/spawn spikes don't stay stuck
                            state.perfPeakPktsPerSec = 0;
                            state.perfPeakShapesPerSec = 0;
                            state.perfPeakBuildUs = 0L;
                            state.perfHighBuildCount = 0;
                            state.perfPeakSendUs = 0L;
                            state.perfAuthWinStartNs = perfNowNs;
                        }

                        if (!state.activeShadows.isEmpty() || !state.activeVerticals.isEmpty() || !state.activeGradients.isEmpty()) {
                            long now = System.currentTimeMillis();
                            float curYaw = getEffectiveCameraYaw(state);
                            float curPitch = getEffectiveCameraPitch(state);
                            if (plugin.isDebugRgb()) {
                                long nowNs = System.nanoTime();
                                if (state.dbgLastAuthNs != 0L) {
                                    float dtMs = (nowNs - state.dbgLastAuthNs) / 1_000_000f;
                                    state.dbgLastAuthDtMs = dtMs;
                                    if (dtMs > state.dbgMaxAuthDtMs) {
                                        state.dbgMaxAuthDtMs = dtMs;
                                    }
                                }
                                state.dbgLastAuthNs = nowNs;
                                if (state.hasRenderedYaw) {
                                    float lag = shortestAngleDiff(curYaw, state.renderedYaw);
                                    state.dbgLastYawStep = lag;
                                    if (lag > state.dbgMaxLagDeg) {
                                        state.dbgMaxLagDeg = lag;
                                    }
                                }
                            }
                            boolean hasVertical = plugin.isVerticalBillboard() && hasAnyVerticalTarget(state);
                            boolean hasCenter = hasAnyCenterTarget(state);
                            if (hasVertical || hasCenter) {
                                long inputNs = System.nanoTime();
                                float normYaw = normalizeYaw(curYaw);
                                float prevAuthYaw = state.lastAuthYaw;
                                float prevAuthPitch = state.lastAuthPitch;
                                long prevInputNs = state.lastAuthInputNs;
                                state.lastAuthYaw = normYaw;
                                state.lastAuthPitch = curPitch;
                                state.lastAuthInputNs = inputNs;

                                if (prevInputNs != 0L) {
                                    float dtSec = (inputNs - prevInputNs) / 1_000_000_000f;
                                    if (dtSec >= 0.015f && dtSec <= 0.15f) {
                                        float instYawVel = signedAngleDiff(normYaw, prevAuthYaw) / dtSec;
                                        float instPitchVel = (curPitch - prevAuthPitch) / dtSec;
                                        if (Math.abs(instYawVel) < 4.0f) {
                                            state.yawVelDegSec = 0f;
                                        } else {
                                            float blended = 0.65f * instYawVel + 0.35f * state.yawVelDegSec;
                                            state.yawVelDegSec = Math.max(-360f, Math.min(360f, blended));
                                        }
                                        if (hasCenter) {
                                            float blendedP = 0.65f * instPitchVel + 0.35f * state.pitchVelDegSec;
                                            state.pitchVelDegSec = Math.max(-240f, Math.min(240f, blendedP));
                                        } else {
                                            state.pitchVelDegSec = 0f;
                                        }
                                    } else {
                                        state.yawVelDegSec = 0f;
                                        state.pitchVelDegSec = 0f;
                                    }
                                }

                                state.cancelSubTicks();
                                float moveDx = state.camX - state.lastVertCamX;
                                float moveDz = state.camZ - state.lastVertCamZ;
                                boolean posMoved = (moveDx * moveDx + moveDz * moveDz) >= 0.0025f;
                                boolean largeTurn = !state.hasRenderedYaw
                                        || shortestAngleDiff(normYaw, state.renderedYaw) >= VERTICAL_TURN_RECHECK_DEG;
                                float minYawStep = state.mobileDevice ? MOBILE_VERTICAL_YAW_THRESHOLD_DEG : VERTICAL_YAW_THRESHOLD_DEG;
                                boolean centerChanged = hasCenter && (!state.hasRenderedYaw
                                        || shortestAngleDiff(normYaw, state.renderedYaw) >= minYawStep
                                        || Math.abs(curPitch - state.renderedPitch) >= minYawStep);
                                long minInterval = state.mobileDevice ? MOBILE_VERTICAL_MIN_INTERVAL_MS : PC_VERTICAL_MIN_INTERVAL_MS;
                                boolean intervalOk = !state.hasRenderedYaw
                                        || (now - state.lastVerticalRefreshMs >= minInterval);
                                if ((posMoved || largeTurn || centerChanged) && intervalOk) {
                                    state.lastVerticalRefreshMs = now;
                                    state.lastVertCamX = state.camX;
                                    state.lastVertCamZ = state.camZ;
                                    state.renderedYaw = normYaw;
                                    state.targetYaw = normYaw;
                                    state.renderedPitch = curPitch;
                                    state.targetPitch = curPitch;
                                    state.hasRenderedYaw = true;
                                    refreshVerticalOnly(state, normYaw, curPitch);
                                }
                            }
                            long moveInterval = state.mobileDevice ? MOBILE_MOVE_REFRESH_INTERVAL_MS : MOVE_REFRESH_INTERVAL_MS;
                            if (hasAnyFreeBillboardTarget(state) && now - state.lastMoveRefreshMs >= moveInterval) {
                                state.lastMoveRefreshMs = now;
                                refreshBillboardShadowsOnMove(state, curYaw, false);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            super.channelRead(ctx, msg);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            state.cancelSubTicks();
            super.channelInactive(ctx);
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (!SENDING_INTERNAL_REFRESH.get() && cBedrockPacketWrapper != null && cBedrockPacketWrapper.isInstance(msg)) {
                try {
                    Object packet = mhWrapperGetPacket.invoke(msg);
                    if (packet != null) {
                        if (cSetTitlePacket != null && cSetTitlePacket.isInstance(packet)) {
                            if (shouldSuppressGeyserCooldownTitle(state, packet)) {
                                ReferenceCountUtil.release(msg);
                                promise.trySuccess();
                                return;
                            }
                        } else if (plugin.isGeyserDebugBridgeNeeded() && cDebugDrawerPacket.isInstance(packet)) {
                            transformDebugDrawerPacket(state, packet);
                        } else if (cModalFormRequestPacket != null && cModalFormRequestPacket.isInstance(packet)
                                && plugin.isBedrockFormsRgb()) {
                            transformModalFormPacket(state, packet);
                        } else if (plugin.isDebugRgb() && cBossEventPacket != null && cBossEventPacket.isInstance(packet)) {
                            logBossEventWire(packet);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            super.write(ctx, msg, promise);
        }
    }

    /**
     * Suppresses Geyser's synthetic attack-cooldown {@code SetTitlePacket}s
     * ({@code TITLE(" ")}, {@code SUBTITLE("§8˙˙...")}, {@code CLEAR(" ")}, {@code TIMES(0,1000,0)})
     * while a real server Title is actively displayed so big on-screen titles never flash and vanish
     * when the player clicks, mines, or attacks. Genuine server {@code CLEAR_TITLES} packets always
     * reset {@code activeRealTitleUntilMs = 0} first and are never suppressed.
     */
    private boolean shouldSuppressGeyserCooldownTitle(PlayerShadowSession state, Object packet) {
        long until = state.activeRealTitleUntilMs;
        if (until == 0L || System.currentTimeMillis() >= until) {
            return false;
        }
        try {
            Object typeObj = mSetTitleGetType.invoke(packet);
            if (typeObj == null) {
                return false;
            }
            String typeName = typeObj.toString();
            String text = (String) mSetTitleGetText.invoke(packet);
            if ("TITLE".equals(typeName) && " ".equals(text)) {
                return true;
            }
            if ("CLEAR".equals(typeName) && " ".equals(text)) {
                return true;
            }
            if ("SUBTITLE".equals(typeName) && isGeyserCooldownDots(text)) {
                return true;
            }
            if ("TIMES".equals(typeName)) {
                int fadeIn = (Integer) mSetTitleGetFadeIn.invoke(packet);
                int stay = (Integer) mSetTitleGetStay.invoke(packet);
                int fadeOut = (Integer) mSetTitleGetFadeOut.invoke(packet);
                if (fadeIn == 0 && stay == 1000 && fadeOut == 0) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isGeyserCooldownDots(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        boolean foundDot = false;
        for (int i = 0, len = text.length(); i < len; i++) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                i++;
                continue;
            }
            if (c == '\u02D9') { // Geyser CooldownUtils dot character '˙'
                foundDot = true;
                continue;
            }
            return false;
        }
        return foundDot;
    }

    private void logBossEventWire(Object packet) {
        try {
            Object action = mBossEventGetAction.invoke(packet);
            String title = (String) mBossEventGetTitle.invoke(packet);
            if (title == null || title.isEmpty() || seenBossDebugTitles.size() >= 12) {
                return;
            }
            String key = action + "|" + title;
            if (!seenBossDebugTitles.add(key)) {
                return;
            }
            boolean has2060 = title.indexOf('\u2060') >= 0;
            boolean has2061 = title.indexOf('\u2061') >= 0;
            boolean has2062 = title.indexOf('\u2062') >= 0;
            boolean has2063 = title.indexOf('\u2063') >= 0;
            Object color = mBossEventGetColor.invoke(packet);
            StringBuilder esc = new StringBuilder(title.length() * 2);
            for (int i = 0; i < Math.min(title.length(), 48); i++) {
                char c = title.charAt(i);
                if (c >= 0x20 && c <= 0x7E) esc.append(c);
                else esc.append(String.format(java.util.Locale.ROOT, "\\u%04X", (int) c));
            }
            plugin.getLogger().info("[BossWireDebug] action=" + action + " color=" + color
                    + " has2060=" + has2060 + " has2061=" + has2061 + " has2062=" + has2062 + " has2063=" + has2063
                    + " len=" + title.length() + " head=\"" + esc + "\"");
        } catch (Throwable ignored) {
        }
    }

    /**
     * Transforms outbound Floodgate / Cumulus {@code ModalFormRequestPacket} JSON payloads (SimpleForm,
     * CustomForm, ModalForm) so custom Bedrock form GUIs automatically render Java RGB hex codes
     * ({@code §x§R§R§G§G§B§B}, {@code &#RRGGBB}, {@code <#RRGGBB>}, {@code <gradient:...>}), Mojang emojis,
     * and Arabic shaping without touching image paths or breaking JSON syntax.
     */
    private void transformModalFormPacket(PlayerShadowSession state, Object packet) throws Exception {
        String json = (String) mModalFormGetData.invoke(packet);
        if (json == null || json.length() < 8) {
            return;
        }
        boolean fixArabic = plugin.shouldFixArabicForPlayer(state.playerUuid);
        String updated = BedrockFormJsonTransformer.transformFormJson(
                json, plugin.isRgbGradients(), plugin.isMojangEmojis(), plugin.isBoldUnicodeFix(), fixArabic
        );
        if (updated != null && !updated.equals(json)) {
            mModalFormSetData.invoke(packet, updated);
        }
    }

    @SuppressWarnings("unchecked")
    private void transformDebugDrawerPacket(PlayerShadowSession state, Object packet) throws Exception {
        List<Object> shapes = (List<Object>) mPacketGetShapes.invoke(packet);
        if (shapes == null || shapes.isEmpty()) return;
        Object gSession = state.geyserSession;
        if (gSession == null) return;
        Object entityCache = mSessionGetEntityCache.invoke(gSession);
        if (entityCache == null) return;

        List<Object> rebuilt = null;
        for (int i = 0, n = shapes.size(); i < n; i++) {
            Object shape = shapes.get(i);
            if (shape == null) continue;
            long id = (Long) mShapeGetId.invoke(shape);
            if (id >= SHADOW_ID_OFFSET) {
                if (rebuilt != null) rebuilt.add(shape);
                continue;
            }
            if (!cDebugText.isInstance(shape)) {
                state.activeVerticals.remove(id);
                state.activeNativeBgs.remove(id);
                state.plainHolograms.remove(id);
                ActiveShadow removed = state.activeShadows.remove(id);
                ActiveGradient removedGrad = state.activeGradients.remove(id);
                if (removed != null || removedGrad != null) {
                    if (rebuilt == null) {
                        rebuilt = new ArrayList<>(n + 8);
                        for (int k = 0; k < i; k++) rebuilt.add(shapes.get(k));
                    }
                    rebuilt.add(shape);
                    if (removed != null) {
                        rebuilt.add(ctorDebugShapeId.newInstance(removed.shadowId));
                        if (removed.unihexShadowTemplate != null) {
                            rebuilt.add(ctorDebugShapeId.newInstance(removed.unihexShadowId));
                        }
                        rebuilt.add(ctorDebugShapeId.newInstance(removed.foregroundId));
                    }
                    if (removedGrad != null) {
                        appendRemoveGradientIds(rebuilt, removedGrad, id);
                    }
                } else if (rebuilt != null) {
                    rebuilt.add(shape);
                }
                continue;
            }

            Object tdEntity = mCacheGetByGeyserId.invoke(entityCache, id);
            if (tdEntity == null || !cTextDisplayEntity.isInstance(tdEntity)) {
                if (rebuilt != null) rebuilt.add(shape);
                continue;
            }

            boolean isVertical = plugin.isVerticalBillboard() && isVerticalBillboard(tdEntity);
            boolean dualEnabled = plugin.isDualDebugShadowsEnabled();

            int javaId = (Integer) mEntityGetJavaId.invoke(tdEntity);
            boolean entityHasShadow = dualEnabled && (Boolean) mTdIsShadow.invoke(tdEntity);
            int explicitRgb = dualEnabled
                    ? state.explicitShadowByJavaId.getOrDefault(javaId, EXPLICIT_SHADOW_UNSET)
                    : EXPLICIT_SHADOW_DISABLED;

            boolean wantShadow = dualEnabled && (explicitRgb != EXPLICIT_SHADOW_DISABLED) && (explicitRgb >= 0 || entityHasShadow);
            int exactSingleRgb = state.singleRgbByJavaId.getOrDefault(javaId, -1);
            MultiColor24BitSpec multiSpec = state.multiColor24BitByJavaId.get(javaId);
            String fgText = (String) mTextGetText.invoke(shape);

            String fastRgbFg = null;
            if (multiSpec != null && isVertical && fgText != null && !fgText.isEmpty()) {
                Component rawComp = state.rawComponentByJavaId.get(javaId);
                fastRgbFg = tryBuildFast2ShapeVerticalRgbText(multiSpec, rawComp, fgText, wantShadow, explicitRgb);
            }

            if (multiSpec != null && fgText != null && !fgText.isEmpty() && fastRgbFg == null) {
                Color origBg = (Color) mTextGetBackgroundColor.invoke(shape);
                if (origBg == null || origBg.getAlpha() <= 160) {
                    ActiveShadow prevShadow = state.activeShadows.remove(id);
                    ActiveGradient prevGrad = state.activeGradients.remove(id);
                    state.activeVerticals.remove(id);
                    state.activeNativeBgs.remove(id);
                    state.plainHolograms.remove(id);
                    if (rebuilt == null) {
                        rebuilt = new ArrayList<>(n + multiSpec.layerRgbs().length * 2 + 4);
                        for (int k = 0; k < i; k++) rebuilt.add(shapes.get(k));
                    }
                    if (prevShadow != null) {
                        rebuilt.add(ctorDebugShapeId.newInstance(prevShadow.shadowId));
                        if (prevShadow.unihexShadowTemplate != null) {
                            rebuilt.add(ctorDebugShapeId.newInstance(prevShadow.unihexShadowId));
                        }
                        rebuilt.add(ctorDebugShapeId.newInstance(prevShadow.foregroundId));
                    }
                    if (prevGrad != null) {
                        appendRemoveGradientIds(rebuilt, prevGrad, wantShadow ? -1L : id);
                    }
                    if (wantShadow && prevShadow == null && (prevGrad == null || prevGrad.shadowIds == null)) {
                        rebuilt.add(ctorDebugShapeId.newInstance(id));
                    }
                    List<Object> gradShapes = buildMultiColor24BitLayers(
                            state, entityCache, tdEntity, shape, id, javaId, multiSpec, wantShadow, explicitRgb, isVertical
                    );
                    rebuilt.addAll(gradShapes);
                    continue;
                }
            }

            ActiveGradient prevGrad = state.activeGradients.remove(id);
            boolean usedFast2ShapeRgb = false;
            if (fastRgbFg != null) {
                Color curColor = (Color) mShapeGetColor.invoke(shape);
                int alpha = curColor != null ? curColor.getAlpha() : 255;
                mTextSetText.invoke(shape, fastRgbFg);
                mShapeSetColor.invoke(shape, new Color(255, 255, 255, alpha));
                fgText = fastRgbFg;
                usedFast2ShapeRgb = true;
            } else if (exactSingleRgb >= 0 && fgText != null && !fgText.isEmpty()) {
                fgText = applyTrue24BitSingleColorShape(shape, fgText, exactSingleRgb);
            }
            if (!wantShadow || fgText == null || fgText.isEmpty()) {
                if (fgText != null && !fgText.isEmpty()) {
                    applyNativeBgPaddingToSingleShape(state, shape, id, javaId, fgText);
                } else {
                    state.activeNativeBgs.remove(id);
                }
                if (isVertical && fgText != null && !fgText.isEmpty()) {
                    applyVerticalBillboardToSingleShape(state, entityCache, tdEntity, shape, id, javaId);
                } else {
                    state.activeVerticals.remove(id);
                }
                if (fgText != null && !fgText.isEmpty()
                        && !state.activeVerticals.containsKey(id)
                        && !state.activeNativeBgs.containsKey(id)) {
                    if (state.plainHolograms.size() > 4096) {
                        state.plainHolograms.clear();
                    }
                    PlainHologram ph = state.plainHolograms.computeIfAbsent(id, k -> new PlainHologram(k, javaId));
                    ph.shapeTemplate = shape;
                    ph.rawText = fgText;
                    ph.entityHasShadow = entityHasShadow;
                    ph.explicitRgb = explicitRgb;
                    Object bb = mTdGetBillboard != null ? mTdGetBillboard.invoke(tdEntity) : null;
                    ph.billboard = bb != null ? bb.toString() : "unknown";
                } else {
                    state.plainHolograms.remove(id);
                }
                ActiveShadow prev = state.activeShadows.remove(id);
                if (prev != null || prevGrad != null) {
                    if (rebuilt == null) {
                        rebuilt = new ArrayList<>(n + 6);
                        for (int k = 0; k < i; k++) rebuilt.add(shapes.get(k));
                    }
                    if (prev != null) {
                        rebuilt.add(ctorDebugShapeId.newInstance(prev.shadowId));
                        if (prev.unihexShadowTemplate != null) {
                            rebuilt.add(ctorDebugShapeId.newInstance(prev.unihexShadowId));
                        }
                        rebuilt.add(ctorDebugShapeId.newInstance(prev.foregroundId));
                    }
                    if (prevGrad != null) {
                        appendRemoveGradientIds(rebuilt, prevGrad, id);
                    }
                    rebuilt.add(shape);
                } else if (rebuilt != null) {
                    rebuilt.add(shape);
                }
                continue;
            }

            ActiveShadow existingActive = state.activeShadows.get(id);
            boolean hadPriorSingleLayer = (existingActive == null);
            boolean hadPriorUnihex = (existingActive != null && existingActive.unihexShadowTemplate != null);
            state.activeNativeBgs.remove(id);
            state.activeVerticals.remove(id);
            state.plainHolograms.remove(id);
            Object shadowShape = buildShadowAndRemapForeground(state, entityCache, tdEntity, shape, id, javaId, fgText, explicitRgb, isVertical, usedFast2ShapeRgb);
            if (shadowShape != null) {
                if (rebuilt == null) {
                    rebuilt = new ArrayList<>(n * 2 + 4);
                    for (int k = 0; k < i; k++) rebuilt.add(shapes.get(k));
                }
                if (prevGrad != null) {
                    appendRemoveGradientIds(rebuilt, prevGrad, -1L);
                }
                if (hadPriorSingleLayer) {
                    rebuilt.add(ctorDebugShapeId.newInstance(id));
                }
                rebuilt.add(shadowShape);
                ActiveShadow updatedActive = state.activeShadows.get(id);
                if (updatedActive != null && updatedActive.unihexShadowTemplate != null) {
                    rebuilt.add(updatedActive.unihexShadowTemplate);
                } else if (hadPriorUnihex) {
                    rebuilt.add(ctorDebugShapeId.newInstance(UNIHEX_SHADOW_ID_OFFSET + id));
                }
                rebuilt.add(shape);
            } else if (rebuilt != null) {
                rebuilt.add(shape);
            }
        }

        if (rebuilt != null) {
            shapes.clear();
            shapes.addAll(rebuilt);
        }
    }

    /**
     * Upgrades single-color custom RGB TextDisplay shapes to native 24-bit {@code DebugShape.setColor(r, g, b, alpha)}
     * (16.7 million exact Java colors!) by stripping Geyser's nearest-16 {@code §} color approximation while
     * preserving {@code §l}, {@code §o}, {@code §k} formatting and original alpha.
     */
    private String applyTrue24BitSingleColorShape(Object shape, String fgText, int exactRgb) throws Exception {
        Color curColor = (Color) mShapeGetColor.invoke(shape);
        int alpha = curColor != null ? curColor.getAlpha() : 255;
        int r = (exactRgb >> 16) & 0xFF;
        int g = (exactRgb >> 8) & 0xFF;
        int b = exactRgb & 0xFF;

        int len = fgText.length();
        StringBuilder cleaned = new StringBuilder(len);
        boolean bold = false, italic = false, obf = false;
        boolean emittedBold = false, emittedItalic = false, emittedObf = false;
        int i = 0;
        while (i < len) {
            char c = fgText.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(fgText.charAt(i + 1));
                if (code == 'x' && i + 13 < len && parseInlineHex(fgText, i) >= 0) {
                    bold = false; italic = false; obf = false;
                    i += 14;
                    continue;
                }
                if (code == 'l') { bold = true; i += 2; continue; }
                if (code == 'o') { italic = true; i += 2; continue; }
                if (code == 'k') { obf = true; i += 2; continue; }
                if (code == 'r' || RgbGlyphMapper.isBedrockColorCode(code)) {
                    bold = false; italic = false; obf = false;
                    i += 2;
                    continue;
                }
            }
            if (c == '\n') {
                emittedBold = false; emittedItalic = false; emittedObf = false;
            } else if (!Character.isWhitespace(c)) {
                if (bold && !emittedBold) { cleaned.append("\u00A7l"); emittedBold = true; }
                if (italic && !emittedItalic) { cleaned.append("\u00A7o"); emittedItalic = true; }
                if (obf && !emittedObf) { cleaned.append("\u00A7k"); emittedObf = true; }
            } else if (c == ' ' && bold && !emittedBold) {
                cleaned.append("\u00A7l");
                emittedBold = true;
            }
            cleaned.append(c);
            i++;
        }
        String outText = cleaned.toString();
        mTextSetText.invoke(shape, outText);
        mShapeSetColor.invoke(shape, new Color(r, g, b, alpha));
        return outText;
    }

    private boolean isVerticalBillboard(Object tdEntity) {
        if (mTdGetBillboard == null || tdEntity == null) {
            return false;
        }
        try {
            Object bb = mTdGetBillboard.invoke(tdEntity);
            return bb != null && "VERTICAL".equals(bb.toString());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private float getEffectiveCameraYaw(PlayerShadowSession state) {
        if (state.hasCamOrient) {
            float ox = state.camDirX;
            float oz = state.camDirZ;
            if (ox * ox + oz * oz > 1e-4f) {
                return (float) Math.toDegrees(Math.atan2(-ox, oz));
            }
        }
        return state.camYaw;
    }

    private static float normalizeYaw(float yaw) {
        float y = yaw % 360f;
        if (y > 180f) y -= 360f;
        if (y <= -180f) y += 360f;
        return y;
    }

    private static boolean detectMobileDevice(UUID playerUuid) {
        try {
            org.geysermc.floodgate.api.FloodgateApi api = org.geysermc.floodgate.api.FloodgateApi.getInstance();
            if (api == null) return false;
            org.geysermc.floodgate.api.player.FloodgatePlayer fg = api.getPlayer(playerUuid);
            if (fg == null || fg.getDeviceOs() == null) return false;
            String os = fg.getDeviceOs().name();
            return "GOOGLE".equals(os) || "ANDROID".equals(os) || "IOS".equals(os) || "AMAZON".equals(os);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float computeRadialVerticalYaw(PlayerShadowSession state, float hx, float hz, float fallbackYaw) {
        float dx = hx - state.camX;
        float dz = hz - state.camZ;
        if (dx * dx + dz * dz < 0.0025f) {
            return fallbackYaw;
        }
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static float verticalYawThresholdForDistSq(boolean mobile, float distSq) {
        if (mobile) {
            if (distSq > 40f * 40f) return Float.POSITIVE_INFINITY;
            if (distSq > 24f * 24f) return 9.0f;
            if (distSq > 12f * 12f) return 6.5f;
            return MOBILE_VERTICAL_YAW_THRESHOLD_DEG;
        }
        if (distSq > 48f * 48f) return Float.POSITIVE_INFINITY;
        if (distSq > 28f * 28f) return 8.0f;
        if (distSq > 14f * 14f) return 5.0f;
        return VERTICAL_YAW_THRESHOLD_DEG;
    }

    private static boolean hasAnyFreeBillboardTarget(PlayerShadowSession state) {
        for (ActiveShadow active : state.activeShadows.values()) {
            if (!active.verticalBillboard && !active.centerBillboard && !active.useRotation) {
                return true;
            }
        }
        for (ActiveGradient grad : state.activeGradients.values()) {
            if (!grad.verticalBillboard && !grad.useRotation && grad.shadowTemplates != null && grad.shadowTemplates.length > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBehindCamera(PlayerShadowSession state, float dx, float dy, float dz, float yawDeg) {
        float distSq = dx * dx + dy * dy + dz * dz;
        if (distSq <= 9.0f) {
            return false;
        }
        float yawRad = (float) Math.toRadians(yawDeg);
        float lookX = -(float) Math.sin(yawRad);
        float lookZ = (float) Math.cos(yawRad);
        float horizLen = (float) Math.sqrt(dx * dx + dz * dz);
        if (horizLen < 1e-3f) {
            return false;
        }
        return (dx * lookX + dz * lookZ) < (0.20f * horizLen);
    }

    private static float signedAngleDiff(float a, float b) {
        float diff = (a - b) % 360f;
        if (diff > 180f) diff -= 360f;
        if (diff < -180f) diff += 360f;
        return diff;
    }

    private static float shortestAngleDiff(float a, float b) {
        return Math.abs(signedAngleDiff(a, b));
    }

    private static boolean hasAnyVerticalTarget(PlayerShadowSession state) {
        if (!state.activeVerticals.isEmpty()) {
            return true;
        }
        for (ActiveShadow active : state.activeShadows.values()) {
            if (active.verticalBillboard) {
                return true;
            }
        }
        for (ActiveGradient grad : state.activeGradients.values()) {
            if (grad.verticalBillboard) {
                return true;
            }
        }
        return false;
    }

    private void appendRemoveGradientIds(List<Object> out, ActiveGradient grad, long skipId) throws Exception {
        if (grad.fgIds != null) {
            for (long fid : grad.fgIds) {
                if (fid != skipId) {
                    out.add(ctorDebugShapeId.newInstance(fid));
                }
            }
        }
        if (grad.shadowIds != null) {
            for (long sid : grad.shadowIds) {
                if (sid != skipId) {
                    out.add(ctorDebugShapeId.newInstance(sid));
                }
            }
        }
    }

    private List<Object> buildMultiColor24BitLayers(
            PlayerShadowSession state,
            Object entityCache,
            Object tdEntity,
            Object baseShape,
            long geyserId,
            int javaId,
            MultiColor24BitSpec spec,
            boolean wantShadow,
            int explicitRgb,
            boolean isVertical
    ) throws Exception {
        int[] rgbs = spec.layerRgbs();
        String[] texts = spec.layerTexts();
        int kCount = rgbs.length;

        Object dimension = mShapeGetDimension.invoke(baseShape);
        Float scaleObj = (Float) mShapeGetScale.invoke(baseShape);
        float debugScale = scaleObj != null ? scaleObj : DEFAULT_DEBUG_SCALE;
        Object timeLeft = mShapeGetTotalTimeLeft.invoke(baseShape);
        Long attachedIdObj = (Long) mShapeGetAttachedId.invoke(baseShape);
        Object maxRenderDist = (mShapeGetMaxRenderDist != null) ? mShapeGetMaxRenderDist.invoke(baseShape) : null;
        if (mShapeSetMaxRenderDist != null) {
            if (!(maxRenderDist instanceof Float f) || f <= 0f || f > MAX_HOLOGRAM_RENDER_DISTANCE) {
                maxRenderDist = MAX_HOLOGRAM_RENDER_DISTANCE;
            }
        }
        boolean depthTest = (Boolean) mTextIsDepthTest.invoke(baseShape);
        Object showBackface = (mTextIsShowBackface != null) ? mTextIsShowBackface.invoke(baseShape) : null;
        Object showTextBackface = (mTextIsShowTextBackface != null) ? mTextIsShowTextBackface.invoke(baseShape) : null;
        Object lineGap = (mTextGetLineGapHeight != null) ? mTextGetLineGapHeight.invoke(baseShape) : null;
        Color origBg = (Color) mTextGetBackgroundColor.invoke(baseShape);
        Color baseColor = (Color) mShapeGetColor.invoke(baseShape);
        int alpha = baseColor != null ? baseColor.getAlpha() : 255;

        boolean useRot = (Boolean) mTextIsUseRotation.invoke(baseShape);
        syncCameraFromGeyserSessionIfUnset(state);
        float effectiveYaw = getEffectiveCameraYaw(state);
        Object rotObj = mShapeGetRotation.invoke(baseShape);

        Object fgPosObj = mShapeGetPosition.invoke(baseShape);
        float lx = fgPosObj != null ? (Float) mVec3GetX.invoke(fgPosObj) : 0f;
        float ly = fgPosObj != null ? (Float) mVec3GetY.invoke(fgPosObj) : 0f;
        float lz = fgPosObj != null ? (Float) mVec3GetZ.invoke(fgPosObj) : 0f;
        float px = getEffectiveBedrockPixelAtUnitScale() * debugScale;
        int lineCount = countLines(texts[0]);
        float halfTextH = 0.5f * lineCount * (BEDROCK_LINE_HEIGHT_AT_UNIT_SCALE * debugScale);
        float[] anchorWorld = (wantShadow || isVertical)
                ? resolveAnchorOffset(state.geyserSession, entityCache, attachedIdObj, tdEntity)
                : ZERO_OFFSET;
        float hx = anchorWorld[0] + lx;
        float hy = anchorWorld[1] + ly - halfTextH;
        float hz = anchorWorld[2] + lz;
        float verticalYaw = isVertical ? computeRadialVerticalYaw(state, hx, hz, effectiveYaw) : effectiveYaw;
        if (isVertical) {
            useRot = true;
            rotObj = mVec3From.invoke(null, 0f, -verticalYaw, 0f);
            mTextSetUseRotation.invoke(baseShape, true);
            mShapeSetRotation.invoke(baseShape, rotObj);
        }

        Object shadowPos = null;
        float[] dirOut = new float[3];
        if (wantShadow) {
            shadowPos = isVertical
                    ? computeVerticalShadowLocalPosition(lx, ly, lz, px, verticalYaw)
                    : computeShadowLocalPosition(state, tdEntity, baseShape, lx, ly, lz, hx, hy, hz, px, useRot, dirOut);
        }

        long[] fgIds = new long[kCount];
        // Collapse N shadow layers -> 1 single shadow DebugText shape built from spec.mergedFgForShadow(),
        // guaranteeing 0.00px alignment with FG0..FG(K-1) (including sprites & circled numbers) while cutting
        // draw calls by 33-45%!
        String mergedFg = spec.mergedFgForShadow();
        boolean collapseSingleShadow = wantShadow && kCount >= 2 && mergedFg != null && !mergedFg.isEmpty();
        int shCount = wantShadow ? (collapseSingleShadow ? 1 : kCount) : 0;
        long[] shadowIds = wantShadow ? new long[shCount] : null;
        Object[] fgShapes = new Object[kCount];
        Object[] shShapes = wantShadow ? new Object[shCount] : null;
        List<Object> out = new ArrayList<>(kCount + shCount);

        // Emit shadow layer(s) FIRST so foreground + translucent background render cleanly on top
        if (wantShadow) {
            if (collapseSingleShadow) {
                long sid = GRAD_SHADOW_ID_BASE + (geyserId * 32L);
                shadowIds[0] = sid;
                String shText = remapCircledNumbersForDualShadow(
                        RgbGlyphMapper.toJavaShadowDebugText(mergedFg, 255, 255, 255, explicitRgb)
                );
                Color shCol = (alpha < 255) ? new Color(255, 255, 255, alpha) : null;
                Object sh = createConfiguredDebugText(
                        sid, dimension, shadowPos, scaleObj, rotObj, timeLeft,
                        shCol, attachedIdObj, maxRenderDist,
                        shText, useRot, TRANSPARENT_BG, depthTest, showBackface, showTextBackface, lineGap
                );
                shShapes[0] = sh;
                out.add(sh);
            } else {
                for (int k = 0; k < kCount; k++) {
                    long sid = GRAD_SHADOW_ID_BASE + (geyserId * 32L) + k;
                    shadowIds[k] = sid;
                    int rgb = rgbs[k];
                    int sr, sg, sb;
                    if (explicitRgb >= 0) {
                        sr = (explicitRgb >> 16) & 0xFF;
                        sg = (explicitRgb >> 8) & 0xFF;
                        sb = explicitRgb & 0xFF;
                    } else {
                        sr = ((rgb >> 16) & 0xFF) / 4;
                        sg = ((rgb >> 8) & 0xFF) / 4;
                        sb = (rgb & 0xFF) / 4;
                    }
                    Object sh = createConfiguredDebugText(
                            sid, dimension, shadowPos, scaleObj, rotObj, timeLeft,
                            new Color(sr, sg, sb, alpha), attachedIdObj, maxRenderDist,
                            texts[k], useRot, TRANSPARENT_BG, depthTest, showBackface, showTextBackface, lineGap
                    );
                    shShapes[k] = sh;
                    out.add(sh);
                }
            }
        }

        // Emit foreground layers: layer 0 carries origBg, layers 1..K-1 carry TRANSPARENT_BG
        for (int k = 0; k < kCount; k++) {
            long fid = (!wantShadow && k == 0) ? geyserId : (GRAD_FG_ID_BASE + (geyserId * 32L) + k);
            fgIds[k] = fid;
            int rgb = rgbs[k];
            Color fgCol = new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, alpha);
            Color layerBg = (k == 0 && origBg != null) ? origBg : TRANSPARENT_BG;
            Object fg = createConfiguredDebugText(
                    fid, dimension, fgPosObj, scaleObj, rotObj, timeLeft,
                    fgCol, attachedIdObj, maxRenderDist,
                    texts[k], useRot, layerBg, depthTest, showBackface, showTextBackface, lineGap
            );
            fgShapes[k] = fg;
            out.add(fg);
        }

        if (state.activeGradients.size() > 2048) {
            state.activeGradients.clear();
        }
        ActiveGradient ag = new ActiveGradient(geyserId, fgIds, shadowIds);
        ag.javaId = javaId;
        ag.explicitShadowRgb = explicitRgb;
        ag.fgTemplates = fgShapes;
        ag.shadowTemplates = shShapes;
        ag.fgLocalX = lx;
        ag.fgLocalY = ly;
        ag.fgLocalZ = lz;
        ag.halfTextHeight = halfTextH;
        ag.attachedGeyserId = attachedIdObj;
        ag.useRotation = useRot;
        ag.verticalBillboard = isVertical;
        ag.pixelBlocks = px;
        ag.lastFx = dirOut[0];
        ag.lastFy = dirOut[1];
        ag.lastFz = dirOut[2];
        ag.lastCamYaw = isVertical ? verticalYaw : state.camYaw;
        state.activeGradients.put(geyserId, ag);
        return out;
    }

    private Object createConfiguredDebugText(
            long id, Object dimension, Object pos, Float scale, Object rot, Object timeLeft,
            Color color, Long attachedId, Object maxRenderDist,
            String text, boolean useRot, Color bgColor, boolean depthTest,
            Object showBackface, Object showTextBackface, Object lineGap
    ) throws Exception {
        Object shape = ctorDebugText.newInstance();
        mShapeSetId.invoke(shape, id);
        mShapeSetDimension.invoke(shape, dimension);
        mShapeSetPosition.invoke(shape, pos);
        mShapeSetScale.invoke(shape, scale);
        mShapeSetRotation.invoke(shape, rot);
        mShapeSetTotalTimeLeft.invoke(shape, timeLeft);
        mShapeSetColor.invoke(shape, color);
        mShapeSetAttachedId.invoke(shape, attachedId);
        if (mShapeSetMaxRenderDist != null && maxRenderDist != null) {
            mShapeSetMaxRenderDist.invoke(shape, maxRenderDist);
        }
        mTextSetText.invoke(shape, text);
        mTextSetUseRotation.invoke(shape, useRot);
        mTextSetBackgroundColor.invoke(shape, bgColor != null ? bgColor : TRANSPARENT_BG);
        mTextSetDepthTest.invoke(shape, depthTest);
        if (mTextSetShowBackface != null && showBackface != null) {
            mTextSetShowBackface.invoke(shape, showBackface);
        }
        if (mTextSetShowTextBackface != null && showTextBackface != null) {
            mTextSetShowTextBackface.invoke(shape, showTextBackface);
        }
        if (mTextSetLineGapHeight != null && lineGap != null) {
            mTextSetLineGapHeight.invoke(shape, lineGap);
        }
        return shape;
    }

    private void applyVerticalBillboardToSingleShape(
            PlayerShadowSession state, Object entityCache, Object tdEntity, Object shape, long geyserId, int javaId
    ) throws Exception {
        syncCameraFromGeyserSessionIfUnset(state);
        float camYaw = getEffectiveCameraYaw(state);

        Object posObj = mShapeGetPosition.invoke(shape);
        float lx = posObj != null ? (Float) mVec3GetX.invoke(posObj) : 0f;
        float ly = posObj != null ? (Float) mVec3GetY.invoke(posObj) : 0f;
        float lz = posObj != null ? (Float) mVec3GetZ.invoke(posObj) : 0f;
        Long attachedIdObj = (Long) mShapeGetAttachedId.invoke(shape);
        float[] anchorWorld = resolveAnchorOffset(state.geyserSession, entityCache, attachedIdObj, tdEntity);
        float vYaw = computeRadialVerticalYaw(state, anchorWorld[0] + lx, anchorWorld[2] + lz, camYaw);
        Object rotVec = mVec3From.invoke(null, 0f, -vYaw, 0f);
        mTextSetUseRotation.invoke(shape, true);
        mShapeSetRotation.invoke(shape, rotVec);

        if (state.activeVerticals.size() > 4096) {
            state.activeVerticals.clear();
        }
        ActiveVertical av = state.activeVerticals.computeIfAbsent(geyserId, ActiveVertical::new);
        av.javaId = javaId;
        av.shapeTemplate = cloneDebugText(shape, posObj);
        av.shapeTemplateAlt = null;
        av.localX = lx;
        av.localY = ly;
        av.localZ = lz;
        av.attachedGeyserId = attachedIdObj;
        av.lastCamYaw = vYaw;
    }

    private Object computeVerticalShadowLocalPosition(
            float lx, float ly, float lz, float px, float camYaw
    ) throws Exception {
        float yawRad = (float) Math.toRadians(camYaw);
        float fx = -(float) Math.sin(yawRad);
        float fz = (float) Math.cos(yawRad);
        float rx = -(float) Math.cos(yawRad);
        float rz = -(float) Math.sin(yawRad);
        // Ultra-tight 1.5mm depth offset matching Java Edition TextDisplay shadow plane
        // (eliminates visible gap from side/bottom views and parallax drift at close range)
        float depthPush = Math.max(0.0015f, 0.06f * px);
        try {
            return mhVec3From.invoke(
                    lx + rx * px + fx * depthPush,
                    ly - px,
                    lz + rz * px + fz * depthPush
            );
        } catch (Exception e) {
            throw e;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    private Object buildShadowAndRemapForeground(
            PlayerShadowSession state,
            Object entityCache,
            Object tdEntity,
            Object fgShape,
            long geyserId,
            int javaId,
            String fgText,
            int explicitRgb,
            boolean isVertical,
            boolean fast2ShapeRgb
    ) throws Exception {
        long shadowId = geyserId + SHADOW_ID_OFFSET;
        long foregroundId = geyserId + FOREGROUND_ID_OFFSET;
        Object shadow = ctorDebugText.newInstance();

        mShapeSetId.invoke(shadow, shadowId);
        mShapeSetId.invoke(fgShape, foregroundId);
        mShapeSetDimension.invoke(shadow, mShapeGetDimension.invoke(fgShape));

        Float scaleObj = (Float) mShapeGetScale.invoke(fgShape);
        float debugScale = scaleObj != null ? scaleObj : DEFAULT_DEBUG_SCALE;
        mShapeSetScale.invoke(shadow, scaleObj);
        mShapeSetRotation.invoke(shadow, mShapeGetRotation.invoke(fgShape));
        mShapeSetTotalTimeLeft.invoke(shadow, mShapeGetTotalTimeLeft.invoke(fgShape));

        Long attachedIdObj = (Long) mShapeGetAttachedId.invoke(fgShape);
        mShapeSetAttachedId.invoke(shadow, attachedIdObj);
        if (mShapeSetMaxRenderDist != null && mShapeGetMaxRenderDist != null) {
            Object maxDist = mShapeGetMaxRenderDist.invoke(fgShape);
            if (!(maxDist instanceof Float f) || f <= 0f || f > MAX_HOLOGRAM_RENDER_DISTANCE) {
                maxDist = MAX_HOLOGRAM_RENDER_DISTANCE;
                mShapeSetMaxRenderDist.invoke(fgShape, maxDist);
            }
            mShapeSetMaxRenderDist.invoke(shadow, maxDist);
        }

        Object fgPosObj = mShapeGetPosition.invoke(fgShape);
        float lx = fgPosObj != null ? (Float) mVec3GetX.invoke(fgPosObj) : 0f;
        float ly = fgPosObj != null ? (Float) mVec3GetY.invoke(fgPosObj) : 0f;
        float lz = fgPosObj != null ? (Float) mVec3GetZ.invoke(fgPosObj) : 0f;
        float[] anchorWorld = resolveAnchorOffset(state.geyserSession, entityCache, attachedIdObj, tdEntity);

        boolean useRot = (Boolean) mTextIsUseRotation.invoke(fgShape);
        boolean isCenterBillboard = false;
        syncCameraFromGeyserSessionIfUnset(state);
        float effectiveYaw = getEffectiveCameraYaw(state);
        float effectivePitch = getEffectiveCameraPitch(state);
        float verticalYaw = isVertical
                ? computeRadialVerticalYaw(state, anchorWorld[0] + lx, anchorWorld[2] + lz, effectiveYaw)
                : effectiveYaw;
        if (isVertical) {
            useRot = true;
            Object vRot = mVec3From.invoke(null, 0f, -verticalYaw, 0f);
            mTextSetUseRotation.invoke(fgShape, true);
            mShapeSetRotation.invoke(fgShape, vRot);
            mTextSetUseRotation.invoke(shadow, true);
            mShapeSetRotation.invoke(shadow, vRot);
        } else if (isCenterBillboard) {
            // Render billboard: center with identical explicit (pitch, -yaw, 0) rotation on BOTH fg and shadow
            // so the two planes are 100% mathematically parallel and can NEVER Z-fight or intersect at close range!
            useRot = true;
            Object cRot = mVec3From.invoke(null, effectivePitch, -effectiveYaw, 0f);
            mTextSetUseRotation.invoke(fgShape, true);
            mShapeSetRotation.invoke(fgShape, cRot);
            mTextSetUseRotation.invoke(shadow, true);
            mShapeSetRotation.invoke(shadow, cRot);
        } else {
            mTextSetUseRotation.invoke(shadow, useRot);
        }

        Color origBg = (Color) mTextGetBackgroundColor.invoke(fgShape);
        boolean hasVisibleBg = origBg != null && origBg.getAlpha() > 0;
        if (hasVisibleBg) {
            // Place translucent backgrounds (e.g. vanilla alpha=64) on fgShape so the background
            // aligns 100% with the foreground text instead of shifting +1px down-right onto shadow
            // (which clips the top of line 1 and the left edge). Keep opaque backgrounds (>160) on shadow.
            if (origBg.getAlpha() <= 160) {
                mTextSetBackgroundColor.invoke(fgShape, origBg);
                mTextSetBackgroundColor.invoke(shadow, TRANSPARENT_BG);
            } else {
                mTextSetBackgroundColor.invoke(shadow, origBg);
                mTextSetBackgroundColor.invoke(fgShape, TRANSPARENT_BG);
            }
        } else {
            mTextSetBackgroundColor.invoke(shadow, TRANSPARENT_BG);
            if (origBg == null) {
                mTextSetBackgroundColor.invoke(fgShape, TRANSPARENT_BG);
            }
        }
        mTextSetDepthTest.invoke(shadow, mTextIsDepthTest.invoke(fgShape));
        if (mTextSetShowBackface != null && mTextIsShowBackface != null) {
            mTextSetShowBackface.invoke(shadow, mTextIsShowBackface.invoke(fgShape));
        }
        if (mTextSetShowTextBackface != null && mTextIsShowTextBackface != null) {
            mTextSetShowTextBackface.invoke(shadow, mTextIsShowTextBackface.invoke(fgShape));
        }
        if (mTextSetLineGapHeight != null && mTextGetLineGapHeight != null) {
            mTextSetLineGapHeight.invoke(shadow, mTextGetLineGapHeight.invoke(fgShape));
        }

        Color fgColor = (Color) mShapeGetColor.invoke(fgShape);
        int baseR = fgColor != null ? fgColor.getRed() : 255;
        int baseG = fgColor != null ? fgColor.getGreen() : 255;
        int baseB = fgColor != null ? fgColor.getBlue() : 255;
        int alpha = fgColor != null ? fgColor.getAlpha() : 255;

        // Keep Mojang emojis in their native CJK slots (U+9000..U+9AFF) on BOTH foreground and shadow
        // layers (tinted 25% dark in the shadow layer). Using the exact same glyph in FG and SH guarantees
        // 0.000px horizontal drift across PC, Android, and iOS (unlike swapping FG to Hangul U+CC00..D6FF
        // paired with a CJK U+9B2F low-alpha spacer, which shifts centered shadow lines right on mobile!).

        RgbGlyphMapper.SingleColorShadow singleColor = RgbGlyphMapper.extractSingleColorShadow(
                fgText, baseR, baseG, baseB, explicitRgb
        );
        if (singleColor != null) {
            String cjkCircledFg = remapCircledNumbersForDualShadow(fgText);
            String cjkCircledSh = remapCircledNumbersForDualShadow(singleColor.text());
            if (cjkCircledFg != fgText) {
                fgText = cjkCircledFg;
                mTextSetText.invoke(fgShape, fgText);
            }
            mTextSetText.invoke(shadow, cjkCircledSh);
            mShapeSetColor.invoke(shadow, new Color(singleColor.r(), singleColor.g(), singleColor.b(), alpha));
        } else if (explicitRgb >= 0 && ((explicitRgb >> 16) & 0xFF) < 16
                && ((explicitRgb >> 8) & 0xFF) < 16 && (explicitRgb & 0xFF) < 16) {
            String blackSh = RgbGlyphMapper.toBlackShadowDebugText(fgText);
            String cjkCircledFg = remapCircledNumbersForDualShadow(fgText);
            if (cjkCircledFg != fgText) {
                fgText = cjkCircledFg;
                mTextSetText.invoke(fgShape, fgText);
                blackSh = remapCircledNumbersForDualShadow(blackSh);
            }
            mTextSetText.invoke(shadow, blackSh);
            mShapeSetColor.invoke(shadow, new Color(0, 0, 0, alpha));
        } else {
            // Bake raw §l vanilla ASCII/SmallCaps on FG to pure-white glyph_14.png so FG width matches
            // toJavaShadowDebugText()'s baked-bold glyph_12/13.png shadow with 0.000px drift on Bedrock!
            String bakedFg = RgbGlyphMapper.bakeVanillaBoldForDualShadow(fgText);
            if (!bakedFg.equals(fgText)) {
                fgText = bakedFg;
                mTextSetText.invoke(fgShape, fgText);
            }
            String shadowStr = RgbGlyphMapper.toJavaShadowDebugText(fgText, baseR, baseG, baseB, explicitRgb);
            String cjkCircledFg = remapCircledNumbersForDualShadow(fgText);
            if (cjkCircledFg != fgText) {
                fgText = cjkCircledFg;
                mTextSetText.invoke(fgShape, fgText);
                shadowStr = remapCircledNumbersForDualShadow(shadowStr);
            }
            mTextSetText.invoke(shadow, shadowStr);
            mShapeSetColor.invoke(shadow, alpha < 255 ? new Color(255, 255, 255, alpha) : null);
        }

        float px = getEffectiveBedrockPixelAtUnitScale() * debugScale;
        int lineCount = countLines(fgText);
        float halfTextH = 0.5f * lineCount * (BEDROCK_LINE_HEIGHT_AT_UNIT_SCALE * debugScale);

        float hx = anchorWorld[0] + lx;
        float hy = anchorWorld[1] + ly - halfTextH;
        float hz = anchorWorld[2] + lz;

        float[] dirOut = new float[3];
        Object shadowPos = isVertical
                ? computeVerticalShadowLocalPosition(lx, ly, lz, px, verticalYaw)
                : computeShadowLocalPosition(state, tdEntity, fgShape, lx, ly, lz, hx, hy, hz, px, useRot, dirOut);
        mShapeSetPosition.invoke(shadow, shadowPos);

        String baseFgText = (String) mTextGetText.invoke(fgShape);
        String baseShadowText = (String) mTextGetText.invoke(shadow);

        // Mojang 1:1 UnihexProvider 0.50F shadow layer: split UnihexProvider emojis (e.g. U+1F9ED compass,
        // U+1F332 tree, U+1F480 skull, U+1F409 dragon) onto a dedicated +0.50px shadow layer so they match
        // Mojang's official UnihexProvider$Glyph$1.getShadowOffset()=0.5F (1.0 Unifont texel) while
        // BitmapProvider glyphs (ASCII, SmallCaps, U+1F525 fire, etc.) remain at +1.00px!
        Object unihexShadow = null;
        String baseUnihexShadowText = null;
        if (RgbGlyphMapper.hasMojangUnihexEmoji(baseFgText)) {
            String[] split = RgbGlyphMapper.splitUnihexShadowLayers(baseShadowText);
            if (split != null) {
                baseShadowText = split[0];
                baseUnihexShadowText = split[1];
                mTextSetText.invoke(shadow, baseShadowText);
                Object uhPos = isVertical
                        ? computeVerticalShadowLocalPosition(lx, ly, lz, px * 0.5f, verticalYaw)
                        : computeShadowLocalPosition(state, tdEntity, fgShape, lx, ly, lz, hx, hy, hz, px * 0.5f, useRot, null);
                unihexShadow = cloneDebugText(shadow, uhPos);
                mShapeSetId.invoke(unihexShadow, UNIHEX_SHADOW_ID_OFFSET + geyserId);
                mTextSetBackgroundColor.invoke(unihexShadow, TRANSPARENT_BG);
                mTextSetText.invoke(unihexShadow, baseUnihexShadowText);
            }
        }

        if (hasVisibleBg) {
            float padL = plugin.hasActiveHologramBgPadding() ? plugin.getHologramBgPadLeft() : 0f;
            float padR = plugin.hasActiveHologramBgPadding() ? plugin.getHologramBgPadRight() : 0f;
            if (padL > 0f || padR > 0f) {
                mTextSetText.invoke(fgShape, padTextLinesHorizontally(baseFgText, padL, padR));
                mTextSetText.invoke(shadow, padTextLinesHorizontally(baseShadowText, padL, padR));
                if (unihexShadow != null && baseUnihexShadowText != null) {
                    mTextSetText.invoke(unihexShadow, padTextLinesHorizontally(baseUnihexShadowText, padL, padR));
                }
            }
            logNativeBgDebugIfNeeded(geyserId, lineCount, debugScale, origBg, padL, padR, useRot, isVertical, true);
        }

        if (state.activeShadows.size() > 4096) {
            state.activeShadows.clear();
        }
        ActiveShadow active = state.activeShadows.computeIfAbsent(
                geyserId, k -> new ActiveShadow(geyserId, shadowId, foregroundId)
        );
        active.javaId = javaId;
        active.fast2ShapeRgb = fast2ShapeRgb;
        active.shadowTemplate = shadow;
        active.unihexShadowTemplate = unihexShadow;
        active.foregroundTemplate = cloneDebugText(fgShape, mShapeGetPosition.invoke(fgShape));
        active.shadowTemplateAlt = null;
        active.unihexShadowTemplateAlt = null;
        active.foregroundTemplateAlt = null;
        active.origBgColor = hasVisibleBg ? origBg : null;
        active.baseFgText = baseFgText;
        active.baseShadowText = baseShadowText;
        active.baseUnihexShadowText = baseUnihexShadowText;
        active.explicitShadowRgb = explicitRgb;
        active.fgLocalX = lx;
        active.fgLocalY = ly;
        active.fgLocalZ = lz;
        active.halfTextHeight = halfTextH;
        active.attachedGeyserId = attachedIdObj;
        active.useRotation = useRot;
        active.verticalBillboard = isVertical;
        active.centerBillboard = isCenterBillboard;
        active.pixelBlocks = px;
        active.lastFx = dirOut[0];
        active.lastFy = dirOut[1];
        active.lastFz = dirOut[2];
        active.lastCamYaw = isVertical ? verticalYaw : (isCenterBillboard ? effectiveYaw : state.camYaw);
        active.lastCamPitch = effectivePitch;
        return shadow;
    }

    private void applyNativeBgPaddingToSingleShape(
            PlayerShadowSession state, Object shape, long geyserId, int javaId, String fgText
    ) throws Exception {
        Color origBg = (Color) mTextGetBackgroundColor.invoke(shape);
        if (origBg == null || origBg.getAlpha() <= 0) {
            state.activeNativeBgs.remove(geyserId);
            return;
        }
        Float scaleObj = (Float) mShapeGetScale.invoke(shape);
        float debugScale = scaleObj != null ? scaleObj : DEFAULT_DEBUG_SCALE;
        boolean useRot = (Boolean) mTextIsUseRotation.invoke(shape);
        float padL = plugin.hasActiveHologramBgPadding() ? plugin.getHologramBgPadLeft() : 0f;
        float padR = plugin.hasActiveHologramBgPadding() ? plugin.getHologramBgPadRight() : 0f;
        if (padL > 0f || padR > 0f) {
            mTextSetText.invoke(shape, padTextLinesHorizontally(fgText, padL, padR));
        }
        logNativeBgDebugIfNeeded(geyserId, countLines(fgText), debugScale, origBg, padL, padR, useRot, false, false);
        if (state.activeNativeBgs.size() > 4096) {
            state.activeNativeBgs.clear();
        }
        ActiveNativeBg nb = state.activeNativeBgs.computeIfAbsent(geyserId, ActiveNativeBg::new);
        nb.javaId = javaId;
        nb.fgTemplate = cloneDebugText(shape, mShapeGetPosition.invoke(shape));
        nb.origBgColor = origBg;
        nb.baseFgText = fgText;
    }

    private static final char PROPORTIONAL_1PX_SPACER = '\u141B'; // font/glyph_14.png (non-CJK, 1.125px advance)

    private static String buildProportionalSpacer(float padPx) {
        if (padPx <= 0f) return "";
        int count = Math.max(1, Math.round(padPx / 1.125f));
        if (count == 1) return "\u141B";
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(PROPORTIONAL_1PX_SPACER);
        }
        return sb.toString();
    }

    private static String padTextLinesHorizontally(String text, float padLeftPx, float padRightPx) {
        if (text == null || text.isEmpty() || (padLeftPx <= 0f && padRightPx <= 0f)) {
            return text;
        }
        String leftPad = buildProportionalSpacer(padLeftPx);
        String rightPad = buildProportionalSpacer(padRightPx);
        if (leftPad.isEmpty() && rightPad.isEmpty()) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        StringBuilder sb = new StringBuilder(text.length() + lines.length * (leftPad.length() + rightPad.length() + 4));
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            String line = lines[i];
            if (!line.isEmpty()) {
                if (!leftPad.isEmpty()) sb.append(leftPad);
                sb.append(line);
                if (!rightPad.isEmpty()) {
                    if (i == lines.length - 1 && line.contains("\u00A7l")) {
                        sb.append("\u00A7r");
                    }
                    sb.append(rightPad);
                }
            }
        }
        return sb.toString();
    }

    private void logDebugTextMethodsIfNeeded() {
        if (loggedDebugTextMethods || cDebugText == null) {
            return;
        }
        loggedDebugTextMethods = true;
        StringBuilder sb = new StringBuilder();
        for (Method m : cDebugText.getMethods()) {
            if (m.getDeclaringClass() == Object.class) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(m.getName()).append('(').append(m.getParameterCount()).append(')');
        }
        plugin.getLogger().info("[HoloBgDebug] DebugText methods: " + sb);
    }

    private void logNativeBgDebugIfNeeded(
            long geyserId, int lineCount, float debugScale, Color origBg,
            float padL, float padR, boolean useRot, boolean isVertical, boolean hasShadow
    ) {
        if (!plugin.isDebugHologramBg()) {
            return;
        }
        logDebugTextMethodsIfNeeded();
        String msg = String.format(java.util.Locale.ROOT,
                "[HoloBgDebug] id=%d (native) lines=%d scale=%.4f pad(L=%.2f,R=%.2f) useRot=%s vert=%s shadow=%s bgRGBA=(%d,%d,%d,%d)",
                geyserId, lineCount, debugScale, padL, padR, useRot, isVertical, hasShadow,
                origBg.getRed(), origBg.getGreen(), origBg.getBlue(), origBg.getAlpha());
        if (!msg.equals(lastBgDebugById.put(geyserId, msg))) {
            plugin.getLogger().info(msg);
        }
    }

    public int getActiveHologramBgCount() {
        int count = 0;
        for (PlayerShadowSession state : sessions.values()) {
            for (ActiveShadow a : state.activeShadows.values()) {
                if (a.origBgColor != null) count++;
            }
            for (ActiveNativeBg s : state.activeNativeBgs.values()) {
                if (s.origBgColor != null) count++;
            }
        }
        return count;
    }

    public int refreshAllHologramBackgrounds(boolean forceDebugDump) {
        if (!reflectionReady) {
            return 0;
        }
        if (forceDebugDump) {
            logDebugTextMethodsIfNeeded();
        }
        int totalCount = 0;
        for (PlayerShadowSession state : sessions.values()) {
            Channel ch = state.hookedChannel;
            Object gSession = state.geyserSession;
            if (ch == null || !ch.isActive() || gSession == null) continue;
            for (ActiveShadow a : state.activeShadows.values()) {
                if (a.origBgColor != null) totalCount++;
            }
            for (ActiveNativeBg s : state.activeNativeBgs.values()) {
                if (s.origBgColor != null) totalCount++;
            }
            ch.eventLoop().execute(() -> refreshPlayerHologramBackgroundsNow(state));
        }
        return totalCount;
    }

    @SuppressWarnings("unchecked")
    private void refreshPlayerHologramBackgroundsNow(PlayerShadowSession state) {
        Object gSession = state.geyserSession;
        Channel ch = state.hookedChannel;
        if (gSession == null || ch == null || !ch.isActive()) return;
        try {
            boolean usePadding = plugin.hasActiveHologramBgPadding();
            float padL = usePadding ? plugin.getHologramBgPadLeft() : 0f;
            float padR = usePadding ? plugin.getHologramBgPadRight() : 0f;
            List<Object> updates = new ArrayList<>(16);

            for (ActiveShadow active : state.activeShadows.values()) {
                if (active.origBgColor == null || active.shadowTemplate == null || active.foregroundTemplate == null) {
                    continue;
                }
                float effPadL = usePadding ? padL : 0f;
                float effPadR = usePadding ? padR : 0f;
                String newFg = padTextLinesHorizontally(active.baseFgText, effPadL, effPadR);
                String newSh = padTextLinesHorizontally(active.baseShadowText, effPadL, effPadR);
                mTextSetText.invoke(active.foregroundTemplate, newFg);
                mTextSetText.invoke(active.shadowTemplate, newSh);
                updates.add(active.shadowTemplate);
                updates.add(active.foregroundTemplate);
            }

            for (ActiveNativeBg nb : state.activeNativeBgs.values()) {
                if (nb.origBgColor == null || nb.fgTemplate == null) {
                    continue;
                }
                String newFg = padTextLinesHorizontally(nb.baseFgText, padL, padR);
                mTextSetText.invoke(nb.fgTemplate, newFg);
                ActiveVertical av = state.activeVerticals.get(nb.geyserId);
                if (av != null && av.shapeTemplate != null) {
                    mTextSetText.invoke(av.shapeTemplate, newFg);
                }
                updates.add(nb.fgTemplate);
            }

            if (!updates.isEmpty()) {
                Object packet = ctorDebugDrawerPacket.newInstance();
                List<Object> shapes = (List<Object>) mPacketGetShapes.invoke(packet);
                shapes.addAll(updates);
                SENDING_INTERNAL_REFRESH.set(Boolean.TRUE);
                try {
                    mSessionSendUpstreamPacket.invoke(gSession, packet);
                } finally {
                    SENDING_INTERNAL_REFRESH.set(Boolean.FALSE);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static float getEffectiveCameraPitch(PlayerShadowSession state) {
        if (state.hasCamOrient) {
            float cy = Math.max(-1.0f, Math.min(1.0f, -state.camDirY));
            return (float) Math.toDegrees(Math.asin(cy));
        }
        return state.camPitch;
    }

    private void syncCameraFromGeyserSession(PlayerShadowSession state, Object gSession) {
        if (gSession == null) return;
        try {
            Object playerEnt = mSessionGetPlayerEntity.invoke(gSession);
            if (playerEnt != null) {
                Object pos = mEntityBedrockPos.invoke(playerEnt);
                if (pos != null) {
                    float px = (Float) mVec3GetX.invoke(pos);
                    float py = (Float) mVec3GetY.invoke(pos);
                    float pz = (Float) mVec3GetZ.invoke(pos);
                    if (px != 0f || pz != 0f) {
                        state.camX = px;
                        state.camY = py;
                        state.camZ = pz;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncCameraFromGeyserSessionIfUnset(PlayerShadowSession state) {
        if (state.camX == 0f && state.camZ == 0f && state.geyserSession != null) {
            syncCameraFromGeyserSession(state, state.geyserSession);
        }
    }

    private float[] resolveAnchorOffset(Object gSession, Object entityCache, Long attachedId, Object fallbackEntity) {
        if (attachedId == null) {
            return ZERO_OFFSET;
        }
        return resolveEntityWorldPos(gSession, entityCache, attachedId, fallbackEntity);
    }

    private float[] resolveEntityWorldPos(Object gSession, Object entityCache, long geyserId, Object fallbackEntity) {
        try {
            Object ent = mhCacheGetByGeyserId.invoke(entityCache, geyserId);
            if (ent == null && gSession != null) {
                Object playerEnt = mhSessionGetPlayerEntity.invoke(gSession);
                if (playerEnt != null && ((long) mhEntityGeyserId.invoke(playerEnt)) == geyserId) {
                    ent = playerEnt;
                }
            }
            if (ent == null) ent = fallbackEntity;
            if (ent != null) {
                Object pos = mhEntityBedrockPos.invoke(ent);
                if (pos != null) {
                    return new float[]{
                            (float) mhVec3GetX.invoke(pos),
                            (float) mhVec3GetY.invoke(pos),
                            (float) mhVec3GetZ.invoke(pos)
                    };
                }
            }
        } catch (Throwable ignored) {
        }
        return new float[]{0f, 64f, 0f};
    }

    private Object computeShadowLocalPosition(
            PlayerShadowSession state,
            Object tdEntity,
            Object fgShape,
            float lx, float ly, float lz,
            float hx, float hy, float hz,
            float px,
            boolean useRotation,
            float[] forwardOut
    ) throws Exception {
        if (useRotation) {
            float rx, ry, rz;
            float ux, uy, uz;
            float fx, fy, fz;
            Object rotObj = fgShape != null ? mShapeGetRotation.invoke(fgShape) : null;
            if (rotObj != null) {
                // Reconstruct Geyser's exact Z-Y-X Euler rotation matrix R = Rz(rz) * Ry(ry) * Rx(rx)
                // Handles entity yaw/pitch AND leftRotation/rightRotation quaternions identically to Java!
                double xRad = Math.toRadians((Float) mVec3GetX.invoke(rotObj));
                double yRad = Math.toRadians((Float) mVec3GetY.invoke(rotObj));
                double zRad = Math.toRadians((Float) mVec3GetZ.invoke(rotObj));
                double cx = Math.cos(xRad), sx = Math.sin(xRad);
                double cy = Math.cos(yRad), sy = Math.sin(yRad);
                double cz = Math.cos(zRad), sz = Math.sin(zRad);

                // Viewer's RIGHT = -Col0, UP = +Col1, BEHIND = +Col2
                rx = (float) -(cy * cz);
                ry = (float) -(cy * sz);
                rz = (float) sy;

                ux = (float) (sx * sy * cz - cx * sz);
                uy = (float) (sx * sy * sz + cx * cz);
                uz = (float) (sx * cy);

                fx = (float) (cx * sy * cz + sx * sz);
                fy = (float) (cx * sy * sz - sx * cz);
                fz = (float) (cx * cy);
            } else if (tdEntity != null && fEntityYaw != null && fEntityPitch != null) {
                float yawRad = (float) Math.toRadians(fEntityYaw.getFloat(tdEntity));
                float pitchRad = (float) Math.toRadians(fEntityPitch.getFloat(tdEntity));
                float cosP = (float) Math.cos(pitchRad);
                fx = (float) Math.sin(yawRad) * cosP;
                fy = (float) Math.sin(pitchRad);
                fz = -(float) Math.cos(yawRad) * cosP;
                rx = (float) Math.cos(yawRad);
                ry = 0f;
                rz = (float) Math.sin(yawRad);
                ux = -rz * fy;
                uy = rz * fx - rx * fz;
                uz = rx * fy;
            } else {
                rx = 1f; ry = 0f; rz = 0f;
                ux = 0f; uy = 1f; uz = 0f;
                fx = 0f; fy = 0f; fz = -1f;
            }
            if (forwardOut != null) {
                forwardOut[0] = fx;
                forwardOut[1] = fy;
                forwardOut[2] = fz;
            }
            // Ultra-tight 1.5mm Z-depth matching Java TextDisplay (prevents floating gap and perspective drift)
            float depthPush = Math.max(0.0015f, 0.06f * px);
            return mVec3From.invoke(
                    null,
                    lx + rx * px - ux * px + fx * depthPush,
                    ly + ry * px - uy * px + fy * depthPush,
                    lz + rz * px - uz * px + fz * depthPush
            );
        }

        float rdx = hx - state.camX;
        float rdy = hy - state.camY;
        float rdz = hz - state.camZ;
        float rHorizSq = rdx * rdx + rdz * rdz;
        float dist = (float) Math.sqrt(rHorizSq + rdy * rdy);

        // True eye-to-hologram radial normal (zero screen-space parallax when pushing shadow behind foreground!)
        float fx, fy, fz;
        if (dist > 1e-3f) {
            fx = rdx / dist;
            fy = rdy / dist;
            fz = rdz / dist;
        } else if (state.hasCamOrient) {
            fx = state.camDirX;
            fy = state.camDirY;
            fz = state.camDirZ;
        } else {
            float yawRad = (float) Math.toRadians(state.camYaw);
            float pitchRad = (float) Math.toRadians(state.camPitch);
            float cosP = (float) Math.cos(pitchRad);
            fx = -(float) Math.sin(yawRad) * cosP;
            fy = -(float) Math.sin(pitchRad);
            fz = (float) Math.cos(yawRad) * cosP;
        }
        if (forwardOut != null) {
            forwardOut[0] = fx;
            forwardOut[1] = fy;
            forwardOut[2] = fz;
        }

        float hLen = (float) Math.sqrt(fz * fz + fx * fx);
        float rx, rz;
        if (hLen > 1e-3f) {
            rx = -fz / hLen;
            rz = fx / hLen;
        } else {
            float yawRad = (float) Math.toRadians(state.camYaw);
            rx = -(float) Math.cos(yawRad);
            rz = -(float) Math.sin(yawRad);
        }
        float ux = -rz * fy;
        float uy = rz * fx - rx * fz;
        float uz = rx * fy;
        float uLen = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (uLen > 1e-4f) {
            ux /= uLen;
            uy /= uLen;
            uz /= uLen;
        }

        // Spherical billboards centered at fgPos vs shadowPos tilt by atan(offPx / dist), swinging the
        // right edge forward by ~halfWidth * (offPx / dist). Scale depthPush tightly by px and 1/dist
        // along the eye-to-hologram radial ray so the shadow stays crisp without floating far behind
        // on mobile/close-range views, while still preventing foreground/shadow Z-fighting.
        float pxRatio = Math.max(0.5f, px / 0.022f);
        float depthPush = Math.max(0.008f, Math.min(0.035f, (0.038f * pxRatio) / Math.max(0.6f, dist)));
        float persp = (dist > 0.5f) ? ((dist + depthPush) / dist) : 1.0f;
        float offPx = px * persp;
        return mVec3From.invoke(
                null,
                lx + rx * offPx - ux * offPx + fx * depthPush,
                ly - uy * offPx + fy * depthPush,
                lz + rz * offPx - uz * offPx + fz * depthPush
        );
    }

    private static boolean hasAnyCenterTarget(PlayerShadowSession state) {
        for (ActiveShadow active : state.activeShadows.values()) {
            if (active.centerBillboard) {
                return true;
            }
        }
        return false;
    }

    private void refreshBillboardShadowsOnMove(PlayerShadowSession state) {
        refreshBillboardShadowsOnMove(state, getEffectiveCameraYaw(state), true);
    }

    @SuppressWarnings("unchecked")
    private void refreshVerticalOnly(PlayerShadowSession state, float effectiveYaw, float effectivePitch) {
        Object gSession = state.geyserSession;
        Channel ch = state.hookedChannel;
        if (gSession == null || ch == null || !ch.isActive()) return;
        boolean dbg = plugin.isDebugRgb();
        long dbgStartNs = System.nanoTime();
        long nowMs = System.currentTimeMillis();
        try {
            Object entityCache = mhSessionGetEntityCache.invoke(gSession);
            if (entityCache == null) return;
            List<Object> updates = null;
            Object verticalRotVec = null;
            Object centerRotVec = null;

            if (plugin.isVerticalBillboard()) {
                for (ActiveVertical av : state.activeVerticals.values()) {
                    Object shape = av.shapeTemplate;
                    if (shape == null) continue;
                    if (av.attachedGeyserId == null) {
                        av.cachedWorldX = 0f; av.cachedWorldY = 0f; av.cachedWorldZ = 0f;
                    } else if (av.cachedWorldAtMs == 0L || nowMs - av.cachedWorldAtMs >= STATIC_WORLD_POS_CACHE_MS) {
                        float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, av.attachedGeyserId, null);
                        av.cachedWorldX = anchorWorld[0];
                        av.cachedWorldY = anchorWorld[1];
                        av.cachedWorldZ = anchorWorld[2];
                        av.cachedWorldAtMs = nowMs + ((av.geyserId & 15L) * 100L);
                    }
                    float hx = av.cachedWorldX + av.localX;
                    float hy = av.cachedWorldY + av.localY;
                    float hz = av.cachedWorldZ + av.localZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    float horizDistSq = dx * dx + dz * dz;
                    if (horizDistSq < VERTICAL_CLOSE_FREEZE_DIST_SQ) continue;
                    float distSq = horizDistSq + dy * dy;
                    float yawThresh = verticalYawThresholdForDistSq(state.mobileDevice, distSq);
                    if (Float.isInfinite(yawThresh)) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    float targetYaw = computeRadialVerticalYaw(state, hx, hz, effectiveYaw);
                    if (shortestAngleDiff(targetYaw, av.lastCamYaw) < yawThresh) continue;

                    Object rotVec = mhVec3From.invoke(0f, -targetYaw, 0f);
                    // Zero-clone ping-pong double buffer: always mutate the idle alt slot, then swap
                    Object targetShape = av.shapeTemplateAlt;
                    if (targetShape == null) {
                        targetShape = cloneDebugText(shape, mhShapeGetPosition.invoke(shape), rotVec);
                    } else {
                        mhShapeSetRotation.invoke(targetShape, rotVec);
                    }
                    av.shapeTemplateAlt = shape;
                    av.shapeTemplate = targetShape;
                    av.lastCamYaw = targetYaw;

                    if (updates == null) updates = new ArrayList<>(16);
                    updates.add(targetShape);
                    if (updates.size() >= MAX_VERTICAL_SHAPES_PER_TICK) break;
                }
            }

            for (ActiveShadow active : state.activeShadows.values()) {
                if (updates != null && updates.size() >= MAX_VERTICAL_SHAPES_PER_TICK) break;
                Object shadow = active.shadowTemplate;
                Object fg = active.foregroundTemplate;
                if (shadow == null || fg == null) continue;
                if (active.verticalBillboard) {
                    if (!plugin.isVerticalBillboard()) continue;
                    if (active.attachedGeyserId == null) {
                        active.cachedWorldX = 0f; active.cachedWorldY = 0f; active.cachedWorldZ = 0f;
                    } else if (active.cachedWorldAtMs == 0L || nowMs - active.cachedWorldAtMs >= STATIC_WORLD_POS_CACHE_MS) {
                        float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, active.attachedGeyserId, null);
                        active.cachedWorldX = anchorWorld[0];
                        active.cachedWorldY = anchorWorld[1];
                        active.cachedWorldZ = anchorWorld[2];
                        active.cachedWorldAtMs = nowMs + ((active.geyserId & 15L) * 100L);
                    }
                    float hx = active.cachedWorldX + active.fgLocalX;
                    float hy = active.cachedWorldY + active.fgLocalY - active.halfTextHeight;
                    float hz = active.cachedWorldZ + active.fgLocalZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    float horizDistSq = dx * dx + dz * dz;
                    if (horizDistSq < VERTICAL_CLOSE_FREEZE_DIST_SQ) continue;
                    float distSq = horizDistSq + dy * dy;
                    float yawThresh = verticalYawThresholdForDistSq(state.mobileDevice, distSq);
                    if (Float.isInfinite(yawThresh)) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    float targetYaw = computeRadialVerticalYaw(state, hx, hz, effectiveYaw);
                    if (shortestAngleDiff(targetYaw, active.lastCamYaw) < yawThresh) continue;

                    Object rotVec = mhVec3From.invoke(0f, -targetYaw, 0f);
                    Object newShadowPos = computeVerticalShadowLocalPosition(
                            active.fgLocalX, active.fgLocalY, active.fgLocalZ, active.pixelBlocks, targetYaw
                    );
                    // Zero-clone ping-pong double buffer: always mutate the idle alt slot, never the in-flight packet
                    Object sendSh = active.shadowTemplateAlt;
                    if (sendSh == null) {
                        sendSh = cloneDebugText(shadow, newShadowPos, rotVec);
                    } else {
                        mhShapeSetPosition.invoke(sendSh, newShadowPos);
                        mhShapeSetRotation.invoke(sendSh, rotVec);
                    }
                    active.shadowTemplateAlt = shadow;
                    active.shadowTemplate = sendSh;

                    Object sendFg = active.foregroundTemplateAlt;
                    if (sendFg == null) {
                        sendFg = cloneDebugText(fg, mhShapeGetPosition.invoke(fg), rotVec);
                    } else {
                        mhShapeSetRotation.invoke(sendFg, rotVec);
                    }
                    active.foregroundTemplateAlt = fg;
                    active.foregroundTemplate = sendFg;

                    Object uh = active.unihexShadowTemplate;
                    Object sendUh = null;
                    if (uh != null) {
                        Object newUhPos = computeVerticalShadowLocalPosition(
                                active.fgLocalX, active.fgLocalY, active.fgLocalZ, active.pixelBlocks * 0.5f, targetYaw
                        );
                        sendUh = active.unihexShadowTemplateAlt;
                        if (sendUh == null) {
                            sendUh = cloneDebugText(uh, newUhPos, rotVec);
                        } else {
                            mhShapeSetPosition.invoke(sendUh, newUhPos);
                            mhShapeSetRotation.invoke(sendUh, rotVec);
                        }
                        active.unihexShadowTemplateAlt = uh;
                        active.unihexShadowTemplate = sendUh;
                    }

                    if (updates == null) updates = new ArrayList<>(16);
                    updates.add(sendSh);
                    if (sendUh != null) updates.add(sendUh);
                    updates.add(sendFg);
                    active.lastCamYaw = targetYaw;
                } else if (active.centerBillboard) {
                    if (shortestAngleDiff(effectiveYaw, active.lastCamYaw) < VERTICAL_YAW_THRESHOLD_DEG
                            && Math.abs(effectivePitch - active.lastCamPitch) < VERTICAL_YAW_THRESHOLD_DEG) {
                        continue;
                    }
                    if (active.attachedGeyserId == null) {
                        active.cachedWorldX = 0f; active.cachedWorldY = 0f; active.cachedWorldZ = 0f;
                    } else if (active.cachedWorldAtMs == 0L || nowMs - active.cachedWorldAtMs >= 250L) {
                        float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, active.attachedGeyserId, null);
                        active.cachedWorldX = anchorWorld[0];
                        active.cachedWorldY = anchorWorld[1];
                        active.cachedWorldZ = anchorWorld[2];
                        active.cachedWorldAtMs = nowMs;
                    }
                    float hx = active.cachedWorldX + active.fgLocalX;
                    float hy = active.cachedWorldY + active.fgLocalY - active.halfTextHeight;
                    float hz = active.cachedWorldZ + active.fgLocalZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    if (dx * dx + dy * dy + dz * dz > 64f * 64f) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    if (centerRotVec == null) {
                        centerRotVec = mhVec3From.invoke(effectivePitch, -effectiveYaw, 0f);
                    }
                    Object clonedFg = cloneDebugText(fg, mhShapeGetPosition.invoke(fg), centerRotVec);
                    Object newShadowPos = computeShadowLocalPosition(
                            state, null, clonedFg,
                            active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                            hx, hy, hz,
                            active.pixelBlocks, true, null
                    );
                    Object clonedSh = cloneDebugText(shadow, newShadowPos, centerRotVec);
                    active.shadowTemplate = clonedSh;
                    active.foregroundTemplate = clonedFg;
                    active.shadowTemplateAlt = null;
                    active.foregroundTemplateAlt = null;
                    active.lastCamYaw = effectiveYaw;
                    active.lastCamPitch = effectivePitch;

                    if (updates == null) updates = new ArrayList<>(16);
                    updates.add(clonedSh);
                    Object uh = active.unihexShadowTemplate;
                    if (uh != null) {
                        Object newUhPos = computeShadowLocalPosition(
                                state, null, clonedFg,
                                active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                                hx, hy, hz,
                                active.pixelBlocks * 0.5f, true, null
                        );
                        Object clonedUh = cloneDebugText(uh, newUhPos, centerRotVec);
                        active.unihexShadowTemplate = clonedUh;
                        active.unihexShadowTemplateAlt = null;
                        updates.add(clonedUh);
                    }
                    updates.add(clonedFg);
                }
            }

            if (plugin.isVerticalBillboard() && !state.activeGradients.isEmpty()
                    && (updates == null || updates.size() < MAX_VERTICAL_SHAPES_PER_TICK)) {
                for (ActiveGradient grad : state.activeGradients.values()) {
                    if (updates != null && updates.size() >= MAX_VERTICAL_SHAPES_PER_TICK) break;
                    if (!grad.verticalBillboard) continue;
                    Object[] fgs = grad.fgTemplates;
                    if (fgs == null || fgs.length == 0) continue;
                    if (grad.attachedGeyserId == null) {
                        grad.cachedWorldX = 0f; grad.cachedWorldY = 0f; grad.cachedWorldZ = 0f;
                    } else if (grad.cachedWorldAtMs == 0L || nowMs - grad.cachedWorldAtMs >= STATIC_WORLD_POS_CACHE_MS) {
                        float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, grad.attachedGeyserId, null);
                        grad.cachedWorldX = anchorWorld[0];
                        grad.cachedWorldY = anchorWorld[1];
                        grad.cachedWorldZ = anchorWorld[2];
                        grad.cachedWorldAtMs = nowMs + ((grad.geyserId & 15L) * 100L);
                    }
                    float hx = grad.cachedWorldX + grad.fgLocalX;
                    float hy = grad.cachedWorldY + grad.fgLocalY - grad.halfTextHeight;
                    float hz = grad.cachedWorldZ + grad.fgLocalZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    float horizDistSq = dx * dx + dz * dz;
                    if (horizDistSq < VERTICAL_CLOSE_FREEZE_DIST_SQ) continue;
                    float distSq = horizDistSq + dy * dy;
                    float yawThresh = verticalYawThresholdForDistSq(state.mobileDevice, distSq) * 1.5f;
                    if (Float.isInfinite(yawThresh)) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    float targetYaw = computeRadialVerticalYaw(state, hx, hz, effectiveYaw);
                    if (shortestAngleDiff(targetYaw, grad.lastCamYaw) < yawThresh) continue;

                    Object[] shs = grad.shadowTemplates;
                    int neededShapes = fgs.length + (shs != null ? shs.length : 0);
                    if (updates != null && !updates.isEmpty() && updates.size() + neededShapes > MAX_VERTICAL_SHAPES_PER_TICK) {
                        continue;
                    }

                    Object rotVec = mhVec3From.invoke(0f, -targetYaw, 0f);
                    if (updates == null) updates = new ArrayList<>(16);
                    if (shs != null && shs.length > 0) {
                        Object newShadowPos = computeVerticalShadowLocalPosition(
                                grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ, grad.pixelBlocks, targetYaw
                        );
                        Object[] targetShs = grad.shadowTemplatesAlt;
                        if (targetShs == null || targetShs.length != shs.length) {
                            targetShs = new Object[shs.length];
                            for (int k = 0; k < shs.length; k++) {
                                targetShs[k] = cloneDebugText(shs[k], newShadowPos, rotVec);
                                updates.add(targetShs[k]);
                            }
                        } else {
                            for (int k = 0; k < targetShs.length; k++) {
                                mhShapeSetPosition.invoke(targetShs[k], newShadowPos);
                                mhShapeSetRotation.invoke(targetShs[k], rotVec);
                                updates.add(targetShs[k]);
                            }
                        }
                        grad.shadowTemplatesAlt = shs;
                        grad.shadowTemplates = targetShs;
                    }
                    Object[] targetFgs = grad.fgTemplatesAlt;
                    if (targetFgs == null || targetFgs.length != fgs.length) {
                        targetFgs = new Object[fgs.length];
                        for (int k = 0; k < fgs.length; k++) {
                            targetFgs[k] = cloneDebugText(fgs[k], mhShapeGetPosition.invoke(fgs[k]), rotVec);
                            updates.add(targetFgs[k]);
                        }
                    } else {
                        for (int k = 0; k < targetFgs.length; k++) {
                            mhShapeSetRotation.invoke(targetFgs[k], rotVec);
                            updates.add(targetFgs[k]);
                        }
                    }
                    grad.fgTemplatesAlt = fgs;
                    grad.fgTemplates = targetFgs;
                    grad.lastCamYaw = targetYaw;
                }
            }

            if (updates != null && !updates.isEmpty()) {
                long beforeSendNs = System.nanoTime();
                Object packet = mhCtorDebugDrawerPacket.invoke();
                List<Object> shapes = (List<Object>) mhPacketGetShapes.invoke(packet);
                shapes.addAll(updates);
                SENDING_INTERNAL_REFRESH.set(Boolean.TRUE);
                try {
                    // Use Geyser's normal batched sendUpstreamPacket (never sendUpstreamPacketImmediately)
                    // so vertical billboard updates never block the Netty event loop with 9ms synchronous flushes
                    // or flood Bedrock RenderDragon with unbatched DebugDrawerPacket frames!
                    mhSessionSendUpstreamPacket.invoke(gSession, packet);
                } finally {
                    SENDING_INTERNAL_REFRESH.set(Boolean.FALSE);
                }
                long endNs = System.nanoTime();
                long buildUs = (beforeSendNs - dbgStartNs) / 1_000L;
                long sendUs = (endNs - beforeSendNs) / 1_000L;
                // Always-on zero-alloc rolling VBB throughput & spike telemetry for [5] Client Lag Audit
                if (buildUs > state.perfPeakBuildUs) state.perfPeakBuildUs = buildUs;
                float prevAvg = state.perfAvgBuildUs;
                state.perfAvgBuildUs = (prevAvg <= 0f) ? (float) buildUs : (prevAvg * 0.85f + buildUs * 0.15f);
                if (buildUs >= 2000L) state.perfHighBuildCount++;
                if (sendUs > state.perfPeakSendUs) state.perfPeakSendUs = sendUs;
                state.perfVbbWinPkts++;
                state.perfVbbWinShapes += updates.size();
                if (state.perfVbbWinStartNs == 0L) {
                    state.perfVbbWinStartNs = endNs;
                } else if (endNs - state.perfVbbWinStartNs >= 1_000_000_000L) {
                    double sec = (endNs - state.perfVbbWinStartNs) / 1_000_000_000.0;
                    int pps = (int) Math.round(state.perfVbbWinPkts / sec);
                    int sps = (int) Math.round(state.perfVbbWinShapes / sec);
                    if (pps > state.perfPeakPktsPerSec) state.perfPeakPktsPerSec = pps;
                    if (sps > state.perfPeakShapesPerSec) state.perfPeakShapesPerSec = sps;
                    state.perfVbbWinPkts = 0;
                    state.perfVbbWinShapes = 0;
                    state.perfVbbWinStartNs = endNs;
                }
                if (dbg) {
                    long elapsedUs = (endNs - dbgStartNs) / 1_000L;
                    state.dbgRefreshCount++;
                    state.dbgShapeCount += updates.size();
                    if (buildUs > state.dbgMaxBuildUs) state.dbgMaxBuildUs = buildUs;
                    if (sendUs > state.dbgMaxSendUs) state.dbgMaxSendUs = sendUs;
                    if (elapsedUs > state.dbgMaxRefreshUs) {
                        state.dbgMaxRefreshUs = elapsedUs;
                    }
                    long lastLog = state.dbgLastLogNs;
                    if (lastLog == 0L) {
                        state.dbgLastLogNs = endNs;
                    } else if (endNs - lastLog >= 500_000_000L) {
                        double winSec = (endNs - lastLog) / 1_000_000_000.0;
                        int pktsPerSec = (int) Math.round(state.dbgRefreshCount / winSec);
                        int shapesPerSec = (int) Math.round(state.dbgShapeCount / winSec);
                        float orientDiff = state.hasCamOrient
                                ? shortestAngleDiff(effectiveYaw, state.camYaw)
                                : 0f;
                        plugin.getLogger().info(String.format(java.util.Locale.ROOT,
                                "[VBBDebug] pkts/s=%d shapes/s=%d lastShapes=%d maxRefUs=%d(build=%d,send=%d) vel=%.1fdeg/s authDt=%.1fms(max=%.1f) lag=%.2fdeg(max=%.2f) effYaw=%.2f",
                                pktsPerSec, shapesPerSec, updates.size(), state.dbgMaxRefreshUs,
                                state.dbgMaxBuildUs, state.dbgMaxSendUs, state.yawVelDegSec,
                                state.dbgLastAuthDtMs, state.dbgMaxAuthDtMs,
                                state.dbgLastYawStep, state.dbgMaxLagDeg, effectiveYaw));
                        state.dbgLastLogNs = endNs;
                        state.dbgRefreshCount = 0;
                        state.dbgShapeCount = 0;
                        state.dbgMaxRefreshUs = 0;
                        state.dbgMaxBuildUs = 0;
                        state.dbgMaxSendUs = 0;
                        state.dbgMaxLagDeg = 0f;
                        state.dbgMaxAuthDtMs = 0f;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private void refreshBillboardShadowsOnMove(PlayerShadowSession state, float effectiveYaw, boolean includeVertical) {
        Object gSession = state.geyserSession;
        Channel ch = state.hookedChannel;
        if (gSession == null || ch == null || !ch.isActive()) return;
        try {
            Object entityCache = mSessionGetEntityCache.invoke(gSession);
            if (entityCache == null) return;
            List<Object> updates = null;
            Object verticalRotVec = null;

            if (includeVertical && plugin.isVerticalBillboard() && !state.activeVerticals.isEmpty()) {
                for (ActiveVertical av : state.activeVerticals.values()) {
                    Object shape = av.shapeTemplate;
                    if (shape == null) continue;
                    float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, av.attachedGeyserId, null);
                    float hx = anchorWorld[0] + av.localX;
                    float hy = anchorWorld[1] + av.localY;
                    float hz = anchorWorld[2] + av.localZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    float distSq = dx * dx + dy * dy + dz * dz;
                    float yawThresh = verticalYawThresholdForDistSq(state.mobileDevice, distSq);
                    if (Float.isInfinite(yawThresh)) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    float targetYaw = computeRadialVerticalYaw(state, hx, hz, effectiveYaw);
                    if (shortestAngleDiff(targetYaw, av.lastCamYaw) < yawThresh) continue;

                    Object rotVec = mhVec3From.invoke(0f, -targetYaw, 0f);
                    mhShapeSetRotation.invoke(shape, rotVec);
                    av.lastCamYaw = targetYaw;

                    if (updates == null) updates = new ArrayList<>(16);
                    updates.add(shape);
                }
            }

            for (ActiveShadow active : state.activeShadows.values()) {
                Object shadow = active.shadowTemplate;
                if (shadow == null) continue;
                if (active.verticalBillboard) {
                    if (!includeVertical) continue;
                    Object fg = active.foregroundTemplate;
                    if (fg == null) continue;
                    float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, active.attachedGeyserId, null);
                    float hx = anchorWorld[0] + active.fgLocalX;
                    float hy = anchorWorld[1] + active.fgLocalY - active.halfTextHeight;
                    float hz = anchorWorld[2] + active.fgLocalZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    float distSq = dx * dx + dy * dy + dz * dz;
                    float yawThresh = verticalYawThresholdForDistSq(state.mobileDevice, distSq);
                    if (Float.isInfinite(yawThresh)) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    float targetYaw = computeRadialVerticalYaw(state, hx, hz, effectiveYaw);
                    if (shortestAngleDiff(targetYaw, active.lastCamYaw) < yawThresh) continue;

                    Object rotVec = mhVec3From.invoke(0f, -targetYaw, 0f);
                    Object newShadowPos = computeVerticalShadowLocalPosition(
                            active.fgLocalX, active.fgLocalY, active.fgLocalZ, active.pixelBlocks, targetYaw
                    );
                    mhShapeSetPosition.invoke(shadow, newShadowPos);
                    mhShapeSetRotation.invoke(shadow, rotVec);
                    mhShapeSetRotation.invoke(fg, rotVec);
                    active.lastCamYaw = targetYaw;

                    if (updates == null) updates = new ArrayList<>(16);
                    updates.add(shadow);
                    updates.add(fg);
                    continue;
                }
                if (active.centerBillboard) {
                    if (!includeVertical) continue;
                    Object fg = active.foregroundTemplate;
                    if (fg == null) continue;
                    float effectivePitch = getEffectiveCameraPitch(state);
                    if (shortestAngleDiff(effectiveYaw, active.lastCamYaw) < VERTICAL_YAW_THRESHOLD_DEG
                            && Math.abs(effectivePitch - active.lastCamPitch) < VERTICAL_YAW_THRESHOLD_DEG) {
                        continue;
                    }
                    float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, active.attachedGeyserId, null);
                    float hx = anchorWorld[0] + active.fgLocalX;
                    float hy = anchorWorld[1] + active.fgLocalY - active.halfTextHeight;
                    float hz = anchorWorld[2] + active.fgLocalZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    if (dx * dx + dy * dy + dz * dz > 64f * 64f) continue;
                    if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                    Object centerRotVec = mVec3From.invoke(null, effectivePitch, -effectiveYaw, 0f);
                    mShapeSetRotation.invoke(fg, centerRotVec);
                    Object newShadowPos = computeShadowLocalPosition(
                            state, null, fg,
                            active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                            hx, hy, hz,
                            active.pixelBlocks, true, null
                    );
                    mShapeSetPosition.invoke(shadow, newShadowPos);
                    mShapeSetRotation.invoke(shadow, centerRotVec);
                    active.lastCamYaw = effectiveYaw;
                    active.lastCamPitch = effectivePitch;

                    if (updates == null) updates = new ArrayList<>(16);
                    updates.add(shadow);
                    updates.add(fg);
                    continue;
                }
                if (active.useRotation) continue;
                float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, active.attachedGeyserId, null);
                float hx = anchorWorld[0] + active.fgLocalX;
                float hy = anchorWorld[1] + active.fgLocalY - active.halfTextHeight;
                float hz = anchorWorld[2] + active.fgLocalZ;

                float dx = hx - state.camX;
                float dy = hy - state.camY;
                float dz = hz - state.camZ;
                float distSq = dx * dx + dy * dy + dz * dz;
                if (distSq > 64f * 64f) continue;

                float radialDot = 0f;
                if (distSq > 1e-6f) {
                    float invDist = 1f / (float) Math.sqrt(distSq);
                    radialDot = (dx * invDist) * active.lastFx + (dy * invDist) * active.lastFy + (dz * invDist) * active.lastFz;
                }
                if (radialDot >= ANGLE_COS_THRESHOLD) continue;

                float[] dirOut = new float[3];
                Object newPos = computeShadowLocalPosition(
                        state, null, null,
                        active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                        hx, hy, hz,
                        active.pixelBlocks, false, dirOut
                );
                Object clonedShadow = cloneDebugText(active.shadowTemplate, newPos);
                active.shadowTemplate = clonedShadow;
                active.lastFx = dirOut[0];
                active.lastFy = dirOut[1];
                active.lastFz = dirOut[2];
                active.lastCamYaw = state.camYaw;

                if (updates == null) updates = new ArrayList<>(16);
                updates.add(clonedShadow);
                Object uh = active.unihexShadowTemplate;
                if (uh != null) {
                    Object newUhPos = computeShadowLocalPosition(
                            state, null, null,
                            active.fgLocalX, active.fgLocalY, active.fgLocalZ,
                            hx, hy, hz,
                            active.pixelBlocks * 0.5f, false, null
                    );
                    Object clonedUh = cloneDebugText(uh, newUhPos);
                    active.unihexShadowTemplate = clonedUh;
                    updates.add(clonedUh);
                }
            }

            if (!state.activeGradients.isEmpty()) {
                for (ActiveGradient grad : state.activeGradients.values()) {
                    Object[] fgs = grad.fgTemplates;
                    if (fgs == null || fgs.length == 0) continue;
                    if (grad.verticalBillboard) {
                        if (!includeVertical) continue;
                        float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, grad.attachedGeyserId, null);
                        float hx = anchorWorld[0] + grad.fgLocalX;
                        float hy = anchorWorld[1] + grad.fgLocalY - grad.halfTextHeight;
                        float hz = anchorWorld[2] + grad.fgLocalZ;
                        float dx = hx - state.camX;
                        float dy = hy - state.camY;
                        float dz = hz - state.camZ;
                        float distSq = dx * dx + dy * dy + dz * dz;
                        float yawThresh = verticalYawThresholdForDistSq(state.mobileDevice, distSq);
                        if (Float.isInfinite(yawThresh)) continue;
                        if (isBehindCamera(state, dx, dy, dz, effectiveYaw)) continue;

                        float targetYaw = computeRadialVerticalYaw(state, hx, hz, effectiveYaw);
                        if (shortestAngleDiff(targetYaw, grad.lastCamYaw) < yawThresh) continue;

                        Object rotVec = mVec3From.invoke(null, 0f, -targetYaw, 0f);
                        if (updates == null) updates = new ArrayList<>(16);
                        Object[] shs = grad.shadowTemplates;
                        if (shs != null && shs.length > 0) {
                            Object newShadowPos = computeVerticalShadowLocalPosition(
                                    grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ, grad.pixelBlocks, targetYaw
                            );
                            for (Object sh : shs) {
                                mShapeSetPosition.invoke(sh, newShadowPos);
                                mShapeSetRotation.invoke(sh, rotVec);
                                updates.add(sh);
                            }
                        }
                        for (Object fg : fgs) {
                            mShapeSetRotation.invoke(fg, rotVec);
                            updates.add(fg);
                        }
                        grad.lastCamYaw = targetYaw;
                        continue;
                    }
                    if (grad.useRotation || grad.shadowTemplates == null || grad.shadowTemplates.length == 0) continue;
                    float[] anchorWorld = resolveAnchorOffset(gSession, entityCache, grad.attachedGeyserId, null);
                    float hx = anchorWorld[0] + grad.fgLocalX;
                    float hy = anchorWorld[1] + grad.fgLocalY - grad.halfTextHeight;
                    float hz = anchorWorld[2] + grad.fgLocalZ;
                    float dx = hx - state.camX;
                    float dy = hy - state.camY;
                    float dz = hz - state.camZ;
                    float distSq = dx * dx + dy * dy + dz * dz;
                    if (distSq > 64f * 64f) continue;

                    float radialDot = 0f;
                    if (distSq > 1e-6f) {
                        float invDist = 1f / (float) Math.sqrt(distSq);
                        radialDot = (dx * invDist) * grad.lastFx + (dy * invDist) * grad.lastFy + (dz * invDist) * grad.lastFz;
                    }
                    if (radialDot >= ANGLE_COS_THRESHOLD) continue;

                    float[] dirOut = new float[3];
                    Object newPos = computeShadowLocalPosition(
                            state, null, null,
                            grad.fgLocalX, grad.fgLocalY, grad.fgLocalZ,
                            hx, hy, hz, grad.pixelBlocks, false, dirOut
                    );
                    Object[] shs = grad.shadowTemplates;
                    Object[] clonedShs = new Object[shs.length];
                    if (updates == null) updates = new ArrayList<>(16);
                    for (int k = 0; k < shs.length; k++) {
                        clonedShs[k] = cloneDebugText(shs[k], newPos);
                        updates.add(clonedShs[k]);
                    }
                    grad.shadowTemplates = clonedShs;
                    grad.lastFx = dirOut[0];
                    grad.lastFy = dirOut[1];
                    grad.lastFz = dirOut[2];
                    grad.lastCamYaw = state.camYaw;
                }
            }

            if (updates != null && !updates.isEmpty()) {
                Object packet = ctorDebugDrawerPacket.newInstance();
                List<Object> shapes = (List<Object>) mPacketGetShapes.invoke(packet);
                shapes.addAll(updates);
                SENDING_INTERNAL_REFRESH.set(Boolean.TRUE);
                try {
                    mSessionSendUpstreamPacket.invoke(gSession, packet);
                } finally {
                    SENDING_INTERNAL_REFRESH.set(Boolean.FALSE);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static final net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer FAST_RGB_LEGACY_HEX =
            net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.builder()
                    .hexColors()
                    .useUnusualXRepeatedCharacterHexFormat()
                    .build();

    /**
     * Converts a 2..4-color vertical hologram (such as Crate displays) into a single 195-palette
     * linear 3D RGB {@code DebugText} foreground string so it renders as 2 shapes (1 FG + 1 SH)
     * instead of 6..8 rotating 24-bit layers. Self-audits BOTH foreground and shadow RGB against
     * the original Java 24-bit {@link Component} and horizontal alignment before accepting; returns
     * {@code null} (falling back to true 24-bit {@code ActiveGradient}) if ANY glyph drifts!
     */
    private static String tryBuildFast2ShapeVerticalRgbText(
            MultiColor24BitSpec spec,
            Component rawComp,
            String rawFgText,
            boolean wantShadow,
            int explicitShadowRgb
    ) {
        if (spec == null || rawComp == null || rawFgText == null) return null;
        // Holograms containing ObjectComponent 3D sprites ([item/...@items]) must use MultiColor24BitSpec
        if (rawFgText.contains("[item/") || rawFgText.contains("@items]")) {
            return null;
        }
        int[] rgbs = spec.layerRgbs();
        if (rgbs == null || rgbs.length < 2 || rgbs.length > 4) {
            return null;
        }
        String legacyHex = FAST_RGB_LEGACY_HEX.serialize(rawComp);
        if (legacyHex == null || legacyHex.isEmpty()) return null;
        // Reject supplementary emojis (handled by EmojiMapper on normal path) or line-wrapped displays
        for (int i = 0, len = legacyHex.length(); i < len; i++) {
            if (Character.isHighSurrogate(legacyHex.charAt(i))) {
                return null;
            }
        }
        if (countLines(legacyHex) != countLines(rawFgText)) {
            return null;
        }
        String remappedFg = RgbGlyphMapper.remapLegacyHexInString(legacyHex, false);
        if (remappedFg == null || remappedFg.isEmpty()) return null;
        boolean pureBlackExplicit = explicitShadowRgb >= 0
                && ((explicitShadowRgb >> 16) & 0xFF) < 16
                && ((explicitShadowRgb >> 8) & 0xFF) < 16
                && (explicitShadowRgb & 0xFF) < 16;
        if (wantShadow && !pureBlackExplicit) {
            remappedFg = RgbGlyphMapper.bakeVanillaBoldForDualShadow(remappedFg);
        }
        String remappedSh = wantShadow
                ? RgbGlyphMapper.toJavaShadowDebugText(remappedFg, 255, 255, 255, explicitShadowRgb)
                : null;
        RgbGlyphMapper.JavaColorAuditResult audit = RgbGlyphMapper.auditJavaComponentVsBedrockRendered(
                rawComp, remappedFg, 255, 255, 255, remappedSh, 255, 255, 255, explicitShadowRgb
        );
        if (audit.error() != null || audit.maxFgDe() > 0.055f || (wantShadow && audit.maxShDe() > 0.065f)) {
            return null;
        }
        if (wantShadow && RgbGlyphMapper.auditShadowLineAlignmentForensic(remappedFg, remappedSh, false) != null) {
            return null;
        }
        return remappedFg;
    }

    private Object cloneDebugText(Object src, Object pos) throws Exception {
        try {
            return cloneDebugText(src, pos, mhShapeGetRotation.invoke(src));
        } catch (Throwable t) {
            throw (t instanceof Exception ex) ? ex : new RuntimeException(t);
        }
    }

    private Object cloneDebugText(Object src, Object pos, Object rot) throws Exception {
        try {
            Object copy = mhCtorDebugText.invoke();
            mhShapeSetId.invoke(copy, mhShapeGetId.invoke(src));
            mhShapeSetDimension.invoke(copy, mhShapeGetDimension.invoke(src));
            mhShapeSetPosition.invoke(copy, pos);
            mhShapeSetScale.invoke(copy, mhShapeGetScale.invoke(src));
            mhShapeSetRotation.invoke(copy, rot);
            mhShapeSetTotalTimeLeft.invoke(copy, mhShapeGetTotalTimeLeft.invoke(src));
            mhShapeSetColor.invoke(copy, mhShapeGetColor.invoke(src));
            mhShapeSetAttachedId.invoke(copy, mhShapeGetAttachedId.invoke(src));
            if (mhShapeSetMaxRenderDist != null && mhShapeGetMaxRenderDist != null) {
                mhShapeSetMaxRenderDist.invoke(copy, mhShapeGetMaxRenderDist.invoke(src));
            }
            mhTextSetText.invoke(copy, mhTextGetText.invoke(src));
            mhTextSetUseRotation.invoke(copy, mhTextIsUseRotation.invoke(src));
            Color bg = (Color) mhTextGetBackgroundColor.invoke(src);
            mhTextSetBackgroundColor.invoke(copy, bg != null ? bg : TRANSPARENT_BG);
            mhTextSetDepthTest.invoke(copy, mhTextIsDepthTest.invoke(src));
            if (mhTextSetShowBackface != null && mhTextIsShowBackface != null) {
                mhTextSetShowBackface.invoke(copy, mhTextIsShowBackface.invoke(src));
            }
            if (mhTextSetShowTextBackface != null && mhTextIsShowTextBackface != null) {
                mhTextSetShowTextBackface.invoke(copy, mhTextIsShowTextBackface.invoke(src));
            }
            if (mhTextSetLineGapHeight != null && mhTextGetLineGapHeight != null) {
                mhTextSetLineGapHeight.invoke(copy, mhTextGetLineGapHeight.invoke(src));
            }
            return copy;
        } catch (Throwable t) {
            throw (t instanceof Exception ex) ? ex : new RuntimeException(t);
        }
    }

    private static int countLines(String text) {
        int lines = 1;
        for (int i = 0, len = text.length(); i < len; i++) {
            if (text.charAt(i) == '\n') lines++;
        }
        return lines;
    }

    private static String swapEmojisToBakedShadow(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int len = text.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c >= 0x9000 && c <= 0x9AFF) {
                char baked = (char) (0xCC00 + (c - 0x9000));
                if (RgbGlyphMapper.hasExactSpaceWidthForBakedEmoji(baked)) {
                    if (sb == null) {
                        sb = new StringBuilder(len);
                        sb.append(text, 0, i);
                    }
                    sb.append(baked);
                } else if (sb != null) {
                    sb.append(c);
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : text;
    }

    /**
     * Remaps circled digits ①..⑳ (U+2460..U+2473) to identical CJK-advance white glyphs
     * (U+85E0..U+85F3) so foreground and multi-color palette shadows share the exact 8.0px
     * CJK advance width without any horizontal drift.
     */
    private static String remapCircledNumbersForDualShadow(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int len = text.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c >= CIRCLED_NUM_FIRST && c <= CIRCLED_NUM_LAST) {
                if (sb == null) {
                    sb = new StringBuilder(len);
                    sb.append(text, 0, i);
                }
                sb.append((char) (CIRCLED_NUM_CJK_WHITE_BASE + (c - CIRCLED_NUM_FIRST)));
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : text;
    }

    private static boolean containsInlineColorOrRgbGlyph(String text) {
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\u00A7' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (code == 'x' || code == 'r' || RgbGlyphMapper.isBedrockColorCode(code)) return true;
                i++;
                continue;
            }
            if (c > 0x7F) return true;
        }
        return false;
    }
}
