package dev.phasecore.config;

import dev.phasecore.combat.FriendList;
import dev.phasecore.hud.HudLook;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.ui.core.ThemeAccent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Serialized form of config/phase-core/config.json. */
public final class PhaseConfig {
    public static final int SCHEMA_VERSION = 10;

    public int schemaVersion = SCHEMA_VERSION;
    /** Sky theme of the Phase screens, see SkyTheme ids. */
    public String theme = "eclipse";
    /**
     * Accent theme, see ThemeAccent ids. Configs written before it have no such key and get the default; the
     * accent no longer follows the sky theme.
     */
    public String accent = "sun";
    /** Look of every HUD plate, see HudLook ids (schema 8; older files get the default). */
    public String hudLook = "plate";
    /** Fewer slides and zooms in the Phase screens. */
    public boolean reducedMotion = false;
    /** Set after the one-time unbind of vanilla Save Hotbar Activator on C so manual rebinds stay untouched. */
    public boolean zoomConflictCleared = false;
    /** Set after the one-time enable of Raw Input on first launch so manual choices stay untouched. */
    public boolean rawInputInitialized = false;
    /** Set after the one-time comfortable defaults (see StartDefaults) so later launches never overwrite them. */
    public boolean startDefaultsApplied = false;
    /** Phase Core UI scale multiplier (0 = auto following system DPI, or 0.75..1.5). */
    public float uiScale = 0f;
    /** Lobby blocks (schema 3). */
    public Lobby lobby = new Lobby();
    /** Pause screen look (schema 3). */
    public Pause pause = new Pause();
    /** Which vanilla screens Phase replaces (schema 3). */
    public Screens screens = new Screens();
    /** Category the Pult opens with: the one used last (see ModuleCategory ids; schema 7 replaces "moduleSpace"). */
    public String pultCategory = ModuleCategory.DEFAULT.id();
    public Map<String, ModuleState> modules = new LinkedHashMap<>();
    public Map<String, HudPosition> hud = new LinkedHashMap<>();
    /**
     * Presets the player saved up to schema 9. Read only for the move into {@code configs/} (schema 10); not written
     * once empty.
     */
    public List<PresetData> presets = new ArrayList<>();
    /**
     * Friends as kept here in schema 9. Read only for the move into friends.json (schema 10); not written once empty.
     */
    public List<FriendList.Entry> friends = new ArrayList<>();
    /** Id of the config loaded last from {@code configs/} or a built-in one, or "" for the player's own set (schema 10). */
    public String activeConfig = "";

    /** Replaces null collections and entries left by partial or hand-edited JSON. */
    public PhaseConfig sanitize() {
        schemaVersion = SCHEMA_VERSION;
        if (theme == null || theme.isBlank() || theme.length() > 32) {
            theme = "eclipse";
        }
        if (!ThemeAccent.known(accent)) {
            accent = ThemeAccent.DEFAULT.id;
        }
        if (!HudLook.known(hudLook)) {
            hudLook = HudLook.DEFAULT.id;
        }
        if (activeConfig == null || !activeConfig.isEmpty() && !activeConfig.matches("[a-z0-9-]{1,40}")) {
            activeConfig = "";
        }
        if (!ModuleCategory.known(pultCategory)) {
            pultCategory = ModuleCategory.DEFAULT.id();
        }
        if (!Float.isFinite(uiScale) || uiScale <= 0f) {
            uiScale = 0f;
        } else {
            uiScale = Math.max(0.75f, Math.min(1.5f, uiScale));
        }
        if (lobby == null) {
            lobby = new Lobby();
        }
        if (lobby.lastServer != null && (lobby.lastServer.isBlank() || lobby.lastServer.length() > 255)) {
            lobby.lastServer = null;
        }
        if (pause == null) {
            pause = new Pause();
        }
        if (screens == null) {
            screens = new Screens();
        }
        if (modules == null) {
            modules = new LinkedHashMap<>();
        }
        if (hud == null) {
            hud = new LinkedHashMap<>();
        }
        if (presets == null) {
            presets = new ArrayList<>();
        }
        modules.values().removeIf(Objects::isNull);
        modules.values().forEach(ModuleState::sanitize);
        hud.values().removeIf(Objects::isNull);
        hud.values().forEach(HudPosition::sanitize);
        presets.removeIf(Objects::isNull);
        FriendList clean = new FriendList();
        clean.load(friends);
        friends = clean.export();
        return this;
    }

    public static final class Lobby {
        /** The «Continue» card: the last world or server in one click. */
        public boolean quickPlay = true;
        /** The live status on the Phase LAN tile. */
        public boolean lanStatus = true;
        /** Address of the server joined last, so «Continue» can tell it from the newest world; null when none. */
        public String lastServer;
        /** When that server was joined, epoch ms. */
        public long lastServerAt;
    }

    public static final class Pause {
        /** Blur of the world behind the pause menu. */
        public boolean blur = true;
        /** 3D player at the side of the pause menu; unused since the pause became a sheet (0.4), kept for old files. */
        public boolean preview = true;
        /** The Phase LAN button. */
        public boolean lanButton = true;
    }

    public static final class Screens {
        /** Phase settings instead of the vanilla options screen. */
        public boolean settings = true;
        /** Phase pause menu instead of the vanilla one. */
        public boolean pause = true;
    }
}
