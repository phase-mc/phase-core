package dev.phasecore.module;

import java.util.List;
import java.util.stream.Stream;

/** Stable module ids, used as keys in config.json, presets and translations. */
public final class ModuleIds {
    public static final String FPS = "fps";
    public static final String CPS = "cps";
    public static final String KEYSTROKES = "keystrokes";
    public static final String COORDINATES = "coordinates";
    public static final String PING = "ping";
    public static final String ARMOR = "armor_hud";
    public static final String POTIONS = "potion_hud";
    public static final String TOGGLE_SPRINT = "toggle_sprint";
    public static final String ZOOM = "zoom";
    public static final String FULLBRIGHT = "fullbright";
    public static final String FREELOOK = "freelook";
    public static final String QUIET_BACKGROUND = "quiet_background";
    public static final String FAST_SCREENS = "fast_screens";
    public static final String HITBOX = "hitbox";
    public static final String COOLDOWNS = "cooldowns";
    public static final String ITEM_COUNTER = "item_counter";
    public static final String SATURATION = "saturation";
    public static final String LOCK_SLOT = "lock_slot";
    public static final String STREAMER = "streamer_mode";
    public static final String SOUNDS = "sounds";
    public static final String CONTAINER_PREVIEW = "container_preview";
    public static final String SCREENSHOTS = "screenshots";
    public static final String SEARCH = "search";
    /** The last seconds of the game as a video. */
    public static final String CLIPS = "clips";
    /** Sprint status on the HUD; its widget has the same id. */
    public static final String SPRINT_STATUS = "sprint_status";

    /** The chat: time of a message, repeats in one line, a longer history. */
    public static final String CHAT = "chat";
    public static final String CLOCK = "clock";
    public static final String SPEED = "speed";
    public static final String COMBO = "combo";
    public static final String REACH = "reach";

    public static final String CROSSHAIR = "crosshair";
    public static final String TARGET_HUD = "target_hud";
    public static final String HIT_EFFECTS = "hit_effects";
    public static final String HIT_COLOR = "hit_color";
    public static final String TARGET_RENDER = "target_render";
    public static final String HIT_PARTICLES = "hit_particles";
    public static final String HIT_SOUNDS = "hit_sounds";
    public static final String FRIENDS = "friends";
    public static final String TOTEM = "totem";
    public static final String VIEW_MODEL = "view_model";
    public static final String CLEAN_VIEW = "clean_view";
    public static final String BLOCK_OVERLAY = "block_overlay";
    /** Atmosphere: time of day and weather; the id is older than the name. */
    public static final String TIME_CHANGER = "time_changer";
    public static final String NAMETAGS = "nametags";
    public static final String PHASE_ISLAND = "phase_island";
    public static final String GLASS_HUD = "glass_hud";
    public static final String SMOOTH_UI = "smooth_ui";
    public static final String CHINA_HAT = "china_hat";
    public static final String TRAILS = "trails";
    public static final String JUMP_CIRCLES = "jump_circles";
    /** The mascot by the shoulder; its choice lives in skin.json, shared with the launcher. */
    public static final String MASCOT = "mascot";
    public static final String FOG_LIGHT = "fog_light";
    public static final String AMBIENT = "ambient";
    public static final String WAYPOINTS = "waypoints";
    /** What lay in the chests the player opened. */
    public static final String CHEST_MEMORY = "chest_memory";
    public static final String MOTION_BLUR = "motion_blur";

    /** Modules that presets switch: widgets and helpers. */
    public static final List<String> MODS = List.of(
            ZOOM, FREELOOK, FULLBRIGHT, HITBOX,
            CPS, KEYSTROKES, ARMOR, POTIONS, COOLDOWNS, ITEM_COUNTER,
            FPS, PING, COORDINATES, SATURATION, SPRINT_STATUS, CLOCK, SPEED, COMBO, REACH, CHAT,
            TOGGLE_SPRINT, LOCK_SLOT, CONTAINER_PREVIEW, SEARCH, SCREENSHOTS, SOUNDS, STREAMER,
            QUIET_BACKGROUND, FAST_SCREENS);

    /** Modules of the look: styles switch exactly these, presets never touch them. */
    public static final List<String> VISUALS = List.of(
            CROSSHAIR, TARGET_HUD, TARGET_RENDER, HIT_EFFECTS, HIT_PARTICLES, HIT_COLOR, TOTEM,
            VIEW_MODEL, CLEAN_VIEW, CHINA_HAT, TRAILS, JUMP_CIRCLES,
            BLOCK_OVERLAY, TIME_CHANGER, FOG_LIGHT, AMBIENT, NAMETAGS,
            PHASE_ISLAND, GLASS_HUD, SMOOTH_UI);

    /**
     * Modules only the player's own hand switches: neither presets nor styles touch them (what is heard, the list of
     * friends, the mascot chosen in the wardrobe, the marked places and remembered chests, the recording of the screen, and motion blur, which tires some eyes).
     */
    public static final List<String> PERSONAL = List.of(HIT_SOUNDS, FRIENDS, MASCOT, WAYPOINTS, CHEST_MEMORY, CLIPS, MOTION_BLUR);

    public static final List<String> ALL = Stream.of(MODS, VISUALS, PERSONAL).flatMap(List::stream).toList();

    private ModuleIds() {
    }
}
