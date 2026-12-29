package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The search of the chat works on the lines only: messages without the query get none, so scrolling and clicks follow
 * what is on screen. The history keeps every message.
 */
@Mixin(ChatComponent.class)
public abstract class ChatSearchMixin {
    @Inject(method = "addMessageToDisplayQueue", at = @At("HEAD"), cancellable = true)
    private void phasecore$filter(GuiMessage message, CallbackInfo ci) {
        if (Features.search != null && !Features.search.shows(message)) {
            ci.cancel();
        }
    }

    @ModifyVariable(method = "addMessageToDisplayQueue", at = @At("HEAD"), argsOnly = true)
    private GuiMessage phasecore$mark(GuiMessage message) {
        return Features.search == null ? message : Features.search.marked(message);
    }
}
