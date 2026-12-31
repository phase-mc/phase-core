package dev.phasecore.mixin;

import dev.phasecore.compat.GuiShapes;
import net.minecraft.client.gui.render.state.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Phase shapes that still wait go out before anything the game takes after them, so the order of drawing is kept. */
@Mixin(GuiRenderState.class)
public abstract class GuiRenderStateMixin {
    @Inject(method = {"nextStratum", "blurBeforeThisStratum", "submitItem", "submitText", "submitPicturesInPictureState",
            "submitGuiElement"}, at = @At("HEAD"))
    private void phasecore$shapesFirst(CallbackInfo ci) {
        GuiShapes.send();
    }
}
