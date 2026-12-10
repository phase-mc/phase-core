package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.combat.CombatEvents;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * The game's own hitbox frames (F3+B) with colours by kind (players, hostile and peaceful creatures, items and shots,
 * friends in their own colour), a line width, an optional soft fill and a filter down to the current target. Boxes
 * keep their real size, hide behind blocks as usual, and invisible entities stay invisible.
 */
public final class HitboxModule extends Module {
    private static final int[] SWATCHES = {Colors.SUN, Colors.MOONLIGHT, Colors.BONE, Colors.DUST, Colors.ICE, Colors.MINT,
            Colors.CORAL, Colors.DANGER};

    private final ChoiceSetting who = add(new ChoiceSetting("hitbox_who", "all", "all", "living", "players"));
    public final BoolSetting onlyTarget = add(new BoolSetting("hitbox_target", false));
    private final ColorSetting color = add(ColorSetting.themed("hitbox_color", ColorSetting.THEME, SWATCHES));
    private final ColorSetting hostile = add(ColorSetting.themed("hitbox_hostile", Colors.CORAL, SWATCHES));
    private final ColorSetting passive = add(ColorSetting.themed("hitbox_passive", Colors.BONE, SWATCHES));
    private final ColorSetting objects = add(ColorSetting.themed("hitbox_objects", Colors.DUST, SWATCHES));
    private final FloatSetting width = add(new FloatSetting("hitbox_width", 2f, 1f, 5f, 0.5f, FloatSetting.Format.NUMBER));
    public final BoolSetting fill = add(new BoolSetting("hitbox_fill", false));
    private final FloatSetting fillOpacity = add(new FloatSetting("hitbox_fill_opacity", 0.12f, 0.05f, 0.4f, 0.01f,
            FloatSetting.Format.PERCENT));
    public final BoolSetting eyes = add(new BoolSetting("hitbox_eyes", false));
    public final BoolSetting look = add(new BoolSetting("hitbox_look", false));

    public HitboxModule() {
        super(ModuleIds.HITBOX, ModuleCategory.COMBAT, false);
        fillOpacity.visibleWhen(fill::on);
        hostile.visibleWhen(() -> !who.is("players"));
        passive.visibleWhen(() -> !who.is("players"));
        objects.visibleWhen(() -> who.is("all"));
    }

    public boolean shows(Entity entity) {
        boolean kind = who.is("all") || (who.is("players") ? entity instanceof PlayerEntity : entity instanceof LivingEntity);
        return kind && (!onlyTarget.on() || CombatEvents.isTarget(MinecraftClient.getInstance(), entity));
    }

    /** The players' colour, also the one the Pult shows on the model. */
    public int color() {
        return color.argb();
    }

    /** Colour of this entity's frame: friends first, then by kind. */
    public int color(Entity entity) {
        if (Features.on(Features.friends) && Features.friends.isFriend(entity)) {
            return Features.friends.color();
        }
        return switch (CombatEvents.kind(entity)) {
            case PLAYER -> color.argb();
            case HOSTILE -> hostile.argb();
            case PASSIVE -> passive.argb();
            case OTHER -> objects.argb();
        };
    }

    /** Line width in physical pixels at 1080p. */
    public float width() {
        return width.value();
    }

    public float fillOpacity() {
        return fillOpacity.value();
    }
}
