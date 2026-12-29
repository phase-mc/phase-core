package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.GuiPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Glass plate behind the chat lines and the short slide of new ones.
 */
@Mixin(ChatComponent.class)
public abstract class ChatHudMixin {
    @Unique
    private static final String RENDER = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;"
            //? if >=26.4 {
            /*+ "ILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V";
            *///?} else {
            + "IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V";
            //?}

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
    private int getLineHeight() {
        throw new AssertionError();
    }

    @Unique
    private static boolean phasecore$focused(ChatComponent.DisplayMode mode) {
        return mode != ChatComponent.DisplayMode.BACKGROUND;
    }

    /**
     * The plate, and the slide: new lines rise from behind the lower edge of the chat, never over the hotbar. The clip
     * area has to stand before the game prepares its text, and the matrix is still the plain GUI one.
     */
    @Inject(method = RENDER, at = @At(value = "INVOKE", target = "Lorg/joml/Matrix3x2fStack;pushMatrix()Lorg/joml/Matrix3x2fStack;",
            remap = false, shift = At.Shift.AFTER))
    private void phasecore$plate(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context, @Local(argsOnly = true, ordinal = 0) int tick,
                                 @Local(argsOnly = true) ChatComponent.DisplayMode mode) {
        phasecore$clipped = false;
        if (trimmedMessages.isEmpty()) {
            return;
        }
        boolean focused = phasecore$focused(mode);
        if (Features.glass.chatOn()) {
            Features.glass.chatPlate(context, minecraft, (ChatComponent) (Object) this, trimmedMessages, chatScrollbarPos, getLineHeight(), tick, focused);
        }
        float shift = focused ? 0f : Features.smooth.chatShift();
        phasecore$clipped = shift > 0.001f;
        if (phasecore$clipped) {
            context.enableScissor(0, 0, context.guiWidth(), context.guiHeight() - 40);
            GuiPose.translate(context, 0f, shift * getLineHeight() * minecraft.options.chatScale().get().floatValue());
        }
    }

    @Inject(method = RENDER, at = @At("TAIL"))
    private void phasecore$endSlide(CallbackInfo ci, @Local(argsOnly = true) GuiGraphics context) {
        if (phasecore$clipped) {
            phasecore$clipped = false;
            context.disableScissor();
        }
    }

    /** The first walk over the lines draws their backgrounds: the glass plate already stands for them. */
    @WrapOperation(method = "extractRenderState(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;"
            + "IILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;)V", at = @At(value = "INVOKE",
            ordinal = 0, target = "Lnet/minecraft/client/gui/components/ChatComponent;forEachLine(Lnet/minecraft/client/gui/components/ChatComponent$AlphaCalculator;Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;)I"))
    private int phasecore$noLineBackground(ChatComponent chat, @Coerce Object alpha, @Coerce Object lines,
                                           Operation<Integer> original) {
        return Features.glass.chatOn() ? 0 : original.call(chat, alpha, lines);
    }

    @Inject(method = "addMessageToDisplayQueue", at = @At("HEAD"))
    private void phasecore$beforeMessage(GuiMessage message, CallbackInfo ci) {
        phasecore$newest = trimmedMessages.isEmpty() ? null : trimmedMessages.getFirst();
    }

    @Inject(method = "addMessageToDisplayQueue", at = @At("TAIL"))
    private void phasecore$afterMessage(GuiMessage message, CallbackInfo ci) {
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
    @Inject(method = "refreshTrimmedMessages", at = @At("HEAD"))
    private void phasecore$refreshStart(CallbackInfo ci) {
        phasecore$refreshing = true;
    }

    @Inject(method = "refreshTrimmedMessages", at = @At("TAIL"))
    private void phasecore$refreshEnd(CallbackInfo ci) {
        phasecore$refreshing = false;
    }
}
