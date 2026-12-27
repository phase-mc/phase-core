package dev.phasecore.compat;

/** Parts of the compatibility layer that take the place of something the game itself does in another version. */
public final class GameParts {
    private GameParts() {
    }

    /** Once, at the start of the client. */
    public static void register() {
        //? if >=1.21.11 {
        /*PlayerFigure.register();
        EntityFrames.register();
        *///?}
    }
}
