package dev.phasecore.clip;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.phasecore.compat.FrameCopier;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * Reads finished frames back from the graphics card without waiting for it: the copy is asked for now and picked up some
 * frames later. Called on the render thread; the pixels themselves are read by another one.
 */
public final class FrameReader {
    /** Copies on their way and with the reader at once; when all are taken, a frame is left out. */
    private static final int SLOTS = 5;

    private enum State { FREE, COPYING, GIVEN }

    private final class Slot implements ClipRecorder.Frame {
        private final FrameCopier.Copy copy = copier.copy();
        private State state = State.FREE;
        private ByteBuffer pixels;
        private long time;
        private volatile boolean read;

        @Override
        public ByteBuffer pixels() {
            return pixels;
        }

        @Override
        public boolean bgra() {
            return FrameCopier.BGRA;
        }

        @Override
        public long time() {
            return time;
        }

        @Override
        public void done() {
            read = true;
        }
    }

    private final FrameCopier copier;
    private final Slot[] slots = new Slot[SLOTS];
    private int nextSlot;
    /** The oldest copy still on its way: frames are given out in order. */
    private int nextGiven;

    public FrameReader(int width, int height) {
        copier = new FrameCopier(width, height);
        for (int i = 0; i < SLOTS; i++) {
            slots[i] = new Slot();
        }
    }

    /** Asks for a copy of the frame; nothing happens when the reader is behind. */
    public void read(RenderTarget target, long time) {
        Slot slot = slots[nextSlot];
        if (slot.state != State.FREE) {
            return;
        }
        copier.start(target, slot.copy);
        slot.time = time;
        slot.state = State.COPYING;
        nextSlot = (nextSlot + 1) % SLOTS;
    }

    /** Gives out the copies that have arrived and takes back those already read. */
    public void poll(Consumer<ClipRecorder.Frame> ready) {
        reclaim();
        while (slots[nextGiven].state == State.COPYING && slots[nextGiven].copy.arrived()) {
            Slot slot = slots[nextGiven];
            slot.pixels = slot.copy.map();
            slot.read = false;
            slot.state = State.GIVEN;
            nextGiven = (nextGiven + 1) % SLOTS;
            ready.accept(slot);
        }
    }

    private void reclaim() {
        for (Slot slot : slots) {
            if (slot.state == State.GIVEN && slot.read) {
                slot.pixels = null;
                slot.copy.unmap();
                slot.state = State.FREE;
            }
        }
    }

    /** Frees everything once nobody reads the frames any more; false while somebody does. */
    public boolean close() {
        reclaim();
        for (Slot slot : slots) {
            if (slot.state == State.GIVEN || slot.state == State.COPYING && !slot.copy.arrived()) {
                return false;
            }
        }
        for (Slot slot : slots) {
            slot.copy.close();
        }
        copier.close();
        return true;
    }
}
