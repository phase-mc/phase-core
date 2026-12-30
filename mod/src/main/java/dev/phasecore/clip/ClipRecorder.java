package dev.phasecore.clip;

import com.sun.jna.Memory;
import dev.phasecore.clip.ClipCut.Cut;
import dev.phasecore.clip.ClipCut.Piece;
import dev.phasecore.clip.Mp4.Track;
import dev.phasecore.os.Com;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the last seconds of the game as encoded video in memory and writes them to a file when asked. The video is made
 * of short pieces, so old ones can be forgotten; the sound is kept as it is and encoded with the clip. One thread
 * encodes, another one opens, closes and saves, and the game waits for neither.
 */
public final class ClipRecorder {
    /** A frame of the game. {@link #done()} is called from the thread of the recorder, once and always. */
    public interface Frame {
        ByteBuffer pixels();

        boolean bgra();

        /** When it was drawn, as {@link System#nanoTime()}. */
        long time();

        void done();
    }

    /** Called from the threads of the recorder. */
    public interface Listener {
        void saved(Path file, int seconds, boolean sound);

        /** The clip was not written; recording goes on. */
        void notSaved(Exception reason);

        /** Nothing is recorded any more. */
        void broken(Throwable reason);
    }

    public record Setup(int width, int height, int fps, int seconds, boolean sound) {
        /** Grass and leaves need many bits: 16 Mbit/s for 1080p at 60 frames a second. */
        int bitrate() {
            return (int) Math.max(4_000_000, Math.min(24_000_000, width * (long) height * fps * 13 / 100));
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss");
    private static final long NANOS = 1_000_000_000L;
    private static final long PIECE = 5 * NANOS;
    /** Opening the encoder takes up to a quarter of a second: the next one is asked for early. */
    private static final long AHEAD = NANOS;
    /** Sound frames in one frame of AAC. */
    private static final int SOUND_STEP = 1024;
    /** Held while a clip gets its name, so two recorders cannot take the same one. */
    private static final Object NAMING = new Object();

    private final Setup setup;
    private final Path folder;
    private final Listener listener;
    private final GameSound sound;
    private final BlockingQueue<Frame> frames = new LinkedBlockingQueue<>();
    private final ExecutorService desk = Executors.newSingleThreadExecutor(task -> thread(task, "Phase clip files"));
    private final Thread encoder;
    private volatile boolean stopped;
    private volatile boolean saving;
    /** Set by the key, taken by the encoder. */
    private volatile boolean asked;

    // the encoder's own
    private MediaFile file;
    /** When the first frame of the piece was drawn; frames arrive later than they are drawn, so it is not the clock. */
    private long began;
    private boolean empty = true;
    private long last = Long.MIN_VALUE;
    private Future<MediaFile> next;

    // only the desk touches the finished pieces
    private record Kept(Memory memory, Piece piece) {
    }

    private final List<Kept> kept = new ArrayList<>();

    public ClipRecorder(Setup setup, Path folder, Listener listener) {
        this.setup = setup;
        this.folder = folder;
        this.listener = listener;
        desk.execute(Com::enterThread);
        sound = setup.sound() ? new GameSound(setup.seconds() + 15) : null;
        encoder = thread(this::run, "Phase clip encoder");
        encoder.start();
    }

    private static Thread thread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    public Setup setup() {
        return setup;
    }

    public void offer(Frame frame) {
        frames.add(frame);
        if (stopped) {
            drain();
        }
    }

    /** Asks for a file with the last seconds; false while the previous one is being written. */
    public boolean save() {
        if (stopped || saving) {
            return false;
        }
        saving = true;
        asked = true;
        return true;
    }

    public boolean saving() {
        return saving;
    }

    /** Ends the recording; a clip already asked for is still written. */
    public void stop() {
        stopped = true;
    }

    /** Waits for the last clip when the game closes. */
    public void await(long millis) {
        try {
            encoder.join(millis);
            desk.awaitTermination(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void drain() {
        for (Frame frame = frames.poll(); frame != null; frame = frames.poll()) {
            frame.done();
        }
    }

    // ---- the encoder ----------------------------------------------------------------------------

    private void run() {
        try {
            Com.enterThread();
            Nv12 colours = new Nv12(setup.width(), setup.height());
            next = desk.submit(this::open);
            while (!stopped || asked) {
                Frame frame = frames.poll(50, TimeUnit.MILLISECONDS);
                try {
                    turn(frame == null ? System.nanoTime() : frame.time());
                    if (frame != null) {
                        encode(frame, colours);
                    }
                } finally {
                    if (frame != null) {
                        frame.done();
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException | LinkageError e) {
            stopped = true;
            Throwable reason = e instanceof ExecutionException ? e.getCause() : e;
            LOGGER.warn("Phase Core: recording of clips stopped", reason);
            listener.broken(reason);
        } finally {
            stopped = true;
            drain();
            end();
        }
    }

    private MediaFile open() {
        return MediaFile.video(setup.width(), setup.height(), setup.fps(), setup.bitrate());
    }

    /** Starts a new piece when the current one is long enough or a clip is wanted, as soon as an encoder is ready. */
    private void turn(long now) throws ExecutionException, InterruptedException {
        boolean save = asked;
        if (file == null) {
            if (save && (next == null || stopped)) {
                asked = false;
                desk.execute(this::write);
            }
            if (next != null && next.isDone()) {
                take();
            }
            return;
        }
        long age = empty ? 0 : now - began;
        if (next == null && (save || age >= PIECE - AHEAD)) {
            next = desk.submit(this::open);
        }
        if (next != null && next.isDone() && (save || age >= PIECE)) {
            MediaFile done = file;
            long start = began;
            long end = last;
            desk.execute(empty ? done::close : () -> keep(done, start, end));
            take();
            if (save) {
                asked = false;
                desk.execute(this::write);
            }
        }
    }

    private void take() throws ExecutionException, InterruptedException {
        file = next.get();
        next = null;
        empty = true;
    }

    private void encode(Frame frame, Nv12 colours) {
        long time = frame.time();
        if (file == null || time <= last) {
            return;
        }
        last = time;
        if (empty) {
            began = time;
            empty = false;
        }
        file.write((time - began) / 100, MediaFile.SECOND / setup.fps(), Nv12.size(setup.width(), setup.height()),
                out -> colours.convert(frame.pixels(), frame.bgra(), out));
    }

    private void end() {
        MediaFile current = file;
        Future<MediaFile> opened = next;
        file = null;
        next = null;
        try {
            desk.execute(() -> {
                if (current != null) {
                    current.close();
                }
                try {
                    if (opened != null) {
                        opened.get().close();
                    }
                } catch (ExecutionException | InterruptedException e) {
                    LOGGER.debug("Phase Core: no encoder to close", e);
                }
                kept.forEach(k -> k.memory().close());
                kept.clear();
            });
        } catch (RejectedExecutionException e) {
            LOGGER.debug("Phase Core: the clips are closed already", e);
        }
        desk.shutdown();
        if (sound != null) {
            sound.stop();
        }
    }

    // ---- the desk -------------------------------------------------------------------------------

    private void keep(MediaFile done, long start, long end) {
        Memory memory = null;
        try {
            memory = done.finish();
            Track track = Mp4.read(memory.getByteBuffer(0, memory.size()), Mp4.VIDEO);
            kept.add(new Kept(memory, new Piece(start, track)));
            memory = null;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Phase Core: a piece of the recording is lost", e);
        } finally {
            if (memory != null) {
                memory.close();
            }
        }
        while (kept.size() > 1 && kept.get(1).piece().start() < end - (setup.seconds() + 1) * NANOS) {
            kept.remove(0).memory().close();
        }
    }

    private void write() {
        Path part = null;
        try {
            List<Piece> pieces = kept.stream().map(Kept::piece).toList();
            Cut cut = pieces.isEmpty() ? null : ClipCut.join(pieces, pieces.get(pieces.size() - 1).end() - setup.seconds() * NANOS);
            if (cut == null) {
                throw new IOException("Nothing is recorded yet");
            }
            List<Track> tracks = new ArrayList<>(List.of(cut.track()));
            Memory encoded = encodeSound(cut);
            try {
                if (encoded != null) {
                    tracks.add(ClipCut.even(Mp4.read(encoded.getByteBuffer(0, encoded.size()), Mp4.SOUND)));
                }
                Files.createDirectories(folder);
                Path target;
                // a recorder that is closing and the next one can save within the same second
                synchronized (NAMING) {
                    target = free(NAME.format(LocalDateTime.now()));
                    part = folder.resolve(target.getFileName() + ".part");
                    Mp4.write(part, tracks, System.currentTimeMillis());
                    Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
                    part = null;
                }
                listener.saved(target, (int) Math.round((cut.end() - cut.start()) / (double) NANOS), encoded != null);
            } finally {
                if (encoded != null) {
                    encoded.close();
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Phase Core: the clip was not saved", e);
            listener.notSaved(e);
        } finally {
            saving = false;
            if (part != null) {
                try {
                    Files.deleteIfExists(part);
                } catch (IOException e) {
                    LOGGER.debug("Phase Core: could not remove {}", part, e);
                }
            }
        }
    }

    /** The sound of the clip as AAC; null when there is none. */
    private Memory encodeSound(Cut cut) {
        if (sound == null || !sound.heard()) {
            return null;
        }
        int count = (int) ((cut.end() - cut.start()) * GameSound.RATE / NANOS);
        if (count == 0) {
            return null;
        }
        try {
            byte[] bytes = sound.read(cut.start(), count);
            MediaFile out = MediaFile.sound(GameSound.RATE);
            try {
                for (int at = 0; at < count; at += SOUND_STEP) {
                    int from = at * SoundRing.FRAME;
                    int size = Math.min(SOUND_STEP, count - at) * SoundRing.FRAME;
                    out.write(at * MediaFile.SECOND / GameSound.RATE, SOUND_STEP * MediaFile.SECOND / GameSound.RATE, size,
                            to -> to.put(bytes, from, size));
                }
            } catch (RuntimeException e) {
                out.close();
                throw e;
            }
            return out.finish();
        } catch (RuntimeException e) {
            LOGGER.warn("Phase Core: the clip has no sound", e);
            return null;
        }
    }

    private Path free(String name) {
        Path file = folder.resolve(name + ".mp4");
        for (int i = 1; Files.exists(file); i++) {
            file = folder.resolve(name + "_" + i + ".mp4");
        }
        return file;
    }
}
