package dev.phasecore;

import dev.phasecore.combat.CombatEvents;
import dev.phasecore.combat.FriendsSync;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GameParts;
import dev.phasecore.config.ConfigLibrary;
import dev.phasecore.config.ConfigManager;
import dev.phasecore.config.PresetMigration;
import dev.phasecore.hud.HudLook;
import dev.phasecore.hud.HudManager;
import dev.phasecore.hud.Notices;
import dev.phasecore.lan.FriendInvite;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleManager;
import dev.phasecore.module.impl.ContainerPreviewModule;
import dev.phasecore.module.impl.FreelookModule;
import dev.phasecore.module.impl.FriendsModule;
import dev.phasecore.module.impl.HitSounds;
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
import dev.phasecore.module.impl.hud.ArmorModule;
import dev.phasecore.module.impl.hud.ClockModule;
import dev.phasecore.module.impl.hud.ComboModule;
import dev.phasecore.module.impl.hud.CooldownsModule;
import dev.phasecore.module.impl.hud.CoordinatesModule;
import dev.phasecore.module.impl.hud.CpsModule;
import dev.phasecore.module.impl.hud.FpsModule;
import dev.phasecore.module.impl.hud.ItemCounterModule;
import dev.phasecore.module.impl.hud.KeystrokesModule;
import dev.phasecore.module.impl.hud.PingModule;
import dev.phasecore.module.impl.hud.PotionModule;
import dev.phasecore.module.impl.hud.ReachModule;
import dev.phasecore.module.impl.hud.SpeedModule;
import dev.phasecore.module.impl.hud.SprintStatusModule;
import dev.phasecore.policy.BlockReason;
import dev.phasecore.policy.ServerGuard;
import dev.phasecore.skin.LocalSkin;
import dev.phasecore.sync.LanguageSync;
import dev.phasecore.sync.LauncherSync;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.ModulesScreen;
import dev.phasecore.ui.screen.QuickPlay;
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
import dev.phasecore.visual.MoonParticles;
import dev.phasecore.visual.Nametags;
import dev.phasecore.visual.PhaseIsland;
import dev.phasecore.visual.SmoothUi;
import dev.phasecore.visual.TargetHud;
import dev.phasecore.visual.TargetRender;
import dev.phasecore.visual.TotemPops;
import dev.phasecore.visual.Trails;
import dev.phasecore.visual.ViewModel;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.InteractionResult;

import java.nio.file.Path;

public final class PhaseCoreClient implements ClientModInitializer {
    public static final String MOD_ID = "phase-core";

    private static PhaseCoreClient instance;

    private Path configDir;
    private ModuleManager modules;
    private ConfigManager config;
    private ConfigLibrary library;
    private FriendsSync friends;
    private HudManager hud;
    private ServerGuard guard;

    public static PhaseCoreClient get() {
        return instance;
    }

    public static String version() {
        return FabricLoader.getInstance().getModContainer(MOD_ID)
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("");
    }

    @Override
    public void onInitializeClient() {
        instance = this;
        Path gameDir = FabricLoader.getInstance().getGameDir();
        configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        PhaseKeys.register();
        GameParts.register();

        modules = new ModuleManager();
        hud = new HudManager(modules);
        // registration order is the order of the tiles in each category of the Pult
        // Combat
        Features.targetHud = modules.register(new TargetHud());
        Features.targetRender = modules.register(new TargetRender());
        Features.hitEffects = modules.register(new HitEffects());
        Features.hitParticles = modules.register(new HitParticles());
        Features.hitSounds = modules.register(new HitSounds());
        Features.hitColor = modules.register(new HitColorModule());
        Features.hitboxes = modules.register(new HitboxModule());
        Features.friends = modules.register(new FriendsModule());
        Features.totem = modules.register(new TotemPops());
        modules.register(new CooldownsModule());
        modules.register(new ComboModule());
        modules.register(new ReachModule());
        // Character
        Features.viewModel = modules.register(new ViewModel());
        Features.cleanView = modules.register(new SimpleModules.CleanView());
        Features.chinaHat = modules.register(new ChinaHat());
        Features.trails = modules.register(new Trails());
        Features.jumpCircles = modules.register(new JumpCircles());
        Features.mascot = modules.register(new Mascot());
        // World
        Features.atmosphere = modules.register(new SimpleModules.Atmosphere());
        Features.fullbright = modules.register(new SimpleModules.Fullbright());
        Features.fogLight = modules.register(new FogLight());
        Features.ambient = modules.register(new Ambient());
        Features.motionBlur = modules.register(new MotionBlur());
        Features.blockOverlay = modules.register(new BlockOverlay());
        Features.nametags = modules.register(new Nametags());
        Features.waypoints = modules.register(new WaypointsModule(PhaseKeys.waypoint, configDir.resolve("waypoints.json")));
        // Interface
        modules.register(new FpsModule(hud));
        modules.register(new CpsModule(hud));
        modules.register(new KeystrokesModule(hud));
        modules.register(new CoordinatesModule());
        modules.register(new PingModule());
        modules.register(new ArmorModule());
        modules.register(new PotionModule());
        modules.register(new ItemCounterModule());
        Features.saturation = modules.register(new SaturationModule());
        modules.register(new SprintStatusModule());
        modules.register(new ClockModule());
        modules.register(new SpeedModule());
        Features.chat = modules.register(new ChatModule());
        Features.crosshair = modules.register(new Crosshair());
        Features.island = modules.register(new PhaseIsland());
        Features.glass = modules.register(new GlassHud());
        Features.smooth = modules.register(new SmoothUi());
        // Utilities
        Features.sprint = modules.register(new ToggleSprintModule());
        Features.zoom = modules.register(new ZoomModule(PhaseKeys.zoom));
        Features.freelook = modules.register(new FreelookModule(PhaseKeys.freelook));
        Features.lockSlot = modules.register(new LockSlotModule(PhaseKeys.lockSlot));
        Features.containers = modules.register(new ContainerPreviewModule());
        Features.search = modules.register(new SearchModule());
        Features.chests = modules.register(new ChestMemoryModule(PhaseKeys.chests, configDir.resolve("chests")));
        Features.screenshots = modules.register(new ScreenshotsModule());
        Features.clips = modules.register(new ClipsModule(PhaseKeys.clip));
        Features.streamer = modules.register(new StreamerModule());
        Features.sounds = modules.register(new SoundsModule());
        Features.quiet = modules.register(new SimpleModules.QuietBackground());
        Features.fastScreens = modules.register(new SimpleModules.FastScreens());
        hud.collect();

        config = new ConfigManager(configDir, modules, hud::elements);
        config.load();
        LanguageSync.init(configDir);
        String language = LanguageSync.read().map(s -> s.language).orElse(LauncherSync.RU);
        config.movePresets(n -> PresetMigration.name(language, n), System.currentTimeMillis());
        friends = new FriendsSync(configDir.resolve("friends.json"), Features.friends.list(), System::currentTimeMillis);
        if (friends.start(config.data().friends)) {
            config.friendsMoved();
        }
        Features.hitSounds.setRoot(configDir.resolve("sounds"));
        Module.setChangeListener(config::markDirty);
        Motion.setReduced(config.data().reducedMotion);
        // the launcher's accent wins at start; an older launcher writes none, then the game keeps its own
        String launcherAccent = LanguageSync.launcherAccent();
        if (launcherAccent != null && !launcherAccent.equals(config.data().accent)) {
            config.data().accent = launcherAccent;
            config.markDirty();
        }
        ThemeAccent.set(ThemeAccent.byId(config.data().accent));
        HudLook.set(HudLook.byId(config.data().hudLook));
        library = new ConfigLibrary(config.configs(), modules, new ConfigLibrary.Looks() {
            @Override
            public String accent() {
                return ThemeAccent.active().id;
            }

            @Override
            public String hudStyle() {
                return HudLook.active().id;
            }

            @Override
            public void setAccent(String id) {
                PhaseCoreClient.this.setAccent(ThemeAccent.byId(id));
            }

            @Override
            public void setHudStyle(String id) {
                setHudLook(HudLook.byId(id));
            }
        }, config::data, config::markDirty, System::currentTimeMillis);

        LocalSkin.get().init(gameDir, configDir);
        hud.register();
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public ResourceLocation getFabricId() {
                return ResourceLocation.fromNamespaceAndPath(MOD_ID, "text_cache");
            }

            @Override
            public void onResourceManagerReload(ResourceManager manager) {
                Txt.clearCache();
            }
        });
        guard = new ServerGuard(modules);
        guard.register();
        BlockOverlay.register();
        HitEffects.register();
        TargetHud.register();
        TargetRender.register();
        MoonParticles.register();
        ChinaHat.register();
        Trails.register();
        JumpCircles.register();
        Mascot.register();
        Ambient.register();
        ContainerPreviewModule.register();
        StreamerModule.register();
        Features.search.register();
        // after the search, which the found chest opens
        Features.chests.register();
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            Minecraft client = Minecraft.getInstance();
            if (GameCompat.isClientSide(world) && player == client.player) {
                CombatEvents.attacked(client, entity);
                Features.hitEffects.attacked(client, entity);
                Features.targetHud.attacked(entity);
                Features.island.attacked(entity);
            }
            return InteractionResult.PASS;
        });

        // the lobby's «Continue» tells the server joined last from the newest world
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> QuickPlay.remember(client));
        ClientTickEvents.START_CLIENT_TICK.register(client -> Features.sprint.tick(client));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            config.tick();
            LocalSkin.get().tick();
            friends.tick();
            guard.tick(client);
            Features.zoom.tick(client);
            Features.freelook.tick(client);
            Features.lockSlot.tick(client);
            Features.search.tick(client);
            Features.waypoints.tick(client);
            Features.chests.tick(client);
            Features.clips.tick();
            Features.hitColor.tick(client);
            Features.hitEffects.tick(client);
            CombatEvents.tick(client);
            Features.targetRender.tick(client);
            Features.targetHud.tick(client);
            Features.island.tick(client);
            Features.jumpCircles.tick(client);
            Features.mascot.tick(client);
            FriendInvite.tick(client);
            LanguageSync.tick(client);
            while (PhaseKeys.modules.consumeClick()) {
                if (client.screen == null) {
                    client.setScreen(ModulesScreen.open(null));
                }
            }
        });
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            PhaseKeys.applyInitialDefaults(client, config);
            LanguageSync.applyOnStart(client);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            config.flush();
            Features.chests.shutdown();
            Features.clips.shutdown();
        });
    }

    /** A key pressed in game: toggles modules bound to it and shows a short notice. */
    public void onModuleKey(int key) {
        for (Module module : modules.handleToggleKey(key)) {
            BlockReason blocked = module.isEnabled() ? module.blocked() : null;
            String state = Txt.tr(blocked != null ? blocked.translationKey()
                    : module.isEnabled() ? "phase-core.state.on" : "phase-core.state.off");
            Notices.show(blocked != null ? Notices.Kind.BLOCKED : module.isActive() ? Notices.Kind.ON : Notices.Kind.OFF,
                    Txt.tr(module.nameKey()) + " · " + state, blocked != null ? 2400 : 1400);
        }
    }

    public ModuleManager modules() {
        return modules;
    }

    /** Configs of the Pult: built-in ones, the player's files and the loaded one. */
    public ConfigLibrary configs() {
        return library;
    }

    /** The accent chosen in game: config.json, the live theme and, for the launcher, launcher-sync.json. */
    public void setAccent(ThemeAccent theme) {
        ThemeAccent next = theme == null ? ThemeAccent.DEFAULT : theme;
        boolean changed = ThemeAccent.active() != next || !next.id.equals(config.data().accent);
        config.data().accent = next.id;
        ThemeAccent.set(next);
        config.markDirty();
        if (changed) {
            LanguageSync.writeAccent(next.id);
        }
    }

    /** The HUD style chosen in game, stored in config.json. */
    public void setHudLook(HudLook look) {
        HudLook next = look == null ? HudLook.DEFAULT : look;
        config.data().hudLook = next.id;
        HudLook.set(next);
        config.markDirty();
    }

    public ConfigManager config() {
        return config;
    }

    public HudManager hud() {
        return hud;
    }

    public ServerGuard guard() {
        return guard;
    }

    public Path configDir() {
        return configDir;
    }
}
