package dev.phasecore.clip;

import dev.phasecore.clip.Mp4.Track;
import dev.phasecore.os.Com;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The whole way of a clip with the encoder of this Windows; skipped where Windows has none, as on its servers. */
@EnabledOnOs(OS.WINDOWS)
class ClipRecorderTest {
    private static final int W = 320;
    private static final int H = 180;

    @TempDir
    Path dir;

    private static boolean encoder() {
        try {
            Com.enterThread();
            MediaFile.video(W, H, 60, 4_000_000).close();
            return true;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static final class Result implements ClipRecorder.Listener {
        private final CompletableFuture<Path> file = new CompletableFuture<>();

        @Override
        public void saved(Path path, int seconds, boolean sound) {
            file.complete(path);
        }

        @Override
        public void notSaved(Exception reason) {
            file.completeExceptionally(reason);
        }

        @Override
        public void broken(Throwable reason) {
            file.completeExceptionally(reason);
        }
    }

    /** The recorder reads the pixels only of the frames it encodes; those are counted. */
    private record Drawn(ByteBuffer picture, long time, AtomicInteger open, AtomicInteger encoded) implements ClipRecorder.Frame {
        @Override
        public ByteBuffer pixels() {
            encoded.incrementAndGet();
            return picture;
        }

        @Override
        public boolean bgra() {
            return true;
        }

        @Override
        public void done() {
            open.decrementAndGet();
        }
    }

    private static ByteBuffer picture(int n) {
        ByteBuffer out = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < W * H; i++) {
            out.putInt((i % W + n * 4) % 256 << 8 | n * 3 % 256);
        }
        return out;
    }

    /**
     * Frames drawn sixty a second until so many are recorded. The first ones pass by while Windows opens the encoder,
     * and a busy computer takes its time for that.
     */
    private static void play(ClipRecorder recorder, AtomicInteger open, int frames) throws InterruptedException {
        AtomicInteger encoded = new AtomicInteger();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        for (int i = 0; encoded.get() < frames && System.nanoTime() < end; i++) {
            open.incrementAndGet();
            recorder.offer(new Drawn(picture(i), System.nanoTime(), open, encoded));
            Thread.sleep(16);
        }
        assertTrue(encoded.get() >= frames, encoded + " frames recorded");
    }

    @Test
    void savesWhatWasPlayed() throws Exception {
        assumeTrue(encoder(), "Windows has no video encoder here");
        Result result = new Result();
        AtomicInteger open = new AtomicInteger();
        ClipRecorder recorder = new ClipRecorder(new ClipRecorder.Setup(W, H, 60, 15, false), dir.resolve("clips"), result);
        long began = System.nanoTime();
        play(recorder, open, 80);
        assertTrue(recorder.save());
        assertFalse(recorder.save(), "one clip at a time");
        recorder.stop();
        Path file = result.file.get(60, TimeUnit.SECONDS);
        double played = (System.nanoTime() - began) / 1e9;
        recorder.await(5000);
        assertEquals(0, open.get(), "every frame is given back");
        try (Stream<Path> files = Files.list(dir.resolve("clips"))) {
            assertEquals(List.of(file), files.toList(), "no temporary files stay");
        }
        Track video = Mp4.read(ByteBuffer.wrap(Files.readAllBytes(file)), Mp4.VIDEO);
        assertEquals(W, video.width());
        assertEquals(H, video.height());
        assertTrue(video.samples().get(0).key());
        double length = (double) video.duration() / video.scale();
        assertTrue(length > 0.8 && length <= played, length + " s of " + played);
    }

    @Test
    void nothingRecordedIsNotAFile() throws Exception {
        assumeTrue(encoder(), "Windows has no video encoder here");
        Result result = new Result();
        ClipRecorder recorder = new ClipRecorder(new ClipRecorder.Setup(W, H, 60, 15, false), dir.resolve("clips"), result);
        assertTrue(recorder.save());
        recorder.stop();
        Throwable reason = result.file.handle((path, e) -> e).get(20, TimeUnit.SECONDS);
        assertTrue(reason instanceof IOException, String.valueOf(reason));
        recorder.await(5000);
        assertFalse(Files.exists(dir.resolve("clips")));
    }
}
