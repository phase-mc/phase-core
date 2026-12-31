package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.phasecore.Features;
import dev.phasecore.chat.ChatStamp;
import dev.phasecore.chat.Repeats;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** The chat's memory: repeats of a message take one place, and older messages stay longer. */
@Mixin(ChatComponent.class)
public abstract class ChatHistoryMixin {
    @Shadow
    @Final
    private List<GuiMessage> allMessages;
    @Shadow
    @Final
    private List<GuiMessage.Line> trimmedMessages;
    @Shadow
    private int chatScrollbarPos;

    @Shadow
    public abstract void scrollChat(int lines);

    /** The log gets every new message once, right before the chat shows it, so a repeat takes the old one away here. */
    @Inject(method = "logChatMessage", at = @At("HEAD"))
    private void phasecore$stack(GuiMessage message, CallbackInfo ci) {
        if (Features.chat == null || !Features.chat.stacks() || allMessages.isEmpty()) {
            return;
        }
        GuiMessage before = allMessages.get(0);
        if (!Repeats.same(before.content().getString(), message.content().getString())) {
            return;
        }
        ((ChatStamp) (Object) message).phasecore$setRepeats(((ChatStamp) (Object) before).phasecore$repeats() + 1);
        allMessages.remove(0);
        // a message the search hides has no lines to take away
        if (Features.search == null || Features.search.shows(before)) {
            int lines = Repeats.newestLines(trimmedMessages, GuiMessage.Line::endOfEntry);
            trimmedMessages.subList(0, lines).clear();
            if (chatScrollbarPos > 0) {
                scrollChat(-lines);
            }
        }
    }

    @ModifyExpressionValue(method = {"addMessageToDisplayQueue", "addMessageToQueue"}, at = @At(value = "CONSTANT", args = "intValue=100"))
    private int phasecore$limit(int limit) {
        return Features.chat == null ? limit : Features.chat.limit(limit);
    }
}
