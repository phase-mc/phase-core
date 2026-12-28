package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.compat.GameCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Names above players: size, plate and shadow. Who has a name and from how far it is seen stays the game's rule. */
public final class Nametags extends Module {
    private final FloatSetting size = add(new FloatSetting("tag_size", 1f, 0.75f, 1.5f, 0.05f, FloatSetting.Format.PERCENT));
    private final FloatSetting plate = add(new FloatSetting("tag_plate", 0.35f, 0f, 0.8f, 0.05f, FloatSetting.Format.PERCENT));
    private final BoolSetting shadow = add(new BoolSetting("tag_shadow", true));
    private final BoolSetting own = add(new BoolSetting("tag_own", true));

    public Nametags() {
        super(ModuleIds.NAMETAGS, ModuleCategory.WORLD, false);
    }

    public static float size(Entity entity) {
        return entity instanceof Player && Features.on(Features.nametags) ? Features.nametags.size.value() : 1f;
    }

    public static float plate(Entity entity, float game) {
        return entity instanceof Player && Features.on(Features.nametags) ? Features.nametags.plate.value() : game;
    }

    public static boolean shadow(Entity entity, boolean game) {
        return entity instanceof Player && Features.on(Features.nametags) ? Features.nametags.shadow.on() : game;
    }

    /** The player's own name in the third person; screens that draw the player (inventory, wardrobe) stay clean. */
    public static boolean ownShown(Entity entity) {
        if (!Features.on(Features.nametags) || !Features.nametags.own.on()) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        return entity == client.player && entity == client.getCameraEntity() && !GameCompat.hudHidden(client)
                && !client.options.getCameraType().isFirstPerson() && !entity.isInvisible() && !entity.isVehicle()
                && (client.screen == null || client.screen instanceof ChatScreen);
    }
}
