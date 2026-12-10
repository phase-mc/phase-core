package dev.phasecore.ui;

import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/**
 * Physical key labels in Latin regardless of the active OS keyboard layout (RU/EN), with compact
 * chevrons for arrows and short labels for the Keystrokes HUD widget.
 */
public final class KeyLabels {
    public static final String UNBOUND = "key.keyboard.unknown";
    private static final String KB_PREFIX = "key.keyboard.";

    private KeyLabels() {
    }

    /**
     * Returns a fixed Latin label for physical letter, digit, function and US-QWERTY symbol keys,
     * or {@code null} when the key should use its localized name (modifiers, Space, mouse buttons).
     */
    public static String latinForTranslationKey(String translationKey) {
        if (translationKey == null || translationKey.isEmpty() || UNBOUND.equals(translationKey)) {
            return null;
        }
        if (!translationKey.startsWith(KB_PREFIX)) {
            return null;
        }
        String rest = translationKey.substring(KB_PREFIX.length());
        if (rest.length() == 1) {
            char c = rest.charAt(0);
            if (c >= 'a' && c <= 'z') {
                return String.valueOf((char) (c - 'a' + 'A'));
            }
            if (c >= '0' && c <= '9') {
                return rest;
            }
        }
        if (rest.length() >= 2 && rest.length() <= 3 && rest.charAt(0) == 'f') {
            boolean digits = true;
            for (int i = 1; i < rest.length(); i++) {
                char d = rest.charAt(i);
                if (d < '0' || d > '9') {
                    digits = false;
                    break;
                }
            }
            if (digits) {
                return rest.toUpperCase(Locale.ROOT);
            }
        }
        if (rest.startsWith("keypad.") && rest.length() == 8) {
            char d = rest.charAt(7);
            if (d >= '0' && d <= '9') {
                return "KP " + d;
            }
        }
        return switch (rest) {
            case "grave.accent" -> "`";
            case "minus" -> "-";
            case "equal" -> "=";
            case "left.bracket" -> "[";
            case "right.bracket" -> "]";
            case "backslash" -> "\\";
            case "semicolon" -> ";";
            case "apostrophe" -> "'";
            case "comma" -> ",";
            case "period" -> ".";
            case "slash" -> "/";
            default -> null;
        };
    }

    /** Fixed Latin label for a GLFW key code, or {@code null} for non-character keys. */
    public static String latinForKeyCode(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) keyCode);
        }
        if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) keyCode);
        }
        if (keyCode >= GLFW.GLFW_KEY_F1 && keyCode <= GLFW.GLFW_KEY_F25) {
            return "F" + (keyCode - GLFW.GLFW_KEY_F1 + 1);
        }
        if (keyCode >= GLFW.GLFW_KEY_KP_0 && keyCode <= GLFW.GLFW_KEY_KP_9) {
            return "KP " + (keyCode - GLFW.GLFW_KEY_KP_0);
        }
        return switch (keyCode) {
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> "`";
            case GLFW.GLFW_KEY_MINUS -> "-";
            case GLFW.GLFW_KEY_EQUAL -> "=";
            case GLFW.GLFW_KEY_LEFT_BRACKET -> "[";
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> "]";
            case GLFW.GLFW_KEY_BACKSLASH -> "\\";
            case GLFW.GLFW_KEY_SEMICOLON -> ";";
            case GLFW.GLFW_KEY_APOSTROPHE -> "'";
            case GLFW.GLFW_KEY_COMMA -> ",";
            case GLFW.GLFW_KEY_PERIOD -> ".";
            case GLFW.GLFW_KEY_SLASH -> "/";
            default -> null;
        };
    }

    /** Draws side arrows as chevrons, the compact form used on key caps. */
    public static String sanitizeGlyphs(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.indexOf('\u2190') >= 0 || text.indexOf('\u2192') >= 0) {
            return text.replace('\u2190', '‹').replace('\u2192', '›');
        }
        return text;
    }

    /** Short 1-3 character label for the 18×18 Keystrokes HUD tiles, layout-independent. */
    public static String keystroke(String translationKey, String fallbackLocalized) {
        if (translationKey == null || translationKey.isEmpty() || UNBOUND.equals(translationKey)) {
            return "—";
        }
        String latin = latinForTranslationKey(translationKey);
        if (latin != null) {
            if (latin.startsWith("KP ") && latin.length() == 4) {
                return "KP" + latin.charAt(3);
            }
            return latin.length() > 3 ? latin.substring(0, 3) : latin;
        }
        return switch (translationKey) {
            case "key.keyboard.up" -> "↑";
            case "key.keyboard.down" -> "↓";
            case "key.keyboard.left" -> "‹";
            case "key.keyboard.right" -> "›";
            case "key.keyboard.left.shift", "key.keyboard.right.shift" -> "Shf";
            case "key.keyboard.left.control", "key.keyboard.right.control" -> "Ctl";
            case "key.keyboard.left.alt", "key.keyboard.right.alt" -> "Alt";
            case "key.keyboard.tab" -> "Tab";
            case "key.keyboard.caps.lock" -> "Cap";
            case "key.keyboard.space" -> "Spc";
            case "key.mouse.left" -> "LMB";
            case "key.mouse.right" -> "RMB";
            case "key.mouse.middle" -> "MMB";
            default -> {
                String clean = sanitizeGlyphs(fallbackLocalized);
                yield clean.isEmpty() ? "—" : (clean.length() > 3 ? clean.substring(0, 3) : clean);
            }
        };
    }

    public static String of(InputUtil.Key key) {
        if (key == null) {
            return "";
        }
        String latin = latinForTranslationKey(key.getTranslationKey());
        return latin != null ? latin : sanitizeGlyphs(key.getLocalizedText().getString());
    }

    public static String of(KeyBinding binding) {
        if (binding == null) {
            return "";
        }
        String latin = latinForTranslationKey(binding.getBoundKeyTranslationKey());
        return latin != null ? latin : sanitizeGlyphs(binding.getBoundKeyLocalizedText().getString());
    }

    public static String fromTranslationKey(String translationKey) {
        String latin = latinForTranslationKey(translationKey);
        if (latin != null) {
            return latin;
        }
        return of(InputUtil.fromTranslationKey(translationKey));
    }

    public static String fromKeyCode(int keyCode) {
        String latin = latinForKeyCode(keyCode);
        if (latin != null) {
            return latin;
        }
        return of(InputUtil.Type.KEYSYM.createFromCode(keyCode));
    }

    public static String keystroke(KeyBinding binding) {
        if (binding == null || binding.isUnbound()) {
            return "—";
        }
        return keystroke(binding.getBoundKeyTranslationKey(), binding.getBoundKeyLocalizedText().getString());
    }
}
