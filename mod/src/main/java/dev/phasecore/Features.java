package dev.phasecore;

import dev.phasecore.module.Module;
import dev.phasecore.module.impl.ContainerPreviewModule;
import dev.phasecore.module.impl.FriendsModule;
import dev.phasecore.module.impl.HitSounds;
import dev.phasecore.module.impl.FreelookModule;
import dev.phasecore.module.impl.HitColorModule;
import dev.phasecore.module.impl.HitboxModule;
import dev.phasecore.module.impl.LockSlotModule;
import dev.phasecore.module.impl.SaturationModule;
import dev.phasecore.module.impl.ChatModule;
import dev.phasecore.module.impl.ChestMemoryModule;
import dev.phasecore.module.impl.ClipsModule;
import dev.phasecore.module.impl.ScreenshotsModule;
import dev.phasecore.module.impl.SimpleModules;
import dev.phasecore.module.impl.SoundsModule;
import dev.phasecore.module.impl.SearchModule;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.module.impl.ToggleSprintModule;
import dev.phasecore.module.impl.WaypointsModule;
import dev.phasecore.module.impl.ZoomModule;
import dev.phasecore.visual.Ambient;
import dev.phasecore.visual.BlockOverlay;
import dev.phasecore.visual.ChinaHat;
import dev.phasecore.visual.Crosshair;
import dev.phasecore.visual.FogLight;
import dev.phasecore.visual.GlassHud;
import dev.phasecore.visual.HitEffects;
import dev.phasecore.visual.HitParticles;
import dev.phasecore.visual.JumpCircles;
import dev.phasecore.visual.Mascot;
import dev.phasecore.visual.MotionBlur;
import dev.phasecore.visual.Nametags;
import dev.phasecore.visual.PhaseIsland;
import dev.phasecore.visual.SmoothUi;
import dev.phasecore.visual.TargetHud;
import dev.phasecore.visual.TargetRender;
import dev.phasecore.visual.TotemPops;
import dev.phasecore.visual.Trails;
import dev.phasecore.visual.ViewModel;

/** Direct references to the modules that mixins read every frame. */
public final class Features {
    public static ZoomModule zoom;
    public static FreelookModule freelook;
    public static ToggleSprintModule sprint;
    public static SimpleModules.Fullbright fullbright;
    public static SimpleModules.Atmosphere atmosphere;
    public static HitColorModule hitColor;
    public static SimpleModules.QuietBackground quiet;
    public static SimpleModules.CleanView cleanView;
    public static SimpleModules.FastScreens fastScreens;
    public static HitboxModule hitboxes;
    public static SaturationModule saturation;
    public static LockSlotModule lockSlot;
    public static SearchModule search;
    public static ChatModule chat;
    public static StreamerModule streamer;
    public static SoundsModule sounds;
    public static ContainerPreviewModule containers;
    public static ScreenshotsModule screenshots;
    public static ClipsModule clips;
    public static Crosshair crosshair;
    public static TargetHud targetHud;
    public static HitEffects hitEffects;
    public static TargetRender targetRender;
    public static HitParticles hitParticles;
    public static HitSounds hitSounds;
    public static FriendsModule friends;
    public static TotemPops totem;
    public static ViewModel viewModel;
    public static BlockOverlay blockOverlay;
    public static Nametags nametags;
    public static PhaseIsland island;
    public static GlassHud glass;
    public static SmoothUi smooth;
    public static ChinaHat chinaHat;
    public static Trails trails;
    public static JumpCircles jumpCircles;
    public static Mascot mascot;
    public static FogLight fogLight;
    public static MotionBlur motionBlur;
    public static Ambient ambient;
    public static WaypointsModule waypoints;
    public static ChestMemoryModule chests;

    /** Set while the fire overlay is drawn shifted down, so the tail injection pops the matrix. */
    public static boolean fireShifted;

    private Features() {
    }

    /** Whether a module works now (on, and not blocked by the server). */
    public static boolean on(Module module) {
        return module != null && module.isActive();
    }
}
