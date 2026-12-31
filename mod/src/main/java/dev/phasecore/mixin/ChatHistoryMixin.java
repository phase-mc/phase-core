package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
//? if <1.21 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
*///?}
import dev.phasecore.Features;
import dev.phasecore.chat.ChatStamp;
import dev.phasecore.chat.Repeats;
import net.minecraft.client.GuiMessage;
//? if <1.21 {
/*import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.gui.Font;
*///?}
import net.minecraft.client.gui.components.ChatComponent;
//? if <1.21 {
/*import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.util.FormattedCharSequence;
*///?}
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
//? if <1.21
/*import org.spongepowered.asm.mixin.Unique;*/
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if <1.21
/*import org.spongepowered.asm.mixin.injection.ModifyArg;*/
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
    //? if >=1.21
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

    //? if <1.21 {
    /*private static final String ADD = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V";

    /^* The message whose lines are being added; the game itself makes it only after them. ^/
    @Unique
    private GuiMessage phasecore$current;

    @Inject(method = ADD, at = @At("HEAD"))
    private void phasecore$arrives(Component content, MessageSignature signature, int tick, GuiMessageTag tag, boolean rebuilt, CallbackInfo ci) {
        if (!rebuilt) {
            phasecore$current = new GuiMessage(tick, content, signature, tag);
            phasecore$stack(phasecore$current, ci);
        }
    }

    @Inject(method = "refreshTrimmedMessage", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;" + ADD))
    private void phasecore$again(CallbackInfo ci, @Local GuiMessage message) {
        phasecore$current = message;
    }

    @WrapOperation(method = ADD, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/ComponentRenderUtils;wrapComponents(Lnet/minecraft/network/chat/FormattedText;ILnet/minecraft/client/gui/Font;)Ljava/util/List;"))
    private List<FormattedCharSequence> phasecore$lines(FormattedText text, int width, Font font, Operation<List<FormattedCharSequence>> original) {
        GuiMessage message = phasecore$current;
        if (Features.search != null && !Features.search.shows(message)) {
            return List.of();
        }
        GuiMessage shown = Features.search == null ? message : Features.search.marked(message);
        return original.call(Features.chat == null ? shown.content() : Features.chat.decorated(message, shown).content(), width, font);
    }

    @ModifyArg(method = ADD, at = @At(value = "INVOKE", target = "Ljava/util/List;add(ILjava/lang/Object;)V", ordinal = 1), index = 1)
    private Object phasecore$kept(Object message) {
        return phasecore$current;
    }

    *///?}
    //? if >=1.21 {
    @ModifyExpressionValue(method = {"addMessageToDisplayQueue", "addMessageToQueue"}, at = @At(value = "CONSTANT", args = "intValue=100"))
    //?} else
    /*@ModifyExpressionValue(method = ADD, at = @At(value = "CONSTANT", args = "intValue=100"))*/
    private int phasecore$limit(int limit) {
        return Features.chat == null ? limit : Features.chat.limit(limit);
    }
}
