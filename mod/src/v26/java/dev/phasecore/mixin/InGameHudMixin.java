package dev.phasecore.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.ui.screen.PhaseScreen;
import dev.phasecore.visual.Crosshair;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
//? if >=26.2 {
import net.minecraft.client.gui.Hud;
//?} else
/*import net.minecraft.client.gui.Gui;*/
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean View switches off HUD overlays; the crosshair, the sidebar, the hotbar frame and the player list get Phase versions. */
//? if >=26.2 {
@Mixin(Hud.class)
//?} else
/*@Mixin(Gui.class)*/
public abstract class InGameHudMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Unique
    private static final String SPRITE = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite("
            //? if >=26.4 {
            /*+ "Lnet/minecraft/client/gui/GuiPipeline;"
            *///?} else if >=26.3 {
            /*+ "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"
            *///?} else {
            + "Lcom/mojang/blaze3d/pipeline/RenderPipeline;"
            //?}
            + "Lnet/minecraft/resources/Identifier;IIII)V";

    @Unique
    private static final Identifier phasecore$PUMPKIN = Identifier.withDefaultNamespace("textures/misc/pumpkinblur.png");

    /** Movement of the part being drawn; taken back right after it. */
    @Unique
    private float phasecore$shift;

    /** The editors keep their buttons where the hotbar and the chat are; those come back with the editor closed. */
    @Inject(method = {"extractHotbarAndDecorations", "extractOverlayMessage", "extractChat"}, at = @At("HEAD"),
            cancellable = true)
    private void phasecore$editing(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        if (minecraft.gui.screen() instanceof PhaseScreen screen && screen.hidesGameHud()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void phasecore$crosshair(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        if (Features.on(Features.crosshair) && Crosshair.replaces(minecraft)) {
            Features.crosshair.render(context, minecraft);
            ci.cancel();
        }
    }

    @Inject(method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/scores/Objective;)V",
            at = @At("HEAD"), cancellable = true)
    private void phasecore$sidebar(GuiGraphics context, Objective objective, CallbackInfo ci) {
        if (StreamerModule.hidesSidebar() || Features.glass.sidebar(context, minecraft, objective)) {
            ci.cancel();
        }
    }

    /** The second texture of the hotbar is the frame of the selected slot. */
    @Inject(method = "extractItemHotbar", at = @At(value = "INVOKE",
            target = SPRITE, ordinal = 1))
    private void phasecore$slot(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        phasecore$shift = minecraft.getCameraEntity() instanceof Player player
                ? Features.smooth.slotShift(GameCompat.selectedSlot(player.getInventory())) : 0f;
        GuiPose.translate(context, phasecore$shift, 0f);
    }

    @Inject(method = "extractItemHotbar", at = @At(value = "INVOKE",
            target = SPRITE, ordinal = 1,
            shift = At.Shift.AFTER))
    private void phasecore$afterSlot(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        GuiPose.translate(context, -phasecore$shift, 0f);
    }

    /** Inside the hotbar's own layer: anything drawn later at the same height would end up under the items. */
    @Inject(method = "extractItemHotbar", at = @At("TAIL"))
    private void phasecore$locks(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        Features.lockSlot.hud(context, minecraft);
    }

    @Inject(method = "extractFood", at = @At("TAIL"))
    private void phasecore$saturation(GuiGraphics context, Player player, int top, int right, CallbackInfo ci) {
        if (Features.on(Features.saturation)) {
            Features.saturation.render(context, player, top, right);
        }
    }

    @Inject(method = "extractVignette", at = @At("HEAD"), cancellable = true)
    private void phasecore$noVignette(GuiGraphics context, Entity entity, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.vignette.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractTextureOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPumpkin(GuiGraphics context, Identifier texture, float opacity, CallbackInfo ci) {
        if (phasecore$PUMPKIN.equals(texture) && Features.on(Features.cleanView) && Features.cleanView.pumpkin.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractPortalOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPortal(GuiGraphics context, float nauseaStrength, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.portal.on()) {
            ci.cancel();
        }
    }
}
