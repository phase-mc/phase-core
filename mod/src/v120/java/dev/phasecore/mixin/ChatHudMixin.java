package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.GuiPose;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Glass plate behind the chat lines and the short slide of new ones. Plain injections: they run every frame, and
 * wrapped calls would box their arguments.
 */
@Mixin(ChatComponent.class)
public abstract class ChatHudMixin {
    //? if >=1.21 {
    private static final String ADD_LINES = "addMessageToDisplayQueue";
    private static final String REBUILD = "refreshTrimmedMessages";
    //?} else {
    /*private static final String ADD_LINES = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V";
    private static final String REBUILD = "refreshTrimmedMessage";
    *///?}

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private List<GuiMessage.Line> trimmedMessages;

    @Shadow
    private int chatScrollbarPos;

    @Unique
    private boolean phasecore$clipped;

    @Unique
    private boolean phasecore$refreshing;

    @Unique
    private GuiMessage.Line phasecore$newest;

    @Shadow
    protected abstract boolean isChatFocused();

    @Shadow
    private int getLineHeight() {
        throw new AssertionError();
    }

    /** The chat is visible and has lines from here on; the matrix is still the plain GUI one. */
    //? if >=1.21 {
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", shift = At.Shift.AFTER))
    //?} else {
    /*@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;guiHeight()I", ordinal = 0))
    *///?}
    private void phasecore$plate(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context, @Local(argsOnly = true, ordinal = 0) int tick) {
        if (Features.glass.chatOn()) {
            Features.glass.chatPlate(context, minecraft, (ChatComponent) (Object) this, trimmedMessages, chatScrollbarPos, getLineHeight(), tick,
                    isChatFocused());
        }
    }

    /** New lines rise from behind the lower edge of the chat, never over the hotbar. */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V", ordinal = 0, shift = At.Shift.AFTER))
    private void phasecore$slide(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        float shift = isChatFocused() ? 0f : Features.smooth.chatShift();
        phasecore$clipped = shift > 0.001f;
        if (phasecore$clipped) {
            GuiPose.clip(context, 0, 0, context.guiWidth(), context.guiHeight() - 40);
            context.pose().translate(0f, shift * getLineHeight(), 0f);
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void phasecore$endSlide(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        if (phasecore$clipped) {
            phasecore$clipped = false;
            context.disableScissor();
        }
    }

    /** The first fill of a line is its own background: the glass plate already stands for it. */
    @WrapWithCondition(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 0))
    private boolean phasecore$noLineBackground(GuiGraphics context, int x1, int y1, int x2, int y2, int color) {
        return !Features.glass.chatOn();
    }

    @Inject(method = ADD_LINES, at = @At("HEAD"))
    private void phasecore$beforeMessage(CallbackInfo ci) {
        phasecore$newest = trimmedMessages.isEmpty() ? null : trimmedMessages.get(0);
    }

    @Inject(method = ADD_LINES, at = @At("TAIL"))
    private void phasecore$afterMessage(CallbackInfo ci) {
        if (!phasecore$refreshing) {
            int added = 0;
            while (added < 3 && added < trimmedMessages.size() && trimmedMessages.get(added) != phasecore$newest) {
                added++;
            }
            Features.smooth.messageAdded(added);
        }
        phasecore$newest = null;
    }

    /** A rebuild (new width, scale or language) adds every old line again; those must not slide. */
    @Inject(method = REBUILD, at = @At("HEAD"))
    private void phasecore$refreshStart(CallbackInfo ci) {
        phasecore$refreshing = true;
    }

    @Inject(method = REBUILD, at = @At("TAIL"))
    private void phasecore$refreshEnd(CallbackInfo ci) {
        phasecore$refreshing = false;
    }
}
