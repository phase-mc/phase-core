package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.ui.screen.PhaseScreen;
import dev.phasecore.visual.Crosshair;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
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
@Mixin(Gui.class)
public abstract class InGameHudMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Unique
    private static final Identifier phasecore$PUMPKIN = Identifier.withDefaultNamespace("textures/misc/pumpkinblur.png");

    /** Movement of the part being drawn; taken back right after it. */
    @Unique
    private float phasecore$shift;

    /** The editors keep their buttons where the hotbar and the chat are; those come back with the editor closed. */
    @Inject(method = {"renderHotbarAndDecorations", "renderOverlayMessage", "renderChat"}, at = @At("HEAD"),
            cancellable = true)
    private void phasecore$editing(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        if (minecraft.screen instanceof PhaseScreen screen && screen.hidesGameHud()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true)
    private void phasecore$crosshair(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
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
    @Inject(method = "renderItemHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V", ordinal = 1))
    private void phasecore$slot(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        phasecore$shift = minecraft.getCameraEntity() instanceof Player player
                ? Features.smooth.slotShift(GameCompat.selectedSlot(player.getInventory())) : 0f;
        GuiPose.translate(context, phasecore$shift, 0f);
    }

    @Inject(method = "renderItemHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V", ordinal = 1,
            shift = At.Shift.AFTER))
    private void phasecore$afterSlot(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        GuiPose.translate(context, -phasecore$shift, 0f);
    }

    /** Inside the hotbar's own layer: anything drawn later at the same height would end up under the items. */
    @Inject(method = "renderItemHotbar", at = @At("TAIL"))
    private void phasecore$locks(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        Features.lockSlot.hud(context, minecraft);
    }

    @ModifyExpressionValue(method = "renderTabList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean phasecore$listShown(boolean pressed) {
        return Features.smooth.listShown(pressed);
    }

    @Inject(method = "renderTabList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V"))
    private void phasecore$list(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        phasecore$shift = Features.smooth.listShift(minecraft);
        GuiPose.translate(context, 0f, phasecore$shift);
    }

    @Inject(method = "renderTabList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V",
            shift = At.Shift.AFTER))
    private void phasecore$afterList(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        GuiPose.translate(context, 0f, -phasecore$shift);
    }

    @Inject(method = "renderFood", at = @At("TAIL"))
    private void phasecore$saturation(GuiGraphics context, Player player, int top, int right, CallbackInfo ci) {
        if (Features.on(Features.saturation)) {
            Features.saturation.render(context, player, top, right);
        }
    }

    @Inject(method = "renderVignette", at = @At("HEAD"), cancellable = true)
    private void phasecore$noVignette(GuiGraphics context, Entity entity, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.vignette.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderTextureOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPumpkin(GuiGraphics context, Identifier texture, float opacity, CallbackInfo ci) {
        if (phasecore$PUMPKIN.equals(texture) && Features.on(Features.cleanView) && Features.cleanView.pumpkin.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderPortalOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPortal(GuiGraphics context, float nauseaStrength, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.portal.on()) {
            ci.cancel();
        }
    }
}
