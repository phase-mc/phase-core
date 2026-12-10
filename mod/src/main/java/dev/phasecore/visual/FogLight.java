package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import net.minecraft.block.enums.CameraSubmersionType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;

/**
 * «Туман и свет»: the fog a little nearer or farther, its colour leaning to the theme or to the night, and a soft
 * brightness lift through the lightmap's gamma, which is the player's own again the moment the module stops. The fogs
 * that protect (blindness, darkness, lava, powder snow) are never changed, water only when the player allows it; the
 * lift waits while blindness or darkness is on. Only the picture changes.
 */
public final class FogLight extends Module {
    private final FloatSetting start = add(new FloatSetting("fog_start", 1f, 0.25f, 2f, 0.05f, FloatSetting.Format.MULTIPLIER));
    private final FloatSetting end = add(new FloatSetting("fog_end", 1f, 0.25f, 2f, 0.05f, FloatSetting.Format.MULTIPLIER));
    private final ChoiceSetting tint = add(new ChoiceSetting("fog_tint", "theme", "off", "theme", "night"));
    private final FloatSetting tintStrength = add(new FloatSetting("fog_tint_strength", 0.25f, 0.05f, 0.8f, 0.05f,
            FloatSetting.Format.PERCENT));
    private final BoolSetting water = add(new BoolSetting("fog_water", false));
    private final FloatSetting light = add(new FloatSetting("light_lift", 0.2f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT));

    private double gammaIn = Double.NaN;
    private float liftIn = Float.NaN;
    private Double gammaOut;

    public FogLight() {
        super(ModuleIds.FOG_LIGHT, ModuleCategory.WORLD, false);
        tintStrength.visibleWhen(() -> !tint.is("off"));
    }

    /** What the camera is in and which effects it has, as {@link FogRules} sees it. */
    public static FogRules.Fog fog(Camera camera, boolean sky, boolean thick) {
        CameraSubmersionType sub = camera.getSubmersionType();
        FogRules.Medium medium = switch (sub) {
            case LAVA -> FogRules.Medium.LAVA;
            case POWDER_SNOW -> FogRules.Medium.POWDER_SNOW;
            case WATER -> FogRules.Medium.WATER;
            default -> FogRules.Medium.AIR;
        };
        Entity e = camera.getFocusedEntity();
        boolean blind = e instanceof LivingEntity l && l.hasStatusEffect(StatusEffects.BLINDNESS);
        boolean dark = e instanceof LivingEntity l && l.hasStatusEffect(StatusEffects.DARKNESS);
        return FogRules.classify(medium, blind, dark, sky, thick);
    }

    /** Whether the distance of this fog changes now. */
    public boolean movesDistance(FogRules.Fog fog) {
        return isActive() && FogRules.distance(fog, water.on());
    }

    public float start(float vanilla) {
        return vanilla * start.value();
    }

    public float end(float vanilla) {
        return vanilla * end.value();
    }

    /** Share of the tint colour in the fog now; 0 when the fog keeps its colour. */
    public float tint(FogRules.Fog fog) {
        if (!isActive() || tint.is("off") || !FogRules.color(fog, water.on())) {
            return 0f;
        }
        return tintStrength.value();
    }

    /** The colour the fog leans to: the theme's accent or the night. */
    public int tintColor() {
        return tint.is("night") ? Colors.NIGHT : ThemeAccent.current();
    }

    /** The lightmap's gamma: the player's own, lifted while the module works and nothing protective is on. */
    public Object gamma(Object own) {
        if (!isActive() || light.value() <= 0f || !(own instanceof Double g)) {
            return own;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        Entity e = client.getCameraEntity();
        boolean blind = e instanceof LivingEntity l && l.hasStatusEffect(StatusEffects.BLINDNESS);
        boolean dark = e instanceof LivingEntity l && l.hasStatusEffect(StatusEffects.DARKNESS);
        if (!FogRules.lightAllowed(blind, dark)) {
            return own;
        }
        // one boxed value per change, not per update
        if (g != gammaIn || light.value() != liftIn || gammaOut == null) {
            gammaIn = g;
            liftIn = light.value();
            gammaOut = FogRules.gamma(g, liftIn);
        }
        return gammaOut;
    }

    public static boolean on() {
        return Features.on(Features.fogLight);
    }
}
