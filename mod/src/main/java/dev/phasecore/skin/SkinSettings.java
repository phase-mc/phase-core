package dev.phasecore.skin;

import java.util.List;

/**
 * Skin selection in config/phase-core/skin.json. Written by the launcher before each start and by the
 * in-game wardrobe; field names follow docs/contract.md.
 */
public final class SkinSettings {
    public static final String MODE_MOJANG = "mojang";
    public static final String MODE_FILE = "file";
    /** No mascot; also what any unknown value means. */
    public static final String NO_MASCOT = "none";
    /** Mascots of the contract (v0.4), in the order of the wardrobe. */
    public static final List<String> MASCOTS = List.of(NO_MASCOT, "sputnik", "ember", "ice");

    public String mode = MODE_FILE;
    public String nick = "";
    public String filePath = "";
    public boolean slim;
    public String cachedTexturePath = "";
    public String capePath = "";
    public String mascot = NO_MASCOT;

    public SkinSettings copy() {
        SkinSettings c = new SkinSettings();
        c.mode = mode;
        c.nick = nick;
        c.filePath = filePath;
        c.slim = slim;
        c.cachedTexturePath = cachedTexturePath;
        c.capePath = capePath;
        c.mascot = mascot;
        return c;
    }

    /** Replaces nulls left by partial JSON. */
    public SkinSettings sanitize() {
        if (!MODE_MOJANG.equals(mode)) {
            mode = MODE_FILE;
        }
        nick = nick == null ? "" : nick;
        filePath = filePath == null ? "" : filePath;
        cachedTexturePath = cachedTexturePath == null ? "" : cachedTexturePath;
        capePath = capePath == null ? "" : capePath;
        mascot = knownMascot(mascot) ? mascot : NO_MASCOT;
        return this;
    }

    public static boolean knownMascot(String id) {
        return id != null && MASCOTS.contains(id);
    }

    public boolean hasSkin() {
        return !cachedTexturePath.isBlank();
    }

    public boolean hasCape() {
        return !capePath.isBlank();
    }
}
