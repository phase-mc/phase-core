package dev.phasecore.compat;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
//? if >=1.21.9 {
/*import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.ResourceLocation;
*///?}

import java.util.HashMap;
import java.util.Map;

/**
 * Keys of the keyboard. Inside the mod a key is its GLFW code; in files it is written by the name the game itself uses in
 * options.txt, because the codes are not the same in every Minecraft version. Files of earlier Phase Core versions hold the
 * code itself and are still read.
 */
public final class Keys {
    public static final int NONE = -1;
    private static final int LAST = 348; // GLFW_KEY_LAST
    private static final String PREFIX = "key.keyboard.";

    /** The Phase group of the controls. */
    //? if >=1.21.9 {
    /*private static final KeyMapping.Category PHASE = KeyMapping.Category.register(ResourceLocation.fromNamespaceAndPath("phase-core", "main"));
    *///?} else {
    private static final String PHASE = "key.categories.phase-core";
    //?}

    private static final Map<Integer, String> NAMES = new HashMap<>();
    private static final Map<String, Integer> CODES = new HashMap<>();

    static {
        for (char c = '0'; c <= '9'; c++) {
            put(c, String.valueOf(c));
        }
        for (char c = 'A'; c <= 'Z'; c++) {
            put(c, String.valueOf(Character.toLowerCase(c)));
        }
        String[] punctuation = {"space", "apostrophe", "comma", "minus", "period", "slash", "semicolon", "equal", "left.bracket", "backslash",
                "right.bracket", "grave.accent"};
        int[] punctuationCodes = {32, 39, 44, 45, 46, 47, 59, 61, 91, 92, 93, 96};
        for (int i = 0; i < punctuation.length; i++) {
            put(punctuationCodes[i], punctuation[i]);
        }
        put(161, "world.1");
        put(162, "world.2");
        range(256, "escape", "enter", "tab", "backspace", "insert", "delete", "right", "left", "down", "up", "page.up", "page.down",
                "home", "end");
        range(280, "caps.lock", "scroll.lock", "num.lock", "print.screen", "pause");
        for (int i = 1; i <= 25; i++) {
            put(289 + i, "f" + i);
        }
        for (int i = 0; i <= 9; i++) {
            put(320 + i, "keypad." + i);
        }
        range(330, "keypad.decimal", "keypad.divide", "keypad.multiply", "keypad.subtract", "keypad.add", "keypad.enter", "keypad.equal");
        range(340, "left.shift", "left.control", "left.alt", "left.win", "right.shift", "right.control", "right.alt", "right.win", "menu");
    }

    private Keys() {
    }

    private static void put(int code, String name) {
        NAMES.put(code, PREFIX + name);
        CODES.put(PREFIX + name, code);
    }

    private static void range(int first, String... names) {
        for (int i = 0; i < names.length; i++) {
            put(first + i, names[i]);
        }
    }

    /** The code if a keyboard has such a key, else {@link #NONE}. */
    public static int valid(int code) {
        return code >= 32 && code <= LAST ? code : NONE;
    }

    /** Name of a key in files, for example {@code key.keyboard.right.shift}; {@code key.keyboard.unknown} for none. */
    public static String name(int code) {
        if (valid(code) == NONE) {
            return PREFIX + "unknown";
        }
        String name = NAMES.get(code);
        return name != null ? name : PREFIX + code;
    }

    /** The key of a name; {@link #NONE} for a name no keyboard key has. */
    public static int code(String name) {
        Integer code = CODES.get(name);
        if (code != null) {
            return code;
        }
        if (name != null && name.startsWith(PREFIX)) {
            try {
                return valid(Integer.parseInt(name.substring(PREFIX.length())));
            } catch (NumberFormatException e) {
                return NONE;
            }
        }
        return NONE;
    }

    // ---- the game's own bindings ----------------------------------------------------------------

    public static boolean matches(KeyMapping binding, int keyCode, int scanCode) {
        //? if >=26.4 {
        /*return binding.matches(new KeyEvent(InputCodes.gameKey(keyCode), scanCode, 0, false));
        *///?} else if >=26.1 {
        /*return binding.matches(new KeyEvent(InputCodes.gameKey(keyCode), scanCode, 0));
        *///?} else if >=1.21.9 {
        /*return binding.matches(new KeyEvent(keyCode, scanCode, 0));
        *///?} else {
        return binding.matches(keyCode, scanCode);
        //?}
    }

    /** The code of a key the game speaks of. */
    public static int fromGame(int key) {
        //? if >=26.1 {
        /*return InputCodes.phaseKey(key);
        *///?} else {
        return key;
        //?}
    }

    //? if >=26.3 {
    /*/^* The place of the key on the keyboard. ^/
    public static int place(KeyEvent event) {
        return event.keycode();
    }
    *///?} else if >=1.21.9 {
    /*/^* The place of the key on the keyboard. ^/
    public static int place(KeyEvent event) {
        return event.scancode();
    }
    *///?}

    /** Shift, Ctrl, Alt and Win of a game event as the GLFW bits. */
    public static int modifiersFromGame(int modifiers) {
        //? if >=26.1 {
        /*return InputCodes.phaseModifiers(modifiers);
        *///?} else {
        return modifiers;
        //?}
    }

    /** The button the game speaks of: 0 left, 1 right, 2 middle. */
    public static int buttonFromGame(int button) {
        //? if >=26.1 {
        /*return InputCodes.phaseButton(button);
        *///?} else {
        return button;
        //?}
    }

    /** The game's own key for a code. */
    public static InputConstants.Key key(int keyCode) {
        //? if >=26.3 {
        /*return InputConstants.Type.KEYBOARD.getOrCreate(InputCodes.gameKey(keyCode));
        *///?} else {
        return InputConstants.Type.KEYSYM.getOrCreate(keyCode);
        //?}
    }

    /** The game's own key for a mouse button: 0 left, 1 right, 2 middle. */
    public static InputConstants.Key mouse(int button) {
        //? if >=26.1 {
        /*return InputConstants.Type.MOUSE.getOrCreate(InputCodes.gameButton(button));
        *///?} else {
        return InputConstants.Type.MOUSE.getOrCreate(button);
        //?}
    }

    /** The key a press belongs to, by its code or, without one, by its place on the keyboard. */
    public static InputConstants.Key pressed(int keyCode, int scanCode) {
        //? if >=26.1 {
        /*return key(keyCode);
        *///?} else if >=1.21.9 {
        /*return InputConstants.getKey(new KeyEvent(keyCode, scanCode, 0));
        *///?} else {
        return InputConstants.getKey(keyCode, scanCode);
        //?}
    }

    public static void bind(KeyMapping binding, InputConstants.Key key) {
        //? if >=1.21.4 {
        /*binding.setKey(key);
        Minecraft.getInstance().options.save();
        *///?} else {
        Minecraft.getInstance().options.setKey(binding, key);
        //?}
    }

    /** Whether a key is held now, also while a screen is open. */
    public static boolean down(int keyCode) {
        //? if >=26.3 {
        /*return InputConstants.isKeyDown(InputCodes.gameKey(keyCode));
        *///?} else if >=1.21.9 {
        /*return InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), keyCode);
        *///?} else {
        return InputConstants.isKeyDown(GameCompat.window(Minecraft.getInstance().getWindow()), keyCode);
        //?}
    }

    /** Mouse movement straight from the device; null where the game always takes it so and has no option. */
    public static OptionInstance<Boolean> rawMouse(Options o) {
        //? if >=26.1 {
        /*return null;
        *///?} else {
        return InputConstants.isRawMouseInputSupported() ? o.rawMouseInput() : null;
        //?}
    }

    public static OptionInstance<Boolean> invertMouse(Options o) {
        //? if >=1.21.9 {
        /*return o.invertMouseY();
        *///?} else {
        return o.invertYMouse();
        //?}
    }

    /** Translation key of the group a binding is listed under. */
    public static String category(KeyMapping binding) {
        //? if >=1.21.9 {
        /*return binding.getCategory().id().toLanguageKey("key.category");
        *///?} else {
        return binding.getCategory();
        //?}
    }

    /**
     * Whether a binding answers to its key alone during play. The game's F3 combinations and the keys of the spectator mode
     * share letters with ordinary bindings and never get in their way.
     */
    public static boolean ordinary(KeyMapping binding) {
        //? if >=1.21.11 {
        /*return binding.getCategory() != KeyMapping.Category.DEBUG && binding.getCategory() != KeyMapping.Category.SPECTATOR;
        *///?} else if >=1.21.9 {
        /*return binding.getCategory() != KeyMapping.Category.SPECTATOR;
        *///?} else {
        return true;
        //?}
    }

    /** A binding in the Phase group of the controls. */
    public static KeyMapping create(String id, int keyCode) {
        //? if >=26.1 {
        /*return new KeyMapping(id, InputCodes.gameKey(keyCode), PHASE);
        *///?} else {
        return new KeyMapping(id, InputConstants.Type.KEYSYM, keyCode, PHASE);
        //?}
    }
}
