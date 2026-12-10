package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.phasecore.Features;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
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
@Mixin(ChatHud.class)
public abstract class ChatHudMixin {
    @Shadow
    @Final
    private MinecraftClient client;

    @Shadow
    @Final
    private List<ChatHudLine.Visible> visibleMessages;

    @Shadow
    private int scrolledLines;

    @Unique
    private boolean phasecore$clipped;

    @Unique
    private boolean phasecore$refreshing;

    @Unique
    private ChatHudLine.Visible phasecore$newest;

    @Shadow
    private int getLineHeight() {
        throw new AssertionError();
    }

    /** The chat is visible and has lines from here on; the matrix is still the plain GUI one. */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/profiler/Profiler;push(Ljava/lang/String;)V", shift = At.Shift.AFTER))
    private void phasecore$plate(DrawContext context, int tick, int mouseX, int mouseY, boolean focused, CallbackInfo ci) {
        if (Features.glass.chatOn()) {
            Features.glass.chatPlate(context, client, (ChatHud) (Object) this, visibleMessages, scrolledLines, getLineHeight(), tick, focused);
        }
    }

    /** New lines rise from behind the lower edge of the chat, never over the hotbar. */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/util/math/MatrixStack;translate(FFF)V", ordinal = 0, shift = At.Shift.AFTER))
    private void phasecore$slide(DrawContext context, int tick, int mouseX, int mouseY, boolean focused, CallbackInfo ci) {
        float shift = focused ? 0f : Features.smooth.chatShift();
        phasecore$clipped = shift > 0.001f;
        if (phasecore$clipped) {
            context.enableScissor(0, 0, context.getScaledWindowWidth(), context.getScaledWindowHeight() - 40);
            context.getMatrices().translate(0f, shift * getLineHeight(), 0f);
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void phasecore$endSlide(DrawContext context, int tick, int mouseX, int mouseY, boolean focused, CallbackInfo ci) {
        if (phasecore$clipped) {
            phasecore$clipped = false;
            context.disableScissor();
        }
    }

    /** The first fill of a line is its own background: the glass plate already stands for it. */
    @WrapWithCondition(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;fill(IIIII)V", ordinal = 0))
    private boolean phasecore$noLineBackground(DrawContext context, int x1, int y1, int x2, int y2, int color) {
        return !Features.glass.chatOn();
    }

    @Inject(method = "addVisibleMessage", at = @At("HEAD"))
    private void phasecore$beforeMessage(ChatHudLine message, CallbackInfo ci) {
        phasecore$newest = visibleMessages.isEmpty() ? null : visibleMessages.getFirst();
    }

    @Inject(method = "addVisibleMessage", at = @At("TAIL"))
    private void phasecore$afterMessage(ChatHudLine message, CallbackInfo ci) {
        if (!phasecore$refreshing) {
            int added = 0;
            while (added < 3 && added < visibleMessages.size() && visibleMessages.get(added) != phasecore$newest) {
                added++;
            }
            Features.smooth.messageAdded(added);
        }
        phasecore$newest = null;
    }

    /** A rebuild (new width, scale or language) adds every old line again; those must not slide. */
    @Inject(method = "refresh", at = @At("HEAD"))
    private void phasecore$refreshStart(CallbackInfo ci) {
        phasecore$refreshing = true;
    }

    @Inject(method = "refresh", at = @At("TAIL"))
    private void phasecore$refreshEnd(CallbackInfo ci) {
        phasecore$refreshing = false;
    }
}
