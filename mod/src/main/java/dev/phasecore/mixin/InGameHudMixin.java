package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.Features;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.ui.screen.PhaseScreen;
import dev.phasecore.visual.Crosshair;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean View switches off HUD overlays; the crosshair, the sidebar, the hotbar frame and the player list get Phase versions. */
@Mixin(InGameHud.class)
public abstract class InGameHudMixin {
    @Shadow
    @Final
    private static Identifier PUMPKIN_BLUR;

    @Shadow
    @Final
    private MinecraftClient client;

    /** Movement of the part being drawn; taken back right after it. */
    @Unique
    private float phasecore$shift;

    /** The editors keep their buttons where the hotbar and the chat are; those come back with the editor closed. */
    @Inject(method = {"renderMainHud", "renderExperienceLevel", "renderOverlayMessage", "renderChat"}, at = @At("HEAD"),
            cancellable = true)
    private void phasecore$editing(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (client.currentScreen instanceof PhaseScreen screen && screen.hidesGameHud()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true)
    private void phasecore$crosshair(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (Features.on(Features.crosshair) && Crosshair.replaces(client)) {
            Features.crosshair.render(context, client);
            ci.cancel();
        }
    }

    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/scoreboard/ScoreboardObjective;)V",
            at = @At("HEAD"), cancellable = true)
    private void phasecore$sidebar(DrawContext context, ScoreboardObjective objective, CallbackInfo ci) {
        if (StreamerModule.hidesSidebar() || Features.glass.sidebar(context, client, objective)) {
            ci.cancel();
        }
    }

    /** The second texture of the hotbar is the frame of the selected slot. */
    @Inject(method = "renderHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lnet/minecraft/util/Identifier;IIII)V", ordinal = 1))
    private void phasecore$slot(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        phasecore$shift = client.getCameraEntity() instanceof PlayerEntity player
                ? Features.smooth.slotShift(player.getInventory().selectedSlot) : 0f;
        context.getMatrices().translate(phasecore$shift, 0f, 0f);
    }

    @Inject(method = "renderHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lnet/minecraft/util/Identifier;IIII)V", ordinal = 1,
            shift = At.Shift.AFTER))
    private void phasecore$afterSlot(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        context.getMatrices().translate(-phasecore$shift, 0f, 0f);
    }

    /** Inside the hotbar's own layer: anything drawn later at the same height would end up under the items. */
    @Inject(method = "renderHotbar", at = @At("TAIL"))
    private void phasecore$locks(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        Features.lockSlot.hud(context, client);
    }

    @ModifyExpressionValue(method = "renderPlayerList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/option/KeyBinding;isPressed()Z"))
    private boolean phasecore$listShown(boolean pressed) {
        return Features.smooth.listShown(pressed);
    }

    @Inject(method = "renderPlayerList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/hud/PlayerListHud;render(Lnet/minecraft/client/gui/DrawContext;ILnet/minecraft/scoreboard/Scoreboard;Lnet/minecraft/scoreboard/ScoreboardObjective;)V"))
    private void phasecore$list(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        phasecore$shift = Features.smooth.listShift(client);
        context.getMatrices().translate(0f, phasecore$shift, 0f);
    }

    @Inject(method = "renderPlayerList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/hud/PlayerListHud;render(Lnet/minecraft/client/gui/DrawContext;ILnet/minecraft/scoreboard/Scoreboard;Lnet/minecraft/scoreboard/ScoreboardObjective;)V",
            shift = At.Shift.AFTER))
    private void phasecore$afterList(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        context.getMatrices().translate(0f, -phasecore$shift, 0f);
    }

    @Inject(method = "renderFood", at = @At("TAIL"))
    private void phasecore$saturation(DrawContext context, PlayerEntity player, int top, int right, CallbackInfo ci) {
        if (Features.on(Features.saturation)) {
            Features.saturation.render(context, player, top, right);
        }
    }

    @Inject(method = "renderVignetteOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noVignette(DrawContext context, Entity entity, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.vignette.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPumpkin(DrawContext context, Identifier texture, float opacity, CallbackInfo ci) {
        if (texture == PUMPKIN_BLUR && Features.on(Features.cleanView) && Features.cleanView.pumpkin.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderPortalOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPortal(DrawContext context, float nauseaStrength, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.portal.on()) {
            ci.cancel();
        }
    }
}
