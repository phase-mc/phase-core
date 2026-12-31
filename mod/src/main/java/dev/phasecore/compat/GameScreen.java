package dev.phasecore.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
//? if >=1.21.6
/*import dev.phasecore.ui.core.Motion;*/
//? if >=1.21.9 {
/*import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
*///?}

/** A screen of the game with input as plain numbers: buttons and keys by their GLFW codes, the cursor in GUI pixels. */
public abstract class GameScreen extends Screen {
    //? if >=1.21.6
    /*private static double blurredAt = -1;*/

    protected GameScreen(Component title) {
        super(title);
    }

    protected abstract boolean press(double mouseX, double mouseY, int button);

    protected abstract boolean release(double mouseX, double mouseY, int button);

    protected abstract boolean drag(double mouseX, double mouseY, int button, double deltaX, double deltaY);

    /** The game's own answer to a key: Esc closes, Tab and the arrows move the focus. */
    protected boolean key(int keyCode, int scanCode, int modifiers) {
        //? if >=26.4 {
        /*return super.keyPressed(new KeyEvent(InputCodes.gameKey(keyCode), scanCode, InputCodes.gameModifiers(modifiers), false));
        *///?} else if >=26.1 {
        /*return super.keyPressed(new KeyEvent(InputCodes.gameKey(keyCode), scanCode, InputCodes.gameModifiers(modifiers)));
        *///?} else if >=1.21.9 {
        /*return super.keyPressed(new KeyEvent(keyCode, scanCode, modifiers));
        *///?} else {
        return super.keyPressed(keyCode, scanCode, modifiers);
        //?}
    }

    /** The options of the game, which come back here. */
    protected final Screen options(Minecraft client) {
        //? if >=26.1 && <26.3 {
        /*return new OptionsScreen(this, client.options, client.level != null);
        *///?} else {
        return new OptionsScreen(this, client.options);
        //?}
    }

    //? if <1.21 {
    /*@Override
    public final boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        return mouseScrolled(mouseX, mouseY, 0, amount);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return false;
    }
    *///?}

    protected boolean typed(char chr) {
        return false;
    }

    /** The game's blur of everything drawn so far, as strong as its menu blur option. */
    protected final void blurBehind(GuiGraphics context, float delta) {
        //? if >=26.1 {
        /*double now = Motion.millis();
        if (blurredAt != now) {
            blurredAt = now;
            context.nextStratum();
            extractBlurredBackground(context);
        }
        *///?} else if >=1.21.6 {
        /*// the game allows one blur in a frame
        double now = Motion.millis();
        if (blurredAt != now) {
            blurredAt = now;
            context.nextStratum();
            renderBlurredBackground(context);
        }
        *///?} else if >=1.21.4 {
        /*context.flush();
        renderBlurredBackground();
        *///?} else if >=1.21 {
        renderBlurredBackground(delta);
        //?} else {
        /*MenuBlur.draw(context, delta);
        *///?}
    }

    /** Draws the whole screen; the cursor is in GUI pixels, {@code delta} in ticks since the last frame. */
    protected abstract void frame(GuiGraphics context, int mouseX, int mouseY, float delta);

    //? if >=26.1 {
    /*@Override
    public final boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        return press(event.x(), event.y(), InputCodes.phaseButton(event.button()));
    }

    @Override
    public final boolean mouseReleased(MouseButtonEvent event) {
        return release(event.x(), event.y(), InputCodes.phaseButton(event.button()));
    }

    @Override
    public final boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        return drag(event.x(), event.y(), InputCodes.phaseButton(event.button()), deltaX, deltaY);
    }

    @Override
    public final boolean keyPressed(KeyEvent event) {
        return key(InputCodes.phaseKey(event.key()), Keys.place(event), InputCodes.phaseModifiers(event.modifiers()));
    }

    @Override
    public final boolean charTyped(CharacterEvent event) {
        return Character.isBmpCodePoint(event.codepoint()) && typed((char) event.codepoint()) || super.charTyped(event);
    }
    *///?} else if >=1.21.9 {
    /*@Override
    public final boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        return press(event.x(), event.y(), event.button());
    }

    @Override
    public final boolean mouseReleased(MouseButtonEvent event) {
        return release(event.x(), event.y(), event.button());
    }

    @Override
    public final boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        return drag(event.x(), event.y(), event.button(), deltaX, deltaY);
    }

    @Override
    public final boolean keyPressed(KeyEvent event) {
        return key(event.key(), event.scancode(), event.modifiers());
    }

    @Override
    public final boolean charTyped(CharacterEvent event) {
        return Character.isBmpCodePoint(event.codepoint()) && typed((char) event.codepoint()) || super.charTyped(event);
    }
    *///?} else {
    @Override
    public final boolean mouseClicked(double mouseX, double mouseY, int button) {
        return press(mouseX, mouseY, button);
    }

    @Override
    public final boolean mouseReleased(double mouseX, double mouseY, int button) {
        return release(mouseX, mouseY, button);
    }

    @Override
    public final boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        return drag(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public final boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return key(keyCode, scanCode, modifiers);
    }

    @Override
    public final boolean charTyped(char chr, int modifiers) {
        return typed(chr) || super.charTyped(chr, modifiers);
    }
    //?}

    //? if >=26.4 {
    /*@Override
    public final void extractBackground(GuiGraphics context) {
        // drawn in frame()
    }

    @Override
    public final void extractRenderState(GuiGraphics context) {
        frame(context, context.mouseX(), context.mouseY(), minecraft.getDeltaTracker().getRealtimeDeltaTicks());
    }
    *///?} else if >=26.1 {
    /*@Override
    public final void extractBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {
        // drawn in frame()
    }

    @Override
    public final void extractRenderState(GuiGraphics context, int mouseX, int mouseY, float delta) {
        frame(context, mouseX, mouseY, delta);
    }
    *///?} else {
    @Override
    //? if >=1.21 {
    public final void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {
    //?} else
    /*public final void renderBackground(GuiGraphics context) {*/
        // drawn in frame()
    }

    @Override
    public final void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        frame(context, mouseX, mouseY, delta);
    }
    //?}
}
