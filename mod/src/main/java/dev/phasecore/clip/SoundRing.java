package dev.phasecore.clip;

import java.util.Arrays;

/**
 * The last seconds of sound: 16-bit stereo, addressed by the number of the sound frame since the start. Whatever was not
 * heard is silence, so the sound keeps its place next to the picture.
 */
public final class SoundRing {
    /** Bytes of one frame: two channels of two bytes. */
    public static final int FRAME = 4;

    private final byte[] data;
    private final int capacity;
    /** How far a packet may be off and still follow the one before it, in frames. */
    private final int slack;
    /** The frame after the last one written; negative before the first packet. */
    private long end = -1;

    public SoundRing(int capacity, int slack) {
        this.capacity = capacity;
        this.slack = slack;
        data = new byte[capacity * FRAME];
    }

    /** @param bytes the sound of {@code frames} frames; null for silence */
    public synchronized void write(long at, byte[] bytes, int frames) {
        if (end < 0) {
            end = at;
        }
        // the clock of the packets trembles a little: they are glued together, not torn apart
        long from = Math.abs(at - end) <= slack ? end : at;
        int skip = (int) Math.min(frames, Math.max(0, end - from));
        if (from > end) {
            fill(end, from);
        }
        for (int i = Math.max(skip, frames - capacity); i < frames; ) {
            int slot = (int) Math.floorMod(from + i, (long) capacity);
            int run = Math.min(frames - i, capacity - slot);
            if (bytes == null) {
                Arrays.fill(data, slot * FRAME, (slot + run) * FRAME, (byte) 0);
            } else {
                System.arraycopy(bytes, i * FRAME, data, slot * FRAME, run * FRAME);
            }
            i += run;
        }
        end = Math.max(end, from + frames);
    }

    private void fill(long from, long to) {
        for (long i = Math.max(from, to - capacity); i < to; ) {
            int slot = (int) Math.floorMod(i, (long) capacity);
            int run = (int) Math.min(to - i, capacity - slot);
            Arrays.fill(data, slot * FRAME, (slot + run) * FRAME, (byte) 0);
            i += run;
        }
    }

    /** The sound from a frame on; silence where there is none. */
    public synchronized byte[] read(long from, int frames) {
        byte[] out = new byte[frames * FRAME];
        long first = Math.max(from, end - capacity);
        long last = Math.min(from + frames, end);
        for (long i = first; i < last; ) {
            int slot = (int) Math.floorMod(i, (long) capacity);
            int run = (int) Math.min(last - i, capacity - slot);
            System.arraycopy(data, slot * FRAME, out, (int) (i - from) * FRAME, run * FRAME);
            i += run;
        }
        return out;
    }

    /** Whether anything was heard at all. */
    public synchronized boolean empty() {
        return end < 0;
    }
}
