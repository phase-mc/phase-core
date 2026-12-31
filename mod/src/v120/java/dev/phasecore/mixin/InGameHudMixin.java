package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
//? if <1.21
/*import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;*/
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.ui.screen.PhaseScreen;
import dev.phasecore.visual.Crosshair;
//? if >=1.21
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
//? if <1.21
/*import net.minecraft.client.gui.components.ChatComponent;*/
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
//? if <1.21
/*import net.minecraft.world.entity.LivingEntity;*/
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Objective;
//? if <1.21
/*import org.objectweb.asm.Opcodes;*/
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
    //? if >=1.21 {
    private static final String HOTBAR = "renderItemHotbar";
    private static final String HOTBAR_IMAGE = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite("
            //? if >=1.21.4
            /*+ "Ljava/util/function/Function;"*/
            + "Lnet/minecraft/resources/ResourceLocation;IIII)V";
    private static final String PLAYER_LIST = "renderTabList";
    //?} else {
    /*private static final String HOTBAR = "renderHotbar";
    private static final String HOTBAR_IMAGE = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIII)V";
    private static final String PLAYER_LIST = "render";
    *///?}

    @Unique
    private static final ResourceLocation phasecore$PUMPKIN = ResourceLocation.withDefaultNamespace("textures/misc/pumpkinblur.png");

    @Shadow
    @Final
    private Minecraft minecraft;

    /** Movement of the part being drawn; taken back right after it. */
    @Unique
    private float phasecore$shift;

    /** The editors keep their buttons where the hotbar and the chat are; those come back with the editor closed. */
    //? if >=1.21 {
    @Inject(method = {"renderHotbarAndDecorations", "renderExperienceLevel", "renderOverlayMessage", "renderChat"}, at = @At("HEAD"),
            cancellable = true)
    private void phasecore$editing(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        if (phasecore$hidden()) {
            ci.cancel();
        }
    }
    //?} else {
    /*@Inject(method = {"renderHotbar", "renderPlayerHealth", "renderVehicleHealth", "renderJumpMeter", "renderExperienceBar",
            "renderSelectedItemName"}, at = @At("HEAD"), cancellable = true)
    private void phasecore$editing(CallbackInfo ci) {
        if (phasecore$hidden()) {
            ci.cancel();
        }
    }

    @ModifyExpressionValue(method = "render", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
            target = "Lnet/minecraft/client/gui/Gui;overlayMessageTime:I"))
    private int phasecore$editingMessage(int time) {
        return phasecore$hidden() ? 0 : time;
    }

    @WrapWithCondition(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/ChatComponent;render(Lnet/minecraft/client/gui/GuiGraphics;III)V"))
    private boolean phasecore$editingChat(ChatComponent chat, GuiGraphics context, int tick, int mouseX, int mouseY) {
        return !phasecore$hidden();
    }
    *///?}

    @Unique
    private boolean phasecore$hidden() {
        return minecraft.screen instanceof PhaseScreen screen && screen.hidesGameHud();
    }

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true)
    //? if >=1.21 {
    private void phasecore$crosshair(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
    //?} else {
    /*private void phasecore$crosshair(GuiGraphics context, CallbackInfo ci) {
    *///?}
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
    @Inject(method = HOTBAR, at = @At(value = "INVOKE", target = HOTBAR_IMAGE, ordinal = 1))
    private void phasecore$slot(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        phasecore$shift = minecraft.getCameraEntity() instanceof Player player
                ? Features.smooth.slotShift(GameCompat.selectedSlot(player.getInventory())) : 0f;
        context.pose().translate(phasecore$shift, 0f, 0f);
    }

    @Inject(method = HOTBAR, at = @At(value = "INVOKE", target = HOTBAR_IMAGE, ordinal = 1, shift = At.Shift.AFTER))
    private void phasecore$afterSlot(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        context.pose().translate(-phasecore$shift, 0f, 0f);
    }

    /** Inside the hotbar's own layer: anything drawn later at the same height would end up under the items. */
    @Inject(method = HOTBAR, at = @At("TAIL"))
    private void phasecore$locks(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        Features.lockSlot.hud(context, minecraft);
    }

    @ModifyExpressionValue(method = PLAYER_LIST, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean phasecore$listShown(boolean pressed) {
        return Features.smooth.listShown(pressed);
    }

    @Inject(method = PLAYER_LIST, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V"))
    private void phasecore$list(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        phasecore$shift = Features.smooth.listShift(minecraft);
        context.pose().translate(0f, phasecore$shift, 0f);
    }

    @Inject(method = PLAYER_LIST, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V",
            shift = At.Shift.AFTER))
    private void phasecore$afterList(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        context.pose().translate(0f, -phasecore$shift, 0f);
    }

    //? if >=1.21 {
    @Inject(method = "renderFood", at = @At("TAIL"))
    private void phasecore$saturation(GuiGraphics context, Player player, int top, int right, CallbackInfo ci) {
        if (Features.on(Features.saturation)) {
            Features.saturation.render(context, player, top, right);
        }
    }
    //?} else {
    /*@Shadow
    private LivingEntity getPlayerVehicleWithHealth() {
        throw new AssertionError();
    }

    @Shadow
    private int getVehicleMaxHearts(LivingEntity vehicle) {
        throw new AssertionError();
    }

    /^* The hunger row has just been drawn, unless the hearts of a horse stand in its place. ^/
    @Inject(method = "renderPlayerHealth", at = @At(value = "INVOKE_STRING", args = "ldc=air",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V"))
    private void phasecore$saturation(GuiGraphics context, CallbackInfo ci) {
        if (Features.on(Features.saturation) && minecraft.getCameraEntity() instanceof Player player
                && getVehicleMaxHearts(getPlayerVehicleWithHealth()) == 0) {
            Features.saturation.render(context, player, context.guiHeight() - 39, context.guiWidth() / 2 + 91);
        }
    }
    *///?}

    @Inject(method = "renderVignette", at = @At("HEAD"), cancellable = true)
    private void phasecore$noVignette(GuiGraphics context, Entity entity, CallbackInfo ci) {
        if (Features.on(Features.cleanView) && Features.cleanView.vignette.on()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderTextureOverlay", at = @At("HEAD"), cancellable = true)
    private void phasecore$noPumpkin(GuiGraphics context, ResourceLocation texture, float opacity, CallbackInfo ci) {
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
