package dev.phasecore.compat;

//? if >=26.3 {
/*import com.mojang.blaze3d.platform.InputConstants;

import java.util.Arrays;
*///?}

//? if >=26.3 {
/*/^*
 * The input numbers of this Minecraft (places on the keyboard as SDL counts them) and those Phase Core uses inside (GLFW).
 * A key without a GLFW number gets one past the last of them, so it can still be bound in the controls of the game.
 ^/
public final class InputCodes {
    private static final int OTHER = 1000;
    private static final int[] TO_GAME = new int[349];
    private static final int[] TO_PHASE = new int[512];

    static {
        Arrays.fill(TO_PHASE, -1);
        for (int i = 0; i < 26; i++) {
            pair('A' + i, InputConstants.KEY_A + i);
        }
        for (int i = 1; i <= 9; i++) {
            pair('0' + i, InputConstants.KEY_1 + i - 1);
            pair(320 + i, InputConstants.KEY_NUMPAD1 + i - 1);
        }
        pair('0', InputConstants.KEY_0);
        pair(320, InputConstants.KEY_NUMPAD0);
        for (int i = 0; i < 12; i++) {
            pair(290 + i, InputConstants.KEY_F1 + i);
            pair(302 + i, InputConstants.KEY_F13 + i);
        }
        pair(32, InputConstants.KEY_SPACE);
        pair(39, InputConstants.KEY_APOSTROPHE);
        pair(44, InputConstants.KEY_COMMA);
        pair(45, InputConstants.KEY_MINUS);
        pair(46, InputConstants.KEY_PERIOD);
        pair(47, InputConstants.KEY_SLASH);
        pair(59, InputConstants.KEY_SEMICOLON);
        pair(61, InputConstants.KEY_EQUALS);
        pair(91, InputConstants.KEY_LBRACKET);
        pair(92, InputConstants.KEY_BACKSLASH);
        pair(93, InputConstants.KEY_RBRACKET);
        pair(96, InputConstants.KEY_GRAVE);
        pair(161, 100); // the key beside the left Shift of European keyboards
        pair(162, 50);
        pair(256, InputConstants.KEY_ESCAPE);
        pair(257, InputConstants.KEY_RETURN);
        pair(258, InputConstants.KEY_TAB);
        pair(259, InputConstants.KEY_BACKSPACE);
        pair(260, InputConstants.KEY_INSERT);
        pair(261, InputConstants.KEY_DELETE);
        pair(262, InputConstants.KEY_RIGHT);
        pair(263, InputConstants.KEY_LEFT);
        pair(264, InputConstants.KEY_DOWN);
        pair(265, InputConstants.KEY_UP);
        pair(266, InputConstants.KEY_PAGEUP);
        pair(267, InputConstants.KEY_PAGEDOWN);
        pair(268, InputConstants.KEY_HOME);
        pair(269, InputConstants.KEY_END);
        pair(280, InputConstants.KEY_CAPSLOCK);
        pair(281, InputConstants.KEY_SCROLLLOCK);
        pair(282, InputConstants.KEY_NUMLOCK);
        pair(283, InputConstants.KEY_PRINTSCREEN);
        pair(284, InputConstants.KEY_PAUSE);
        pair(330, 99);
        pair(331, 84);
        pair(332, InputConstants.KEY_MULTIPLY);
        pair(333, 86);
        pair(334, InputConstants.KEY_ADD);
        pair(335, InputConstants.KEY_NUMPADENTER);
        pair(336, InputConstants.KEY_NUMPADEQUALS);
        pair(340, InputConstants.KEY_LSHIFT);
        pair(341, InputConstants.KEY_LCONTROL);
        pair(342, InputConstants.KEY_LALT);
        pair(343, InputConstants.KEY_LGUI);
        pair(344, InputConstants.KEY_RSHIFT);
        pair(345, InputConstants.KEY_RCONTROL);
        pair(346, InputConstants.KEY_RALT);
        pair(347, InputConstants.KEY_RGUI);
        pair(348, 101);
    }

    private InputCodes() {
    }

    private static void pair(int phase, int game) {
        TO_GAME[phase] = game;
        TO_PHASE[game] = phase;
    }

    /^* The key of the game, 0 (none) for a number no keyboard key has. ^/
    public static int gameKey(int key) {
        if (key >= OTHER) {
            return key - OTHER;
        }
        return key >= 0 && key < TO_GAME.length ? TO_GAME[key] : 0;
    }

    public static int phaseKey(int key) {
        if (key <= 0) {
            return Keys.NONE;
        }
        int phase = key < TO_PHASE.length ? TO_PHASE[key] : -1;
        return phase >= 0 ? phase : OTHER + key;
    }

    /^* Here the buttons count from one and the middle one comes before the right one. ^/
    public static int gameButton(int button) {
        return switch (button) {
            case 1 -> InputConstants.MOUSE_BUTTON_RIGHT;
            case 2 -> InputConstants.MOUSE_BUTTON_MIDDLE;
            default -> button + 1;
        };
    }

    public static int phaseButton(int button) {
        return switch (button) {
            case InputConstants.MOUSE_BUTTON_RIGHT -> 1;
            case InputConstants.MOUSE_BUTTON_MIDDLE -> 2;
            default -> button - 1;
        };
    }

    /^* Shift, Ctrl, Alt and Win; the game has a bit for each side of the keyboard. ^/
    public static int gameModifiers(int modifiers) {
        return ((modifiers & 1) != 0 ? InputConstants.MOD_SHIFT : 0) | ((modifiers & 2) != 0 ? InputConstants.MOD_CONTROL : 0)
                | ((modifiers & 4) != 0 ? InputConstants.MOD_ALT : 0) | ((modifiers & 8) != 0 ? InputConstants.MOD_SUPER : 0);
    }

    public static int phaseModifiers(int modifiers) {
        return ((modifiers & InputConstants.MOD_SHIFT) != 0 ? 1 : 0) | ((modifiers & InputConstants.MOD_CONTROL) != 0 ? 2 : 0)
                | ((modifiers & InputConstants.MOD_ALT) != 0 ? 4 : 0) | ((modifiers & InputConstants.MOD_SUPER) != 0 ? 8 : 0);
    }
}
*///?} else {
/** The input numbers of this Minecraft are the ones Phase Core uses inside (GLFW); since 26.3 they differ. */
public final class InputCodes {
    private InputCodes() {
    }

    public static int gameKey(int key) {
        return key;
    }

    public static int phaseKey(int key) {
        return key;
    }

    public static int gameButton(int button) {
        return button;
    }

    public static int phaseButton(int button) {
        return button;
    }

    public static int gameModifiers(int modifiers) {
        return modifiers;
    }

    public static int phaseModifiers(int modifiers) {
        return modifiers;
    }
}
//?}
