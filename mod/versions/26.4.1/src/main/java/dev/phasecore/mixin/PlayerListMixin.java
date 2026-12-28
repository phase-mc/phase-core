package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.phasecore.Features;
import dev.phasecore.compat.GuiPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Smooth UI: the player list slides in and out. */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerListMixin {
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean phasecore$listShown(boolean pressed) {
        return Features.smooth.listShown(pressed);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V"))
    private void phasecore$slide(PlayerTabOverlay list, GuiGraphicsExtractor context, int width, Scoreboard scoreboard, Objective objective,
                                 Operation<Void> original) {
        float shift = Features.smooth.listShift(Minecraft.getInstance());
        GuiPose.translate(context, 0f, shift);
        original.call(list, context, width, scoreboard, objective);
        GuiPose.translate(context, 0f, -shift);
    }
}
