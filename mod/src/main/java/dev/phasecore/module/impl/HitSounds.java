package dev.phasecore.module.impl;

import dev.phasecore.combat.SoundFiles;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.module.setting.TextSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
//? if >=26.4
/*import net.minecraft.core.registries.BuiltInRegistries;*/
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Sounds of the player's own hits and wins: a few soft presets made of the game's own sounds with their pitch and volume
 * tuned, or the player's own {@code .ogg} files from {@code config/phase-core/sounds/hit/} and {@code .../kill/}. The
 * files are read by the sound system straight from that folder; nothing is added to the game's resources.
 */
public final class HitSounds extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    public static final String NAMESPACE = "phase-core";
    private static final String[] OPTIONS = {"chime", "crystal", "click", "thud", "bell", "toll", "user", "off"};

    /** A preset: one sound of the game, its pitch and its share of the volume. */
    private record Preset(SoundEvent event, float pitch, float volume) {
    }

    private final ChoiceSetting hit = add(new ChoiceSetting("hit_sound", "chime", OPTIONS));
    private final TextSetting hitFile = add(new TextSetting("hit_sound_file", "", SoundFiles.MAX_NAME, SoundFiles::validName));
    private final ChoiceSetting kill = add(new ChoiceSetting("kill_sound", "toll", OPTIONS));
    private final TextSetting killFile = add(new TextSetting("kill_sound_file", "", SoundFiles.MAX_NAME, SoundFiles::validName));
    private final FloatSetting volume = add(new FloatSetting("hit_sound_volume", 0.6f, 0.1f, 1f, 0.05f, FloatSetting.Format.PERCENT));
    private final FloatSetting spread = add(new FloatSetting("hit_sound_pitch", 0.08f, 0f, 0.3f, 0.01f, FloatSetting.Format.PERCENT));

    private final SplittableRandom random = new SplittableRandom();
    private final Map<ResourceLocation, Path> files = new HashMap<>();
    private final Map<ResourceLocation, WeighedSoundEvents> sets = new HashMap<>();
    private List<String> hitList = List.of();
    private List<String> killList = List.of();
    private boolean listed;
    private Path root;

    public HitSounds() {
        super(ModuleIds.HIT_SOUNDS, ModuleCategory.COMBAT, false);
        hitFile.visibleWhen(() -> hit.is("user"));
        killFile.visibleWhen(() -> kill.is("user"));
    }

    @Override
    protected void onEnable() {
        folders();
    }

    // ---- files ----------------------------------------------------------------------------------

    /** {@code config/phase-core/sounds}, set once at start. */
    public void setRoot(Path folder) {
        root = folder;
        if (isActive()) {
            folders();
        }
    }

    public Path folder(boolean forKill) {
        return root == null ? null : root.resolve(forKill ? "kill" : "hit");
    }

    /** Creates both folders on first use. */
    public void folders() {
        if (root == null) {
            return;
        }
        try {
            Files.createDirectories(folder(false));
            Files.createDirectories(folder(true));
        } catch (IOException | SecurityException e) {
            LOGGER.warn("Sound folders are not writable: {}", root, e);
        }
    }

    /** Reads both folders again (the refresh button of the Pult). */
    public void refresh() {
        folders();
        hitList = root == null ? List.of() : SoundFiles.list(folder(false));
        killList = root == null ? List.of() : SoundFiles.list(folder(true));
        listed = true;
    }

    public List<String> files(boolean forKill) {
        if (!listed) {
            refresh();
        }
        return forKill ? killList : hitList;
    }

    public TextSetting fileSetting(boolean forKill) {
        return forKill ? killFile : hitFile;
    }

    /** The file of a sound path handed to the sound system, or null when it is not one of the player's files. */
    public Path file(ResourceLocation location) {
        return files.get(location);
    }

    // ---- playing --------------------------------------------------------------------------------

    public void hit(boolean critical) {
        play(false, critical);
    }

    public void kill() {
        play(true, false);
    }

    /** Plays the chosen sound once, from the Pult, when this setting is one of the sound choices. */
    public void preview(Setting<?> changed) {
        if (changed == hit || changed == hitFile) {
            play(false, false);
        } else if (changed == kill || changed == killFile) {
            play(true, false);
        }
    }

    private void play(boolean forKill, boolean critical) {
        String option = (forKill ? kill : hit).get();
        if (option.equals("off")) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getSoundManager() == null) {
            return;
        }
        float jitter = spread.value() <= 0f ? 0f : (float) random.nextDouble(-spread.value(), spread.value());
        if (option.equals("user")) {
            SoundInstance own = own(forKill, 1f + jitter + (critical ? 0.08f : 0f));
            if (own != null) {
                client.getSoundManager().play(own);
            }
            return;
        }
        Preset p = preset(option, forKill);
        float pitch = p.pitch * (1f + jitter) * (critical ? 1.08f : 1f);
        //? if >=26.4 {
        /*client.getSoundManager().play(SimpleSoundInstance.forUI(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(p.event), pitch,
                p.volume * volume.value()));
        *///?} else {
        client.getSoundManager().play(SimpleSoundInstance.forUI(p.event, pitch, p.volume * volume.value()));
        //?}
    }

    /** The presets; a win sounds a little lower than a hit. */
    private static Preset preset(String option, boolean forKill) {
        float low = forKill ? 0.78f : 1f;
        return switch (option) {
            //? if >=26.4 {
            /*case "crystal" -> new Preset(SoundEvents.AMETHYST_BLOCK.hitSound().orElseThrow().value(), 1.2f * low, 1f);
            *///?} else {
            case "crystal" -> new Preset(SoundEvents.AMETHYST_BLOCK_HIT, 1.2f * low, 1f);
            //?}
            //? if >=1.21 {
            case "click" -> new Preset(SoundEvents.COPPER_BULB_TURN_ON, 1.25f * low, 0.55f);
            //?} else
            /*case "click" -> new Preset(SoundEvents.STONE_BUTTON_CLICK_ON, 1.6f * low, 0.5f);*/
            case "thud" -> new Preset(SoundEvents.NOTE_BLOCK_BASEDRUM.value(), 0.72f * low, 0.8f);
            case "bell" -> new Preset(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f * low, 0.8f);
            case "toll" -> new Preset(SoundEvents.NOTE_BLOCK_BELL.value(), 0.84f * low, 0.75f);
            default -> new Preset(SoundEvents.AMETHYST_BLOCK_CHIME, 1.55f * low, 1.4f);
        };
    }

    /** The player's file as a sound the game can play, or null when the chosen file is gone or invalid. */
    private SoundInstance own(boolean forKill, float pitch) {
        String name = (forKill ? killFile : hitFile).get();
        Path folder = folder(forKill);
        if (folder == null || !SoundFiles.usable(folder, name)) {
            return null;
        }
        Path file = SoundFiles.resolve(folder, name);
        long stamp;
        try {
            stamp = Files.getLastModifiedTime(file).toMillis() ^ Files.size(file);
        } catch (IOException e) {
            return null;
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(NAMESPACE, SoundFiles.key(forKill ? "kill" : "hit", name, stamp));
        ResourceLocation location = Sound.SOUND_LISTER.idToFile(id);
        files.put(location, file);
        WeighedSoundEvents set = sets.computeIfAbsent(id, k -> {
            //? if >=26.4 {
            /*WeighedSoundEvents s = new WeighedSoundEvents(null);
            *///?} else {
            WeighedSoundEvents s = new WeighedSoundEvents(k, null);
            //?}
            s.addSound(new Sound(/*? if >=1.21 {*/k/*?} else {*//*k.toString()*//*?}*/, ConstantFloat.of(1f), ConstantFloat.of(1f), 1,
                    Sound.Type.FILE, false, false, 16));
            return s;
        });
        return new Own(id, set, volume.value(), pitch);
    }

    /** One play of a player's file: it brings its own sound set, since the game's sound list does not know it. */
    private static final class Own extends AbstractSoundInstance {
        private final WeighedSoundEvents set;

        Own(ResourceLocation id, WeighedSoundEvents set, float volume, float pitch) {
            super(id, SoundSource.MASTER, SoundInstance.createUnseededRandom());
            this.set = set;
            this.volume = volume;
            this.pitch = pitch;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        //? if >=26.4 {
        /*@Override
        public boolean resolveAndSelectSound(SoundManager soundManager) {
            sound = set.getSound(random);
            soundEvent = set;
            return true;
        }
        *///?} else if >=26.3 {
        /*@Override
        public WeighedSoundEvents getOrResolve(SoundManager soundManager) {
            sound = set.getSound(random);
            soundEvent = set;
            return set;
        }
        *///?} else {
        @Override
        public WeighedSoundEvents resolve(SoundManager soundManager) {
            sound = set.getSound(random);
            return set;
        }
        //?}
    }
}
