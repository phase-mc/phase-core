package dev.phasecore.clip;

import dev.phasecore.clip.Mp4.Sample;
import dev.phasecore.clip.Mp4.Track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Puts the recorded pieces of video together and cuts off what is older than the clip. Times are nanoseconds. */
public final class ClipCut {
    /** Units of the finished track in a second. */
    public static final int SCALE = 90_000;

    /** A piece of video and when its first frame was drawn. */
    public record Piece(long start, Track track) {
        public long end() {
            return start + track.duration() * 1_000_000_000L / track.scale();
        }
    }

    public record Cut(Track track, long start, long end) {
    }

    private record Timed(Sample sample, long time) {
    }

    private ClipCut() {
    }

    /**
     * The clip from a moment to the end of the last piece. It begins at the nearest earlier frame a player can start at,
     * so it is never shorter than asked while there is enough recorded.
     *
     * @return null without a single frame
     */
    public static Cut join(List<Piece> pieces, long from) {
        int first = pieces.size();
        // pieces with other settings of the encoder cannot share one track: only the newest ones of a kind are taken
        while (first > 0 && same(pieces.get(first - 1).track(), pieces.get(pieces.size() - 1).track())) {
            first--;
        }
        List<Timed> all = new ArrayList<>();
        for (Piece piece : pieces.subList(first, pieces.size())) {
            long time = 0;
            for (Sample s : piece.track().samples()) {
                all.add(new Timed(s, piece.start() + time * 1_000_000_000L / piece.track().scale()));
                time += s.duration();
            }
        }
        int start = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).sample().key() && (start < 0 || all.get(i).time() <= from)) {
                start = i;
            }
        }
        if (start < 0) {
            return null;
        }
        Track last = pieces.get(pieces.size() - 1).track();
        long began = all.get(start).time();
        long end = pieces.get(pieces.size() - 1).end();
        List<Sample> samples = new ArrayList<>(all.size() - start);
        long at = 0;
        for (int i = start; i < all.size(); i++) {
            // counted from the start each time, so rounding does not add up against the sound
            long next = units((i + 1 < all.size() ? all.get(i + 1).time() : end) - began);
            Sample s = all.get(i).sample();
            int duration = (int) Math.max(1, next - at);
            samples.add(new Sample(s.source(), s.offset(), s.size(), duration, s.key()));
            at += duration;
        }
        return new Cut(new Track(Mp4.VIDEO, SCALE, last.width(), last.height(), last.description(), samples), began, end);
    }

    /** The sound with frames of one length: Windows stretches the last one, and the picture would freeze under it. */
    public static Track even(Track sound) {
        int duration = sound.samples().get(0).duration();
        List<Sample> samples = sound.samples().stream()
                .map(s -> new Sample(s.source(), s.offset(), s.size(), duration, s.key())).toList();
        return new Track(sound.kind(), sound.scale(), sound.width(), sound.height(), sound.description(), samples);
    }

    private static boolean same(Track a, Track b) {
        return a.width() == b.width() && a.height() == b.height() && Arrays.equals(a.description(), b.description());
    }

    private static long units(long nanos) {
        return Math.round(nanos * (SCALE / 1e9));
    }
}
