package dev.phasecore.clip;

import dev.phasecore.clip.ClipCut.Cut;
import dev.phasecore.clip.ClipCut.Piece;
import dev.phasecore.clip.Mp4.Sample;
import dev.phasecore.clip.Mp4.Track;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Mp4Test {
    private static final long SECOND = 1_000_000_000L;

    @TempDir
    Path dir;

    /** Frames of different sizes; every {@code keys}-th one can start a clip. */
    private static Track track(String kind, int count, int keys, int duration, int seed) {
        List<Sample> samples = new ArrayList<>();
        ByteBuffer source = ByteBuffer.allocate(count * 8);
        int at = 0;
        for (int i = 0; i < count; i++) {
            int size = 1 + (i + seed) % 7;
            for (int k = 0; k < size; k++) {
                source.put(at + k, (byte) (seed + i));
            }
            samples.add(new Sample(source, at, size, duration, i % keys == 0));
            at += size;
        }
        byte[] description = ByteBuffer.allocate(16).putInt(16).put("stsd".getBytes()).putInt(0).putInt(kind.hashCode()).array();
        return new Track(kind, 1000, Mp4.VIDEO.equals(kind) ? 640 : 0, Mp4.VIDEO.equals(kind) ? 360 : 0, description, samples);
    }

    private static byte[] bytes(Sample s) {
        byte[] out = new byte[s.size()];
        s.source().get(s.offset(), out);
        return out;
    }

    private static void same(Track a, Track b) {
        assertEquals(a.scale(), b.scale());
        assertEquals(a.width(), b.width());
        assertEquals(a.height(), b.height());
        assertArrayEquals(a.description(), b.description());
        assertEquals(a.samples().size(), b.samples().size());
        for (int i = 0; i < a.samples().size(); i++) {
            Sample x = a.samples().get(i);
            Sample y = b.samples().get(i);
            assertArrayEquals(bytes(x), bytes(y), "frame " + i);
            assertEquals(x.duration(), y.duration(), "duration of " + i);
            assertEquals(x.key(), y.key(), "start at " + i);
        }
    }

    @Test
    void whatIsWrittenReadsBackTheSame() throws IOException {
        Track video = track(Mp4.VIDEO, 200, 30, 33, 3);
        Track sound = track(Mp4.SOUND, 300, 1, 21, 90);
        Path file = dir.resolve("clip.mp4");
        Mp4.write(file, List.of(video, sound), 1_800_000_000_000L);
        ByteBuffer read = ByteBuffer.wrap(Files.readAllBytes(file));
        same(video, Mp4.read(read, Mp4.VIDEO));
        same(sound, Mp4.read(read, Mp4.SOUND));
        assertThrows(IOException.class, () -> Mp4.read(read, "text"));
    }

    @Test
    void aBrokenFileIsAnErrorAndNothingWorse() throws IOException {
        Path file = dir.resolve("clip.mp4");
        Mp4.write(file, List.of(track(Mp4.VIDEO, 20, 5, 33, 1)), 0);
        byte[] whole = Files.readAllBytes(file);
        for (int length = 0; length < whole.length - 1; length += 3) {
            ByteBuffer cut = ByteBuffer.wrap(whole, 0, length).slice();
            assertThrows(IOException.class, () -> Mp4.read(cut, Mp4.VIDEO), "cut at " + length);
        }
    }

    /** Two pieces of ten seconds, ten frames a second, a start every second. */
    private static List<Piece> pieces() {
        Track first = track(Mp4.VIDEO, 100, 10, 100, 0);
        Track second = track(Mp4.VIDEO, 100, 10, 100, 50);
        return List.of(new Piece(5 * SECOND, first), new Piece(15 * SECOND + SECOND / 20, second));
    }

    @Test
    void theClipStartsAtTheNearestEarlierKeyFrame() {
        Cut cut = ClipCut.join(pieces(), 12 * SECOND + SECOND / 2);
        assertEquals(12 * SECOND, cut.start());
        assertEquals(25 * SECOND + SECOND / 20, cut.end());
        assertEquals(130, cut.track().samples().size());
        assertTrue(cut.track().samples().get(0).key());
        assertEquals((cut.end() - cut.start()) * ClipCut.SCALE / SECOND, cut.track().duration());
        // the gap between the pieces belongs to the last frame before it
        assertEquals(ClipCut.SCALE * 15 / 100, cut.track().samples().get(29).duration());
        assertEquals(ClipCut.SCALE / 10, cut.track().samples().get(30).duration());
    }

    @Test
    void aShortRecordingIsTakenWhole() {
        assertEquals(5 * SECOND, ClipCut.join(pieces(), 0).start());
        assertNull(ClipCut.join(List.of(), 0));
    }

    @Test
    void theLastSoundFrameIsNotLonger() {
        Track sound = track(Mp4.SOUND, 10, 1, 1024, 1);
        List<Sample> stretched = new ArrayList<>(sound.samples());
        Sample last = stretched.remove(9);
        stretched.add(new Sample(last.source(), last.offset(), last.size(), 4096, true));
        same(sound, ClipCut.even(new Track(sound.kind(), sound.scale(), 0, 0, sound.description(), stretched)));
    }

    @Test
    void piecesOfAnotherKindAreLeftOut() {
        Track other = track(Mp4.VIDEO, 10, 5, 100, 1);
        other.description()[15]++;
        List<Piece> pieces = new ArrayList<>(List.of(new Piece(0, other)));
        pieces.addAll(pieces());
        assertEquals(200, ClipCut.join(pieces, 0).track().samples().size());
    }
}
