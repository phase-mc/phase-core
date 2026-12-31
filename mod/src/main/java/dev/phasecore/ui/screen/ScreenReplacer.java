package dev.phasecore.ui.screen;

import dev.phasecore.PhaseCoreClient;
import dev.phasecore.config.PhaseConfig;
import dev.phasecore.mixin.OptionsScreenAccessor;
import dev.phasecore.ui.settings.SettingsScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;

/**
 * Swaps vanilla screens for the Phase ones: title for the lobby, pause for the Phase pause menu and the
 * options for the Phase settings. Pause and settings can be switched back to vanilla in Phase Core › Screens.
 */
public final class ScreenReplacer {
    private static boolean vanillaOptionsOnce;
    private static boolean vanillaPauseOnce;

    private ScreenReplacer() {
    }

    /** The next vanilla options screen stays vanilla (the "more in Minecraft" link of the settings). */
    public static void allowVanillaOnce() {
        vanillaOptionsOnce = true;
    }

    /** The next vanilla pause menu stays vanilla (the «Minecraft menu» link of the pause sheet). */
    public static void allowVanillaPauseOnce() {
        vanillaPauseOnce = true;
    }

    private static PhaseConfig.Screens prefs() {
        PhaseCoreClient core = PhaseCoreClient.get();
        return core == null || core.config() == null ? new PhaseConfig.Screens() : core.config().data().screens;
    }

    private static boolean showsMenu(PauseScreen screen) {
        //? if >=1.21 {
        return screen.showsPauseMenu();
        //?} else {
        /*return !screen.getTitle().equals(net.minecraft.network.chat.Component.translatable("menu.paused"));
        *///?}
    }

    public static Screen replace(Screen screen) {
        if (screen == null) {
            return null;
        }
        if (screen.getClass() == TitleScreen.class) {
            return new LobbyScreen();
        }
        // F3+Esc opens the pause screen without a menu; keep vanilla behaviour there.
        if (screen.getClass() == PauseScreen.class && showsMenu((PauseScreen) screen) && prefs().pause) {
            if (vanillaPauseOnce) {
                vanillaPauseOnce = false;
                return screen;
            }
            return new dev.phasecore.ui.screen.PauseScreen();
        }
        if (screen.getClass() == OptionsScreen.class) {
            if (vanillaOptionsOnce) {
                vanillaOptionsOnce = false;
                return screen;
            }
            if (prefs().settings) {
                return new SettingsScreen(((OptionsScreenAccessor) screen).phasecore$parent());
            }
        }
        return screen;
    }
}
