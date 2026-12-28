package dev.phasecore.engine;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GraphicsOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.PrioritizeChunkUpdates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Isolated runtime bridge to the optimization mods installed in the profile, with a 100% safe
 * fallback to vanilla {@link Options} and local state when any optional mod is absent.
 */
public final class GraphicsEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");

    public enum Preset { MAX_FPS, BALANCED, QUALITY }

    /** Ordered left-to-right from fastest to highest detail: Fast (0), Default (1), Fancy (2). */
    public enum QualityLevel { FAST, DEFAULT, FANCY }

    /** Chunk rebuild deferral: Always (0), One frame (1), Immediate / Zero frames (2). */
    public enum DeferOption { ALWAYS, ONE_FRAME, ZERO_FRAMES }

    private static final Fallback FALLBACK = new Fallback();
    private static volatile SodiumBridge sodium;
    private static volatile boolean sodiumChecked;
    private static volatile ExtraBridge extra;
    private static volatile boolean extraChecked;
    private static volatile CullingBridge culling;
    private static volatile boolean cullingChecked;

    private GraphicsEngine() {
    }

    static boolean modLoaded(String id) {
        try {
            return FabricLoader.getInstance().isModLoaded(id);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static SodiumBridge sodium() {
        if (!sodiumChecked) {
            synchronized (GraphicsEngine.class) {
                if (!sodiumChecked) {
                    sodium = modLoaded("sodium") ? SodiumBridge.tryCreate() : null;
                    sodiumChecked = true;
                }
            }
        }
        return sodium;
    }

    private static ExtraBridge extra() {
        if (!extraChecked) {
            synchronized (GraphicsEngine.class) {
                if (!extraChecked) {
                    extra = modLoaded("sodium-extra") ? ExtraBridge.tryCreate() : null;
                    extraChecked = true;
                }
            }
        }
        return extra;
    }

    private static CullingBridge culling() {
        if (!cullingChecked) {
            synchronized (GraphicsEngine.class) {
                if (!cullingChecked) {
                    culling = modLoaded("entityculling") ? CullingBridge.tryCreate() : null;
                    cullingChecked = true;
                }
            }
        }
        return culling;
    }

    public static boolean hasChunkEngine() {
        return sodium() != null;
    }

    public static boolean hasDetailEngine() {
        return extra() != null;
    }

    public static boolean hasEntityCullingEngine() {
        return culling() != null;
    }

    public static int maxChunkThreads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    public static void reloadWorld(Minecraft mc) {
        if (mc != null && mc.levelRenderer != null) {
            GameCompat.rebuildWorld(mc);
        }
    }

    /** Resets fallback state for isolated unit tests. */
    public static void resetFallbackForTests() {
        FALLBACK.reset();
    }

    // ---- presets --------------------------------------------------------------------------------

    public static int maxDistance() {
        return Runtime.getRuntime().maxMemory() >= 1_000_000_000L ? 32 : 16;
    }

    private static int cloudMode(CloudStatus mode) {
        return mode == CloudStatus.OFF ? PresetSpec.CLOUDS_OFF : mode == CloudStatus.FAST ? PresetSpec.CLOUDS_FAST
                : PresetSpec.CLOUDS_FANCY;
    }

    public static Preset activePreset(Options o) {
        if (o == null) {
            return FALLBACK.lastPreset;
        }
        for (Preset p : Preset.values()) {
            if (PresetSpec.of(p).matches(o.renderDistance().get(), maxDistance(),
                    GraphicsOptions.fancy(o), o.ambientOcclusion().get(),
                    cloudMode(o.cloudStatus().get()), GraphicsOptions.particles(o),
                    o.entityShadows().get(), o.biomeBlendRadius().get())) {
                return p;
            }
        }
        return null;
    }

    /**
     * Applies a Quick Phase preset (see {@link PresetSpec}): world and render detail only, with the free
     * optimisations on. Personal control and screen settings are never touched.
     */
    public static void applyPreset(Minecraft mc, Options o, Preset preset) {
        if (preset == null) {
            return;
        }
        FALLBACK.lastPreset = preset;
        PresetSpec.of(preset).apply(new GameTarget(o), maxDistance());
        if (o != null) {
            o.save();
        }
        reloadWorld(mc);
    }

    /** Preset writes for the running game: vanilla options plus the optional engines, one world reload at the end. */
    private record GameTarget(Options o) implements PresetSpec.Target {
        @Override
        public void renderDistance(int chunks) {
            if (o != null) {
                o.renderDistance().set(chunks);
            }
        }

        @Override
        public void simulationDistance(int chunks) {
            if (o != null) {
                o.simulationDistance().set(chunks);
            }
        }

        @Override
        public void entityDistance(double scale) {
            if (o != null) {
                o.entityDistanceScaling().set(scale);
            }
        }

        @Override
        public void graphics(boolean fancy) {
            if (o != null) {
                GraphicsOptions.setFancy(o, fancy);
            }
        }

        @Override
        public void smoothLighting(boolean on) {
            if (o != null) {
                o.ambientOcclusion().set(on);
            }
        }

        @Override
        public void clouds(int mode) {
            if (o != null) {
                o.cloudStatus().set(mode == PresetSpec.CLOUDS_OFF ? CloudStatus.OFF
                        : mode == PresetSpec.CLOUDS_FAST ? CloudStatus.FAST : CloudStatus.FANCY);
            }
        }

        @Override
        public void weatherQuality(QualityLevel level) {
            if (o != null && GraphicsOptions.setFancyWeather(o, level != QualityLevel.FAST)) {
                return;
            }
            // without the chunk engine the level is kept locally: it must not override the graphics mode
            FALLBACK.weatherQuality = level;
            SodiumBridge sb = sodium();
            if (sb != null) {
                sb.setWeatherQuality(level);
            }
        }

        @Override
        public void leavesQuality(QualityLevel level) {
            FALLBACK.leavesQuality = level;
            SodiumBridge sb = sodium();
            if (sb != null) {
                sb.setLeavesQuality(level);
            }
        }

        @Override
        public void particles(int mode) {
            if (o != null) {
                GraphicsOptions.setParticles(o, mode);
            }
        }

        @Override
        public void rainSplash(boolean on) {
            setRainSplash(o, on);
        }

        @Override
        public void blockParticles(boolean on) {
            setBlockParticles(on);
        }

        @Override
        public void entityShadows(boolean on) {
            if (o != null) {
                o.entityShadows().set(on);
            }
        }

        @Override
        public void vignette(boolean on) {
            setVignette(o, on);
        }

        @Override
        public void biomeBlend(int radius) {
            if (o != null) {
                o.biomeBlendRadius().set(radius);
            }
        }

        @Override
        public void mipmaps(int levels) {
            // the atlas is rebuilt when the settings close, like the vanilla video screen
            if (o != null) {
                o.mipmapLevels().set(levels);
            }
        }

        @Override
        public void chunkUpdates(DeferOption option) {
            setDeferMode(null, o, option);
        }

        @Override
        public void allAnimations(boolean on) {
            setAllAnimations(null, on);
        }

        @Override
        public void waterLavaAnimations(boolean on) {
            setWaterLavaAnimations(on);
        }

        @Override
        public void firePortalAnimations(boolean on) {
            setFirePortalAnimations(on);
        }

        @Override
        public void blockAnimations(boolean on) {
            setBlockAnimations(on);
        }

        @Override
        public void animateOnlyVisible(boolean on) {
            setAnimateOnlyVisible(on);
        }

        @Override
        public void faceCulling(boolean on) {
            setBlockFaceCulling(null, on);
        }

        @Override
        public void fogOcclusion(boolean on) {
            setFogOcclusion(null, on);
        }

        @Override
        public void entityCulling(boolean on) {
            setEntityCulling(null, on);
        }
    }

    // ---- quality --------------------------------------------------------------------------------

    /** Whether weather and vignette are options of the game itself, and the leaves are its graphics mode. */
    public static boolean gameHasDetails(Options o) {
        return GraphicsOptions.fancyWeather(o) != null;
    }

    public static QualityLevel getWeatherQuality(Options o) {
        Boolean fancy = o == null ? null : GraphicsOptions.fancyWeather(o);
        if (fancy != null) {
            return fancy ? QualityLevel.FANCY : QualityLevel.FAST;
        }
        SodiumBridge sb = sodium();
        if (sb != null) {
            return sb.getWeatherQuality();
        }
        return FALLBACK.weatherQuality;
    }

    public static void setWeatherQuality(Minecraft mc, Options o, QualityLevel level) {
        if (level == null || o != null && GraphicsOptions.setFancyWeather(o, level != QualityLevel.FAST)) {
            return;
        }
        FALLBACK.weatherQuality = level;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setWeatherQuality(level);
        } else if (o != null && level != QualityLevel.DEFAULT) {
            GraphicsOptions.setFancy(o, level != QualityLevel.FAST);
        }
    }

    public static QualityLevel getLeavesQuality(Options o) {
        SodiumBridge sb = sodium();
        if (sb != null) {
            return sb.getLeavesQuality();
        }
        return FALLBACK.leavesQuality;
    }

    public static void setLeavesQuality(Minecraft mc, Options o, QualityLevel level) {
        if (level == null) {
            return;
        }
        FALLBACK.leavesQuality = level;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setLeavesQuality(level);
        } else if (o != null && level != QualityLevel.DEFAULT) {
            GraphicsOptions.setFancy(o, level != QualityLevel.FAST);
        }
        reloadWorld(mc);
    }

    public static boolean isVignette(Options o) {
        Boolean own = o == null ? null : GraphicsOptions.vignette(o);
        if (own != null) {
            return own;
        }
        SodiumBridge sb = sodium();
        if (sb != null) {
            return sb.isVignette();
        }
        return FALLBACK.vignette;
    }

    public static void setVignette(Options o, boolean enabled) {
        if (o != null && GraphicsOptions.setVignette(o, enabled)) {
            return;
        }
        FALLBACK.vignette = enabled;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setVignette(enabled);
        }
    }

    // ---- performance ----------------------------------------------------------------------------

    public static int getChunkThreads() {
        SodiumBridge sb = sodium();
        return sb != null ? sb.getChunkThreads() : FALLBACK.chunkThreads;
    }

    public static void setChunkThreads(Minecraft mc, int threads) {
        int clamped = Math.max(0, Math.min(maxChunkThreads(), threads));
        FALLBACK.chunkThreads = clamped;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setChunkThreads(clamped);
            reloadWorld(mc);
        }
    }

    public static DeferOption getDeferMode(Options o) {
        SodiumBridge sb = sodium();
        if (sb != null) {
            return sb.getDeferMode();
        }
        if (o != null) {
            return switch (o.prioritizeChunkUpdates().get().ordinal()) {
                case 1 -> DeferOption.ONE_FRAME;
                case 2 -> DeferOption.ZERO_FRAMES;
                default -> DeferOption.ALWAYS;
            };
        }
        return FALLBACK.deferMode;
    }

    public static void setDeferMode(Minecraft mc, Options o, DeferOption option) {
        if (option == null) {
            return;
        }
        FALLBACK.deferMode = option;
        if (o != null) {
            o.prioritizeChunkUpdates().set(PrioritizeChunkUpdates.values()[option.ordinal()]);
        }
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setDeferMode(option);
            reloadWorld(mc);
        }
    }

    public static boolean isBlockFaceCulling() {
        SodiumBridge sb = sodium();
        return sb != null ? sb.isBlockFaceCulling() : FALLBACK.blockFaceCulling;
    }

    public static void setBlockFaceCulling(Minecraft mc, boolean enabled) {
        FALLBACK.blockFaceCulling = enabled;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setBlockFaceCulling(enabled);
            reloadWorld(mc);
        }
    }

    public static boolean isFogOcclusion() {
        SodiumBridge sb = sodium();
        return sb != null ? sb.isFogOcclusion() : FALLBACK.fogOcclusion;
    }

    public static void setFogOcclusion(Minecraft mc, boolean enabled) {
        FALLBACK.fogOcclusion = enabled;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setFogOcclusion(enabled);
            reloadWorld(mc);
        }
    }

    public static boolean isEntityCulling() {
        CullingBridge cb = culling();
        if (cb != null) {
            return cb.isEntityCulling();
        }
        SodiumBridge sb = sodium();
        if (sb != null) {
            return sb.isEntityCulling();
        }
        return FALLBACK.entityCulling;
    }

    public static void setEntityCulling(Minecraft mc, boolean enabled) {
        FALLBACK.entityCulling = enabled;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setEntityCulling(enabled);
        }
        CullingBridge cb = culling();
        if (cb != null) {
            cb.setEntityCulling(enabled);
        }
    }

    public static boolean isEntityTickCulling() {
        CullingBridge cb = culling();
        return cb != null ? cb.isTickCulling() : FALLBACK.entityTickCulling;
    }

    public static void setEntityTickCulling(boolean enabled) {
        FALLBACK.entityTickCulling = enabled;
        CullingBridge cb = culling();
        if (cb != null) {
            cb.setTickCulling(enabled);
        }
    }

    /** Live count of occluded entities + block entities in the current frame, or -1 if unavailable. */
    public static int skippedEntitiesCount() {
        CullingBridge cb = culling();
        return cb != null ? cb.skippedCount() : -1;
    }

    public static boolean isAnimateOnlyVisible() {
        SodiumBridge sb = sodium();
        return sb != null ? sb.isAnimateOnlyVisible() : FALLBACK.animateOnlyVisible;
    }

    public static void setAnimateOnlyVisible(boolean enabled) {
        FALLBACK.animateOnlyVisible = enabled;
        SodiumBridge sb = sodium();
        if (sb != null) {
            sb.setAnimateOnlyVisible(enabled);
        }
    }

    // ---- details --------------------------------------------------------------------------------

    /** -1 = off, 0 = default, 1..32 = distance in chunks (atmospheric only; gameplay fog is untouched). */
    public static int getFogDistance() {
        ExtraBridge eb = extra();
        return eb != null ? eb.getFogDistance() : FALLBACK.fogDistance;
    }

    public static void setFogDistance(int chunks) {
        int clamped = Math.max(-1, Math.min(32, chunks));
        FALLBACK.fogDistance = clamped;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setFogDistance(clamped);
        }
    }

    public static boolean isAllAnimations() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isAllAnimations() : FALLBACK.allAnimations;
    }

    public static void setAllAnimations(Minecraft mc, boolean enabled) {
        FALLBACK.allAnimations = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setAllAnimations(enabled);
            reloadWorld(mc);
        }
    }

    public static boolean isWaterLavaAnimations() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isWaterLavaAnimations() : FALLBACK.waterLavaAnim;
    }

    public static void setWaterLavaAnimations(boolean enabled) {
        FALLBACK.waterLavaAnim = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setWaterLavaAnimations(enabled);
        }
    }

    public static boolean isFirePortalAnimations() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isFirePortalAnimations() : FALLBACK.firePortalAnim;
    }

    public static void setFirePortalAnimations(boolean enabled) {
        FALLBACK.firePortalAnim = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setFirePortalAnimations(enabled);
        }
    }

    public static boolean isBlockAnimations() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isBlockAnimations() : FALLBACK.blockAnim;
    }

    public static void setBlockAnimations(boolean enabled) {
        FALLBACK.blockAnim = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setBlockAnimations(enabled);
        }
    }

    public static boolean isRainSplash(Options o) {
        ExtraBridge eb = extra();
        if (eb != null) {
            return eb.isRainSplash();
        }
        return o != null ? GraphicsOptions.particles(o) != 2 : FALLBACK.rainSplash;
    }

    public static void setRainSplash(Options o, boolean enabled) {
        FALLBACK.rainSplash = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setRainSplash(enabled);
        } else if (o != null && !enabled && GraphicsOptions.particles(o) == 0) {
            GraphicsOptions.setParticles(o, 1);
        }
    }

    public static boolean isBlockParticles() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isBlockParticles() : FALLBACK.blockParticles;
    }

    public static void setBlockParticles(boolean enabled) {
        FALLBACK.blockParticles = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setBlockParticles(enabled);
        }
    }

    public static boolean isSkyAndStars() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isSkyAndStars() : FALLBACK.skyStars;
    }

    public static void setSkyAndStars(boolean enabled) {
        FALLBACK.skyStars = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setSkyAndStars(enabled);
        }
    }

    public static boolean isSunAndMoon() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isSunAndMoon() : FALLBACK.sunMoon;
    }

    public static void setSunAndMoon(boolean enabled) {
        FALLBACK.sunMoon = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setSunAndMoon(enabled);
        }
    }

    public static boolean isWeatherVisuals() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isWeatherVisuals() : FALLBACK.weatherVisuals;
    }

    public static void setWeatherVisuals(boolean enabled) {
        FALLBACK.weatherVisuals = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setWeatherVisuals(enabled);
        }
    }

    public static boolean isBiomeColors(Options o) {
        ExtraBridge eb = extra();
        if (eb != null) {
            return eb.isBiomeColors();
        }
        return o != null ? o.biomeBlendRadius().get() > 0 : FALLBACK.biomeColors;
    }

    public static void setBiomeColors(Minecraft mc, Options o, boolean enabled) {
        FALLBACK.biomeColors = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setBiomeColors(enabled);
            reloadWorld(mc);
        } else if (o != null) {
            o.biomeBlendRadius().set(enabled ? Math.max(2, o.biomeBlendRadius().get()) : 0);
            reloadWorld(mc);
        }
    }

    public static boolean isDecorEntities() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isDecorEntities() : FALLBACK.decorEntities;
    }

    public static void setDecorEntities(boolean enabled) {
        FALLBACK.decorEntities = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setDecorEntities(enabled);
        }
    }

    public static boolean isBeaconAndEnchanting() {
        ExtraBridge eb = extra();
        return eb != null ? eb.isBeaconAndEnchanting() : FALLBACK.beaconEnchant;
    }

    public static void setBeaconAndEnchanting(boolean enabled) {
        FALLBACK.beaconEnchant = enabled;
        ExtraBridge eb = extra();
        if (eb != null) {
            eb.setBeaconAndEnchanting(enabled);
        }
    }

    // ---- fallback state -------------------------------------------------------------------------

    private static final class Fallback {
        Preset lastPreset = Preset.BALANCED;
        int chunkThreads = 0;
        DeferOption deferMode = DeferOption.ALWAYS;
        QualityLevel weatherQuality = QualityLevel.DEFAULT;
        QualityLevel leavesQuality = QualityLevel.DEFAULT;
        boolean vignette = true;
        boolean blockFaceCulling = true;
        boolean fogOcclusion = true;
        boolean entityCulling = true;
        boolean entityTickCulling = true;
        boolean animateOnlyVisible = true;
        int fogDistance = 0;
        boolean allAnimations = true;
        boolean waterLavaAnim = true;
        boolean firePortalAnim = true;
        boolean blockAnim = true;
        boolean rainSplash = true;
        boolean blockParticles = true;
        boolean skyStars = true;
        boolean sunMoon = true;
        boolean weatherVisuals = true;
        boolean biomeColors = true;
        boolean decorEntities = true;
        boolean beaconEnchant = true;

        void reset() {
            lastPreset = Preset.BALANCED;
            chunkThreads = 0;
            deferMode = DeferOption.ALWAYS;
            weatherQuality = QualityLevel.DEFAULT;
            leavesQuality = QualityLevel.DEFAULT;
            vignette = true;
            blockFaceCulling = true;
            fogOcclusion = true;
            entityCulling = true;
            entityTickCulling = true;
            animateOnlyVisible = true;
            fogDistance = 0;
            allAnimations = true;
            waterLavaAnim = true;
            firePortalAnim = true;
            blockAnim = true;
            rainSplash = true;
            blockParticles = true;
            skyStars = true;
            sunMoon = true;
            weatherVisuals = true;
            biomeColors = true;
            decorEntities = true;
            beaconEnchant = true;
        }
    }

    // ---- reflection bridges ---------------------------------------------------------------------

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Enum<?> enumConstant(Class<?> enumType, String name) {
        return Enum.valueOf((Class<? extends Enum>) enumType, name);
    }

    private static final class SodiumBridge {
        private final Method optionsMethod;
        private final Method writeToDisk;
        private final Method isReadOnly;
        private final Field qualityField;
        private final Field performanceField;
        private final Field weatherQuality;
        private final Field leavesQuality;
        private final Field enableVignette;
        private final Field chunkBuilderThreads;
        private final Field chunkBuildDeferMode;
        private final Field animateOnlyVisibleTextures;
        private final Field useEntityCulling;
        private final Field useFogOcclusion;
        private final Field useBlockFaceCulling;
        private final Field useNoErrorGLContext;
        private final Class<?> weatherEnum;
        private final Class<?> leavesEnum;
        private final Class<?> deferEnum;

        private SodiumBridge(Method optionsMethod, Method writeToDisk, Method isReadOnly, Field qualityField,
                             Field performanceField, Field weatherQuality, Field leavesQuality, Field enableVignette,
                             Field chunkBuilderThreads, Field chunkBuildDeferMode, Field animateOnlyVisibleTextures,
                             Field useEntityCulling, Field useFogOcclusion, Field useBlockFaceCulling,
                             Field useNoErrorGLContext, Class<?> weatherEnum, Class<?> leavesEnum, Class<?> deferEnum) {
            this.optionsMethod = optionsMethod;
            this.writeToDisk = writeToDisk;
            this.isReadOnly = isReadOnly;
            this.qualityField = qualityField;
            this.performanceField = performanceField;
            this.weatherQuality = weatherQuality;
            this.leavesQuality = leavesQuality;
            this.enableVignette = enableVignette;
            this.chunkBuilderThreads = chunkBuilderThreads;
            this.chunkBuildDeferMode = chunkBuildDeferMode;
            this.animateOnlyVisibleTextures = animateOnlyVisibleTextures;
            this.useEntityCulling = useEntityCulling;
            this.useFogOcclusion = useFogOcclusion;
            this.useBlockFaceCulling = useBlockFaceCulling;
            this.useNoErrorGLContext = useNoErrorGLContext;
            this.weatherEnum = weatherEnum;
            this.leavesEnum = leavesEnum;
            this.deferEnum = deferEnum;
        }

        static SodiumBridge tryCreate() {
            try {
                Class<?> modCls = Class.forName("net.caffeinemc.mods.sodium.client.SodiumClientMod");
                Class<?> optsCls = Class.forName("net.caffeinemc.mods.sodium.client.gui.SodiumOptions");
                Class<?> qCls = Class.forName("net.caffeinemc.mods.sodium.client.gui.SodiumOptions$QualitySettings");
                Class<?> pCls = Class.forName("net.caffeinemc.mods.sodium.client.gui.SodiumOptions$PerformanceSettings");
                // from Minecraft 1.21.11 on these three belong to the game (see GraphicsOptions)
                Field weather = optional(qCls, "weatherQuality");
                Field leaves = optional(qCls, "leavesQuality");
                Class<?> dEnum = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.DeferMode");
                return new SodiumBridge(
                        modCls.getMethod("options"),
                        optsCls.getMethod("writeToDisk", optsCls),
                        optsCls.getMethod("isReadOnly"),
                        optsCls.getField("quality"),
                        optsCls.getField("performance"),
                        weather,
                        leaves,
                        optional(qCls, "enableVignette"),
                        pCls.getField("chunkBuilderThreads"),
                        pCls.getField("chunkBuildDeferMode"),
                        pCls.getField("animateOnlyVisibleTextures"),
                        pCls.getField("useEntityCulling"),
                        pCls.getField("useFogOcclusion"),
                        pCls.getField("useBlockFaceCulling"),
                        pCls.getField("useNoErrorGLContext"),
                        weather == null ? null : weather.getType(), leaves == null ? null : leaves.getType(), dEnum
                );
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: graphics adapter fallback: {}", e.toString());
                return null;
            }
        }

        private static Field optional(Class<?> owner, String name) {
            try {
                return owner.getField(name);
            } catch (NoSuchFieldException e) {
                return null;
            }
        }

        private Object opts() throws ReflectiveOperationException {
            return optionsMethod.invoke(null);
        }

        private void save(Object opts) {
            try {
                if (!(boolean) isReadOnly.invoke(opts)) {
                    writeToDisk.invoke(null, opts);
                }
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: could not save graphics options: {}", e.toString());
            }
        }

        private static QualityLevel parseQuality(Object enumVal) {
            if (enumVal == null) {
                return QualityLevel.DEFAULT;
            }
            return switch (((Enum<?>) enumVal).name()) {
                case "FAST" -> QualityLevel.FAST;
                case "FANCY" -> QualityLevel.FANCY;
                default -> QualityLevel.DEFAULT;
            };
        }

        QualityLevel getWeatherQuality() {
            try {
                return parseQuality(weatherQuality.get(qualityField.get(opts())));
            } catch (Throwable e) {
                return FALLBACK.weatherQuality;
            }
        }

        void setWeatherQuality(QualityLevel level) {
            try {
                Object o = opts();
                weatherQuality.set(qualityField.get(o), enumConstant(weatherEnum, level.name()));
                save(o);
            } catch (Throwable ignored) {
            }
        }

        QualityLevel getLeavesQuality() {
            try {
                return parseQuality(leavesQuality.get(qualityField.get(opts())));
            } catch (Throwable e) {
                return FALLBACK.leavesQuality;
            }
        }

        void setLeavesQuality(QualityLevel level) {
            try {
                Object o = opts();
                leavesQuality.set(qualityField.get(o), enumConstant(leavesEnum, level.name()));
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isVignette() {
            try {
                return enableVignette.getBoolean(qualityField.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.vignette;
            }
        }

        void setVignette(boolean v) {
            try {
                Object o = opts();
                enableVignette.setBoolean(qualityField.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        int getChunkThreads() {
            try {
                return chunkBuilderThreads.getInt(performanceField.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.chunkThreads;
            }
        }

        void setChunkThreads(int threads) {
            try {
                Object o = opts();
                chunkBuilderThreads.setInt(performanceField.get(o), threads);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        DeferOption getDeferMode() {
            try {
                Object val = chunkBuildDeferMode.get(performanceField.get(opts()));
                if (val instanceof Enum<?> e) {
                    return switch (e.name()) {
                        case "ONE_FRAME" -> DeferOption.ONE_FRAME;
                        case "ZERO_FRAMES" -> DeferOption.ZERO_FRAMES;
                        default -> DeferOption.ALWAYS;
                    };
                }
            } catch (Throwable ignored) {
            }
            return FALLBACK.deferMode;
        }

        void setDeferMode(DeferOption option) {
            try {
                Object o = opts();
                chunkBuildDeferMode.set(performanceField.get(o), enumConstant(deferEnum, option.name()));
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isBlockFaceCulling() {
            try {
                return useBlockFaceCulling.getBoolean(performanceField.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.blockFaceCulling;
            }
        }

        void setBlockFaceCulling(boolean v) {
            try {
                Object o = opts();
                useBlockFaceCulling.setBoolean(performanceField.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isFogOcclusion() {
            try {
                return useFogOcclusion.getBoolean(performanceField.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.fogOcclusion;
            }
        }

        void setFogOcclusion(boolean v) {
            try {
                Object o = opts();
                useFogOcclusion.setBoolean(performanceField.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isEntityCulling() {
            try {
                return useEntityCulling.getBoolean(performanceField.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.entityCulling;
            }
        }

        void setEntityCulling(boolean v) {
            try {
                Object o = opts();
                useEntityCulling.setBoolean(performanceField.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isAnimateOnlyVisible() {
            try {
                return animateOnlyVisibleTextures.getBoolean(performanceField.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.animateOnlyVisible;
            }
        }

        void setAnimateOnlyVisible(boolean v) {
            try {
                Object o = opts();
                animateOnlyVisibleTextures.setBoolean(performanceField.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

    }

    private static final class ExtraBridge {
        private final Method optionsMethod;
        private final Method writeChanges;
        private final Field animationSettings;
        private final Field particleSettings;
        private final Field detailSettings;
        private final Field renderSettings;
        private final Field animAll, animWater, animLava, animFire, animPortal, animBlocks, animSculk;
        private final Field partAll, partRainSplash, partBlockBreak, partBlockBreaking;
        private final Field detSky, detSun, detMoon, detStars, detRainSnow, detBiomeColors, detSkyColors;
        private final Field renFogSettings, fogAtmospheric, fogDistanceChunks;
        private final Field renItemFrame, renArmorStand, renPainting, renPiston, renBeaconBeam, renEnchantBook;

        private ExtraBridge(Method optionsMethod, Method writeChanges, Field animationSettings, Field particleSettings,
                            Field detailSettings, Field renderSettings, Field animAll, Field animWater, Field animLava,
                            Field animFire, Field animPortal, Field animBlocks, Field animSculk, Field partAll,
                            Field partRainSplash, Field partBlockBreak, Field partBlockBreaking, Field detSky,
                            Field detSun, Field detMoon, Field detStars, Field detRainSnow, Field detBiomeColors,
                            Field detSkyColors, Field renFogSettings, Field fogAtmospheric, Field fogDistanceChunks,
                            Field renItemFrame, Field renArmorStand, Field renPainting, Field renPiston,
                            Field renBeaconBeam, Field renEnchantBook) {
            this.optionsMethod = optionsMethod;
            this.writeChanges = writeChanges;
            this.animationSettings = animationSettings;
            this.particleSettings = particleSettings;
            this.detailSettings = detailSettings;
            this.renderSettings = renderSettings;
            this.animAll = animAll;
            this.animWater = animWater;
            this.animLava = animLava;
            this.animFire = animFire;
            this.animPortal = animPortal;
            this.animBlocks = animBlocks;
            this.animSculk = animSculk;
            this.partAll = partAll;
            this.partRainSplash = partRainSplash;
            this.partBlockBreak = partBlockBreak;
            this.partBlockBreaking = partBlockBreaking;
            this.detSky = detSky;
            this.detSun = detSun;
            this.detMoon = detMoon;
            this.detStars = detStars;
            this.detRainSnow = detRainSnow;
            this.detBiomeColors = detBiomeColors;
            this.detSkyColors = detSkyColors;
            this.renFogSettings = renFogSettings;
            this.fogAtmospheric = fogAtmospheric;
            this.fogDistanceChunks = fogDistanceChunks;
            this.renItemFrame = renItemFrame;
            this.renArmorStand = renArmorStand;
            this.renPainting = renPainting;
            this.renPiston = renPiston;
            this.renBeaconBeam = renBeaconBeam;
            this.renEnchantBook = renEnchantBook;
        }

        static ExtraBridge tryCreate() {
            try {
                String pkg = "me.flashyreese.mods.sodiumextra.client.";
                Class<?> modCls = Class.forName(pkg + "SodiumExtraClientMod");
                Class<?> optsCls = Class.forName(pkg + "config.SodiumExtraGameOptions");
                Class<?> aCls = Class.forName(pkg + "config.SodiumExtraGameOptions$AnimationSettings");
                Class<?> pCls = Class.forName(pkg + "config.SodiumExtraGameOptions$ParticleSettings");
                Class<?> dCls = Class.forName(pkg + "config.SodiumExtraGameOptions$DetailSettings");
                Class<?> rCls = Class.forName(pkg + "config.SodiumExtraGameOptions$RenderSettings");
                Class<?> fCls = Class.forName(pkg + "config.SodiumExtraGameOptions$FogSettings");
                Class<?> afCls = Class.forName(pkg + "config.SodiumExtraGameOptions$AtmosphericFogSettings");
                return new ExtraBridge(
                        modCls.getMethod("options"),
                        optsCls.getMethod("writeChanges"),
                        optsCls.getField("animationSettings"),
                        optsCls.getField("particleSettings"),
                        optsCls.getField("detailSettings"),
                        optsCls.getField("renderSettings"),
                        aCls.getField("animation"), aCls.getField("water"), aCls.getField("lava"),
                        aCls.getField("fire"), aCls.getField("portal"), aCls.getField("blockAnimations"),
                        aCls.getField("sculkSensor"),
                        pCls.getField("particles"), pCls.getField("rainSplash"),
                        pCls.getField("blockBreak"), pCls.getField("blockBreaking"),
                        dCls.getField("sky"), dCls.getField("sun"), dCls.getField("moon"),
                        dCls.getField("stars"), dCls.getField("rainSnow"),
                        dCls.getField("biomeColors"), dCls.getField("skyColors"),
                        rCls.getField("fogSettings"), fCls.getField("atmospheric"), afCls.getField("distanceChunks"),
                        rCls.getField("itemFrame"), rCls.getField("armorStand"), rCls.getField("painting"),
                        rCls.getField("piston"), rCls.getField("beaconBeam"), rCls.getField("enchantingTableBook")
                );
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: detail adapter fallback: {}", e.toString());
                return null;
            }
        }

        private Object opts() throws ReflectiveOperationException {
            return optionsMethod.invoke(null);
        }

        private void save(Object o) {
            try {
                writeChanges.invoke(o);
            } catch (Throwable ignored) {
            }
        }

        int getFogDistance() {
            try {
                Object fog = renFogSettings.get(renderSettings.get(opts()));
                return fogDistanceChunks.getInt(fogAtmospheric.get(fog));
            } catch (Throwable e) {
                return FALLBACK.fogDistance;
            }
        }

        void setFogDistance(int chunks) {
            try {
                Object o = opts();
                Object fog = renFogSettings.get(renderSettings.get(o));
                fogDistanceChunks.setInt(fogAtmospheric.get(fog), chunks);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isAllAnimations() {
            try {
                return animAll.getBoolean(animationSettings.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.allAnimations;
            }
        }

        void setAllAnimations(boolean v) {
            try {
                Object o = opts();
                animAll.setBoolean(animationSettings.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isWaterLavaAnimations() {
            try {
                Object a = animationSettings.get(opts());
                return animWater.getBoolean(a) && animLava.getBoolean(a);
            } catch (Throwable e) {
                return FALLBACK.waterLavaAnim;
            }
        }

        void setWaterLavaAnimations(boolean v) {
            try {
                Object o = opts();
                Object a = animationSettings.get(o);
                animWater.setBoolean(a, v);
                animLava.setBoolean(a, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isFirePortalAnimations() {
            try {
                Object a = animationSettings.get(opts());
                return animFire.getBoolean(a) && animPortal.getBoolean(a);
            } catch (Throwable e) {
                return FALLBACK.firePortalAnim;
            }
        }

        void setFirePortalAnimations(boolean v) {
            try {
                Object o = opts();
                Object a = animationSettings.get(o);
                animFire.setBoolean(a, v);
                animPortal.setBoolean(a, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isBlockAnimations() {
            try {
                Object a = animationSettings.get(opts());
                return animBlocks.getBoolean(a) && animSculk.getBoolean(a);
            } catch (Throwable e) {
                return FALLBACK.blockAnim;
            }
        }

        void setBlockAnimations(boolean v) {
            try {
                Object o = opts();
                Object a = animationSettings.get(o);
                animBlocks.setBoolean(a, v);
                animSculk.setBoolean(a, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isRainSplash() {
            try {
                return partRainSplash.getBoolean(particleSettings.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.rainSplash;
            }
        }

        void setRainSplash(boolean v) {
            try {
                Object o = opts();
                partRainSplash.setBoolean(particleSettings.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isBlockParticles() {
            try {
                Object p = particleSettings.get(opts());
                return partBlockBreak.getBoolean(p) && partBlockBreaking.getBoolean(p);
            } catch (Throwable e) {
                return FALLBACK.blockParticles;
            }
        }

        void setBlockParticles(boolean v) {
            try {
                Object o = opts();
                Object p = particleSettings.get(o);
                partBlockBreak.setBoolean(p, v);
                partBlockBreaking.setBoolean(p, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isSkyAndStars() {
            try {
                Object d = detailSettings.get(opts());
                return detSky.getBoolean(d) && detStars.getBoolean(d);
            } catch (Throwable e) {
                return FALLBACK.skyStars;
            }
        }

        void setSkyAndStars(boolean v) {
            try {
                Object o = opts();
                Object d = detailSettings.get(o);
                detSky.setBoolean(d, v);
                detStars.setBoolean(d, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isSunAndMoon() {
            try {
                Object d = detailSettings.get(opts());
                return detSun.getBoolean(d) && detMoon.getBoolean(d);
            } catch (Throwable e) {
                return FALLBACK.sunMoon;
            }
        }

        void setSunAndMoon(boolean v) {
            try {
                Object o = opts();
                Object d = detailSettings.get(o);
                detSun.setBoolean(d, v);
                detMoon.setBoolean(d, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isWeatherVisuals() {
            try {
                return detRainSnow.getBoolean(detailSettings.get(opts()));
            } catch (Throwable e) {
                return FALLBACK.weatherVisuals;
            }
        }

        void setWeatherVisuals(boolean v) {
            try {
                Object o = opts();
                detRainSnow.setBoolean(detailSettings.get(o), v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isBiomeColors() {
            try {
                Object d = detailSettings.get(opts());
                return detBiomeColors.getBoolean(d) && detSkyColors.getBoolean(d);
            } catch (Throwable e) {
                return FALLBACK.biomeColors;
            }
        }

        void setBiomeColors(boolean v) {
            try {
                Object o = opts();
                Object d = detailSettings.get(o);
                detBiomeColors.setBoolean(d, v);
                detSkyColors.setBoolean(d, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isDecorEntities() {
            try {
                Object r = renderSettings.get(opts());
                return renItemFrame.getBoolean(r) && renArmorStand.getBoolean(r) && renPainting.getBoolean(r);
            } catch (Throwable e) {
                return FALLBACK.decorEntities;
            }
        }

        void setDecorEntities(boolean v) {
            try {
                Object o = opts();
                Object r = renderSettings.get(o);
                renItemFrame.setBoolean(r, v);
                renArmorStand.setBoolean(r, v);
                renPainting.setBoolean(r, v);
                save(o);
            } catch (Throwable ignored) {
            }
        }

        boolean isBeaconAndEnchanting() {
            try {
                Object r = renderSettings.get(opts());
                return renBeaconBeam.getBoolean(r) && renEnchantBook.getBoolean(r);
            } catch (Throwable e) {
                return FALLBACK.beaconEnchant;
            }
        }

        void setBeaconAndEnchanting(boolean v) {
            try {
                Object o = opts();
                Object r = renderSettings.get(o);
                renBeaconBeam.setBoolean(r, v);
                renEnchantBook.setBoolean(r, v);
                renPiston.setBoolean(r, true);
                save(o);
            } catch (Throwable ignored) {
            }
        }

    }

    private static final class CullingBridge {
        private final Field instanceField;
        private final Field enabledStatic;
        private final Field configField;
        private final Field skippedEntities;
        private final Field skippedBlockEntities;
        private final Method writeConfig;
        private final Field skipEntityCulling;
        private final Field skipBlockEntityCulling;
        private final Field tickCulling;

        private CullingBridge(Field instanceField, Field enabledStatic, Field configField, Field skippedEntities,
                              Field skippedBlockEntities, Method writeConfig, Field skipEntityCulling,
                              Field skipBlockEntityCulling, Field tickCulling) {
            this.instanceField = instanceField;
            this.enabledStatic = enabledStatic;
            this.configField = configField;
            this.skippedEntities = skippedEntities;
            this.skippedBlockEntities = skippedBlockEntities;
            this.writeConfig = writeConfig;
            this.skipEntityCulling = skipEntityCulling;
            this.skipBlockEntityCulling = skipBlockEntityCulling;
            this.tickCulling = tickCulling;
        }

        static CullingBridge tryCreate() {
            try {
                Class<?> modBase = Class.forName("dev.tr7zw.entityculling.EntityCullingModBase");
                Class<?> verBase = Class.forName("dev.tr7zw.entityculling.versionless.EntityCullingVersionlessBase");
                Class<?> cfgCls = Class.forName("dev.tr7zw.entityculling.versionless.Config");
                return new CullingBridge(
                        modBase.getField("instance"),
                        verBase.getField("enabled"),
                        verBase.getField("config"),
                        verBase.getField("skippedEntities"),
                        verBase.getField("skippedBlockEntities"),
                        verBase.getMethod("writeConfig"),
                        cfgCls.getField("skipEntityCulling"),
                        cfgCls.getField("skipBlockEntityCulling"),
                        cfgCls.getField("tickCulling")
                );
            } catch (Throwable e) {
                LOGGER.warn("Phase Core: culling adapter fallback: {}", e.toString());
                return null;
            }
        }

        private Object inst() throws ReflectiveOperationException {
            return instanceField.get(null);
        }

        boolean isEntityCulling() {
            try {
                Object inst = inst();
                if (inst == null) {
                    return FALLBACK.entityCulling;
                }
                Object cfg = configField.get(inst);
                return enabledStatic.getBoolean(null) && !skipEntityCulling.getBoolean(cfg);
            } catch (Throwable e) {
                return FALLBACK.entityCulling;
            }
        }

        void setEntityCulling(boolean v) {
            try {
                enabledStatic.setBoolean(null, true);
                Object inst = inst();
                if (inst != null) {
                    Object cfg = configField.get(inst);
                    skipEntityCulling.setBoolean(cfg, !v);
                    skipBlockEntityCulling.setBoolean(cfg, !v);
                    writeConfig.invoke(inst);
                }
            } catch (Throwable ignored) {
            }
        }

        boolean isTickCulling() {
            try {
                Object inst = inst();
                return inst != null ? tickCulling.getBoolean(configField.get(inst)) : FALLBACK.entityTickCulling;
            } catch (Throwable e) {
                return FALLBACK.entityTickCulling;
            }
        }

        void setTickCulling(boolean v) {
            try {
                Object inst = inst();
                if (inst != null) {
                    tickCulling.setBoolean(configField.get(inst), v);
                    writeConfig.invoke(inst);
                }
            } catch (Throwable ignored) {
            }
        }

        void setCulling(boolean entity, boolean tick) {
            try {
                enabledStatic.setBoolean(null, true);
                Object inst = inst();
                if (inst != null) {
                    Object cfg = configField.get(inst);
                    skipEntityCulling.setBoolean(cfg, !entity);
                    skipBlockEntityCulling.setBoolean(cfg, !entity);
                    tickCulling.setBoolean(cfg, tick);
                    writeConfig.invoke(inst);
                }
            } catch (Throwable ignored) {
            }
        }

        int skippedCount() {
            try {
                Object inst = inst();
                if (inst == null) {
                    return -1;
                }
                return skippedEntities.getInt(inst) + skippedBlockEntities.getInt(inst);
            } catch (Throwable e) {
                return -1;
            }
        }
    }
}
