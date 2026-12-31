package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.phasecore.Features;
import dev.phasecore.compat.GuiPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
//? if >=26.2 {
import net.minecraft.client.gui.Hud;
//?} else
/*import net.minecraft.client.gui.Gui;*/
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Smooth UI: the player list slides in and out. */
//? if >=26.4 {
/*@Mixin(PlayerTabOverlay.class)
*///?} else if >=26.2 {
@Mixin(Hud.class)
//?} else
/*@Mixin(Gui.class)*/
public abstract class PlayerListMixin {
    //? if >=26.4 {
    /*@Unique
    private static final String OUTER = "extractRenderState";
    @Unique
    private static final String LIST = "extractContents";
    *///?} else {
    @Unique
    private static final String OUTER = "extractTabList";
    @Unique
    private static final String LIST = "extractRenderState";
    //?}

    @ModifyExpressionValue(method = OUTER, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean phasecore$listShown(boolean pressed) {
        return Features.smooth.listShown(pressed);
    }

    @WrapOperation(method = OUTER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;" + LIST + "(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V"))
    private void phasecore$slide(PlayerTabOverlay list, GuiGraphics context, int width, Scoreboard scoreboard, Objective objective,
                                 Operation<Void> original) {
        float shift = Features.smooth.listShift(Minecraft.getInstance());
        GuiPose.translate(context, 0f, shift);
        original.call(list, context, width, scoreboard, objective);
        GuiPose.translate(context, 0f, -shift);
    }
}
