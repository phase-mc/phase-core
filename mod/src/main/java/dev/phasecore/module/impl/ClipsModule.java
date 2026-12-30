package dev.phasecore.module.impl;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.phasecore.Features;
import dev.phasecore.clip.ClipRecorder;
import dev.phasecore.clip.ClipRecorder.Setup;
import dev.phasecore.clip.FrameReader;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.Keys;
import dev.phasecore.hud.Notices;
import dev.phasecore.lan.LanStatus;
import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.policy.BlockReason;
import dev.phasecore.ui.render.Txt;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Saves the last seconds of the game as a video on a key. While the module is on, the frames are encoded into memory all
 * the time; nothing is written to disk before the key, and nothing leaves this computer.
 */
public final class ClipsModule extends ActionKeyModule implements ClipRecorder.Listener {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final long NANOS = 1_000_000_000L;
    /** A new size of the window or a new setting holds this long before the recording starts over. */
    private static final long SETTLE = NANOS / 2;
    private static final int SMALLEST = 128;

    private final ChoiceSetting length = add(new ChoiceSetting("clip_length", "sec30", "sec15", "sec30", "sec60"));
    private final ChoiceSetting quality = add(new ChoiceSetting("clip_quality", "p1080", "p720", "p1080"));
    private final ChoiceSetting rate = add(new ChoiceSetting("clip_rate", "fps60", "fps30", "fps60"));
    private final BoolSetting sound = add(new BoolSetting("clip_sound", true));
    private final BoolSetting chat = add(new BoolSetting("clip_chat", true));

    private ClipRecorder recorder;
    /** Stopped ones that still write a clip. */
    private final List<ClipRecorder> writing = new ArrayList<>();
    private FrameReader reader;
    /** Readers whose last frames are still being encoded. */
    private final List<FrameReader> retired = new ArrayList<>();
    private Setup wanted;
    private long wantedSince;
    private long due;
    private long lastInWorld;
    private boolean wasInWorld;
    /** Recording failed: it is not tried again until the module is switched on anew. */
    private volatile boolean broken;

    public ClipsModule(KeyMapping key) {
        super(ModuleIds.CLIPS, ModuleCategory.UTILITIES, false, key);
        setBlocked(LanStatus.windows() ? null : BlockReason.WINDOWS_ONLY);
    }

    private int seconds() {
        return number(length);
    }

    private static int number(ChoiceSetting setting) {
        return Integer.parseInt(setting.get().replaceAll("\\D", ""));
    }

    @Override
    protected void onEnable() {
        broken = false;
    }

    // ---- recording ------------------------------------------------------------------------------

    /** A frame is complete; render thread. */
    public void frame(Minecraft client) {
        if (recorder == null && retired.isEmpty() && !isActive()) {
            return;
        }
        long now = System.nanoTime();
        retired.removeIf(FrameReader::close);
        if (client.level != null) {
            lastInWorld = now;
            wasInWorld = true;
        } else if (now - lastInWorld > seconds() * NANOS) {
            // the last moments in a world can still be saved from the menu
            wasInWorld = false;
        }
        if (!isActive() || broken || !wasInWorld) {
            stop();
            return;
        }
        try {
            record(client, now);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Phase Core: frames cannot be read for clips", e);
            broken(e);
            stop();
        }
    }

    private void record(Minecraft client, long now) {
        RenderTarget target = GameCompat.frame(client);
        if (reader != null) {
            reader.poll(recorder::offer);
        }
        if (Math.min(target.width, target.height) < SMALLEST) {
            return;
        }
        Setup setup = setup(target.width, target.height);
        if (recorder == null || !setup.equals(recorder.setup())) {
            if (!setup.equals(wanted)) {
                wanted = setup;
                wantedSince = now;
            }
            if (now - wantedSince < SETTLE) {
                return;
            }
            stop();
            reader = new FrameReader(setup.width(), setup.height());
            recorder = new ClipRecorder(setup, client.gameDirectory.toPath().resolve("clips"), this);
            due = now;
        }
        long step = NANOS / setup.fps();
        // a frame a little early is taken too: at 60 frames a second every one counts
        if (now >= due - step / 4) {
            due = Math.max(due + step, now - step);
            reader.read(target, now);
        }
    }

    private Setup setup(int width, int height) {
        double scale = Math.min(1.0, (double) number(quality) / Math.min(width, height));
        return new Setup(even(width * scale), even(height * scale), number(rate), seconds(), sound.on());
    }

    private static int even(double side) {
        return (int) Math.round(side / 2) * 2;
    }

    private void stop() {
        wanted = null;
        if (recorder != null) {
            recorder.stop();
            writing.removeIf(r -> !r.saving());
            if (recorder.saving()) {
                writing.add(recorder);
            }
            recorder = null;
        }
        if (reader != null) {
            FrameReader old = reader;
            reader = null;
            if (!old.close()) {
                retired.add(old);
            }
        }
    }

    /** The game closes: a clip asked for a moment ago is still written. */
    public void shutdown() {
        stop();
        writing.forEach(r -> r.await(5000));
    }

    // ---- the key --------------------------------------------------------------------------------

    public void tick() {
        while (key().consumeClick()) {
            save();
        }
    }

    /**
     * The key with a screen open: the best moments end on the death screen. Only function keys, as others type or move
     * things there.
     */
    public void screenKey(int code) {
        if (code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F25 && Keys.matches(key(), code, 0)) {
            save();
        }
    }

    private void save() {
        if (!isActive()) {
            return;
        }
        if (broken) {
            Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.clip.broken"), 3000);
        } else if (recorder != null && recorder.save()) {
            Notices.show(Notices.Kind.INFO, Txt.tr("phase-core.clip.saving"), 900);
        }
    }

    // ---- answers of the recorder, from its threads ------------------------------------------------

    @Override
    public void saved(Path file, int seconds, boolean withSound) {
        Minecraft client = Minecraft.getInstance();
        boolean silent = sound.on() && !withSound;
        client.execute(() -> {
            Features.island.screenshot(Txt.tr(silent ? "phase-core.clip.saved_silent" : "phase-core.clip.saved", seconds));
            if (chat.on() && client.player != null) {
                Component name = Component.literal(file.getFileName().toString()).withStyle(ChatFormatting.UNDERLINE)
                        .withStyle(style -> style.withClickEvent(GameCompat.openFile(file)));
                client.gui.getChat().addMessage(Component.translatable("phase-core.clip.chat", name));
            }
        });
    }

    @Override
    public void notSaved(Exception reason) {
        Minecraft.getInstance().execute(() -> Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.clip.not_saved"), 3000));
    }

    @Override
    public void broken(Throwable reason) {
        broken = true;
        Minecraft.getInstance().execute(() -> Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.clip.broken"), 3000));
    }
}
