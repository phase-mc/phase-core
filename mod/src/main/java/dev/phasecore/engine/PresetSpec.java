package dev.phasecore.engine;

import dev.phasecore.engine.GraphicsEngine.DeferOption;
import dev.phasecore.engine.GraphicsEngine.Preset;
import dev.phasecore.engine.GraphicsEngine.QualityLevel;

/**
 * The exact graphics values of the three Quick Phase presets, independent of the game.
 *
 * <p>A preset only touches world and render detail. It never changes the player's own control and screen
 * settings (FOV, brightness, HUD scale, fullscreen, VSync, frame limit, sensitivity, raw input): the
 * {@link Target} it writes to has no way to reach them. The free optimisations (face culling, fog
 * occlusion, hidden entity culling, animating only visible textures) are on in every preset.
 *
 * @param biomeBlend vanilla blend radius: 0 is off (0×0), 1 is 3×3, 3 is 7×7
 * @param particles 0 all, 1 decreased, 2 minimal (vanilla ids)
 * @param clouds 0 off, 1 fast, 2 fancy
 */
public record PresetSpec(int renderDistance, int simulationDistance, double entityDistance, boolean fancyGraphics,
                         boolean smoothLighting, int clouds, QualityLevel weather, QualityLevel leaves, int particles,
                         boolean rainSplash, boolean blockParticles, boolean entityShadows, boolean vignette, int biomeBlend,
                         int mipmaps, DeferOption chunkUpdates, boolean waterLavaAnimations, boolean firePortalAnimations,
                         boolean blockAnimations) {

    public static final int CLOUDS_OFF = 0;
    public static final int CLOUDS_FAST = 1;
    public static final int CLOUDS_FANCY = 2;
    public static final int PARTICLES_ALL = 0;
    public static final int PARTICLES_DECREASED = 1;
    public static final int PARTICLES_MINIMAL = 2;

    /** Where a preset writes; the game adapter maps each call to its option, with a vanilla fallback. */
    public interface Target {
        void renderDistance(int chunks);

        void simulationDistance(int chunks);

        void entityDistance(double scale);

        void graphics(boolean fancy);

        void smoothLighting(boolean on);

        void clouds(int mode);

        void weatherQuality(QualityLevel level);

        void leavesQuality(QualityLevel level);

        void particles(int mode);

        void rainSplash(boolean on);

        void blockParticles(boolean on);

        void entityShadows(boolean on);

        void vignette(boolean on);

        void biomeBlend(int radius);

        void mipmaps(int levels);

        void chunkUpdates(DeferOption option);

        void allAnimations(boolean on);

        void waterLavaAnimations(boolean on);

        void firePortalAnimations(boolean on);

        void blockAnimations(boolean on);

        void animateOnlyVisible(boolean on);

        void faceCulling(boolean on);

        void fogOcclusion(boolean on);

        void entityCulling(boolean on);
    }

    public static PresetSpec of(Preset preset) {
        return switch (preset) {
            case MAX_FPS -> new PresetSpec(8, 6, 0.75, false, false, CLOUDS_OFF, QualityLevel.FAST, QualityLevel.FAST,
                    PARTICLES_MINIMAL, false, false, false, false, 0, 0, DeferOption.ALWAYS,
                    false, true, false);
            case BALANCED -> new PresetSpec(12, 10, 1.0, true, true, CLOUDS_FAST, QualityLevel.FAST, QualityLevel.FAST,
                    PARTICLES_DECREASED, true, true, true, false, 1, 4, DeferOption.ALWAYS,
                    true, true, true);
            case QUALITY -> new PresetSpec(20, 12, 1.5, true, true, CLOUDS_FANCY, QualityLevel.FANCY, QualityLevel.FANCY,
                    PARTICLES_ALL, true, true, true, true, 3, 4, DeferOption.ONE_FRAME,
                    true, true, true);
        };
    }

    /** Writes the preset; distances are capped by what this machine allows. */
    public void apply(Target t, int maxDistance) {
        t.renderDistance(Math.min(maxDistance, renderDistance));
        t.simulationDistance(Math.min(maxDistance, simulationDistance));
        t.entityDistance(entityDistance);
        t.graphics(fancyGraphics);
        t.smoothLighting(smoothLighting);
        t.clouds(clouds);
        t.weatherQuality(weather);
        t.leavesQuality(leaves);
        t.particles(particles);
        t.rainSplash(rainSplash);
        t.blockParticles(blockParticles);
        t.entityShadows(entityShadows);
        t.vignette(vignette);
        t.biomeBlend(biomeBlend);
        t.mipmaps(mipmaps);
        t.chunkUpdates(chunkUpdates);
        t.allAnimations(true);
        t.waterLavaAnimations(waterLavaAnimations);
        t.firePortalAnimations(firePortalAnimations);
        t.blockAnimations(blockAnimations);
        // free optimisations: on in every preset
        t.animateOnlyVisible(true);
        t.faceCulling(true);
        t.fogOcclusion(true);
        t.entityCulling(true);
    }

    /**
     * True when the current vanilla values are this preset's (used to highlight the active preset card);
     * the render distance may be lower than the preset's when the machine caps it.
     */
    public boolean matches(int renderDistance, int maxDistance, boolean fancyGraphics, boolean smoothLighting, int clouds,
                           int particles, boolean entityShadows, int biomeBlend) {
        return renderDistance == Math.min(maxDistance, this.renderDistance)
                && fancyGraphics == this.fancyGraphics
                && smoothLighting == this.smoothLighting
                && clouds == this.clouds
                && particles == this.particles
                && entityShadows == this.entityShadows
                && biomeBlend == this.biomeBlend;
    }
}
