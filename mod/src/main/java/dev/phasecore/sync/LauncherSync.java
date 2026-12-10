package dev.phasecore.sync;

/** Contents of config/phase-core/launcher-sync.json, written by the launcher before each start. */
public final class LauncherSync {
    public static final String RU = "ru";
    public static final String EN = "en";

    public final int schema;
    /** "ru" or "en"; null when the file has none or an unknown value. */
    public final String language;
    public final String profileId;
    public final String profileName;
    public final String fpsPreset;
    public final String launcherVersion;
    /** Accent theme id (v0.4); null when the launcher is older and wrote none, or wrote an unknown one. */
    public final String accent;

    public LauncherSync(int schema, String language, String profileId, String profileName, String fpsPreset,
                        String launcherVersion) {
        this(schema, language, profileId, profileName, fpsPreset, launcherVersion, null);
    }

    public LauncherSync(int schema, String language, String profileId, String profileName, String fpsPreset,
                        String launcherVersion, String accent) {
        this.schema = schema;
        this.language = language;
        this.profileId = profileId;
        this.profileName = profileName;
        this.fpsPreset = fpsPreset;
        this.launcherVersion = launcherVersion;
        this.accent = accent;
    }

    /** Minecraft language code for a sync language: "ru" becomes "ru_ru", anything else "en_us". */
    public static String gameLanguage(String syncLanguage) {
        return RU.equals(syncLanguage) ? "ru_ru" : "en_us";
    }

    /** Sync language for a Minecraft code, or null for languages the launcher does not offer. */
    public static String syncLanguage(String gameLanguage) {
        if (gameLanguage == null) {
            return null;
        }
        String code = gameLanguage.toLowerCase(java.util.Locale.ROOT);
        if (code.equals("ru_ru")) {
            return RU;
        }
        if (code.startsWith("en_")) {
            return EN;
        }
        return null;
    }

    /** Whether the game language already matches the sync language. */
    public static boolean matches(String syncLanguage, String gameLanguage) {
        return syncLanguage != null && syncLanguage.equals(syncLanguage(gameLanguage));
    }
}
