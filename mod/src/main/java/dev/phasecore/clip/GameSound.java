package dev.phasecore.clip;

import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import dev.phasecore.os.Com;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.Reference;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Listens to the sound of this process alone, as Windows plays it: neither other programs nor the microphone get into a
 * clip. Needs Windows 10 of 2020 or newer; on older ones clips stay silent.
 */
final class GameSound {
    static final int RATE = 48_000;
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");

    private static final String AUDIO_CLIENT = "1cb9ad4c-dbfa-4c32-b178-c2f568a703b2";
    private static final String CAPTURE_CLIENT = "c8adbd64-e71e-48a0-a4de-185c395cd317";
    /** IUnknown, IAgileObject and the handler itself: what the handler answers to. */
    private static final Set<String> HANDLER = Set.of("00000000-0000-0000-c000-000000000046",
            "94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90", "41d949ab-9862-444a-80f6-c261334da5eb");
    private static final int NO_INTERFACE = 0x80004002;
    private static final int LOOPBACK = 0x20000;
    private static final int SILENT = 2;
    private static final int BLOB = 65;
    private static final long BUFFER = 200 * 10_000L;
    private static final int POLL_MS = 10;

    private interface Query extends StdCallLibrary.StdCallCallback {
        int invoke(Pointer self, Pointer id, Pointer out);
    }

    private interface Count extends StdCallLibrary.StdCallCallback {
        int invoke(Pointer self);
    }

    private interface Completed extends StdCallLibrary.StdCallCallback {
        int invoke(Pointer self, Pointer operation);
    }

    /** The object Windows tells that the device is ready. It lives as long as the game: Windows may let go of it late. */
    private static final class Handler {
        private static final Handler INSTANCE = new Handler();

        private final Memory table = new Memory(4L * Native.POINTER_SIZE);
        private final Memory object = new Memory(Native.POINTER_SIZE);
        private volatile CountDownLatch waiting;
        private final Query query = (self, id, out) -> {
            boolean known = HANDLER.contains(Com.text(id));
            out.setPointer(0, known ? self : null);
            return known ? 0 : NO_INTERFACE;
        };
        private final Count count = self -> 1;
        private final Completed completed = (self, operation) -> {
            CountDownLatch latch = waiting;
            if (latch != null) {
                latch.countDown();
            }
            return 0;
        };

        private Handler() {
            table.setPointer(0, CallbackReference.getFunctionPointer(query));
            table.setPointer(Native.POINTER_SIZE, CallbackReference.getFunctionPointer(count));
            table.setPointer(2L * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(count));
            table.setPointer(3L * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(completed));
            object.setPointer(0, table);
        }
    }

    private final SoundRing ring;
    private final Thread thread;
    private volatile boolean stopped;

    GameSound(int seconds) {
        ring = new SoundRing(seconds * RATE, RATE / 50);
        thread = new Thread(this::run, "Phase clip sound");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        stopped = true;
        thread.interrupt();
    }

    boolean heard() {
        return !ring.empty();
    }

    /** The sound of a stretch of time given as {@link System#nanoTime()}. */
    byte[] read(long start, int frames) {
        return ring.read(frame(start), frames);
    }

    private static long frame(long nanos) {
        // split, so the product does not overflow
        return Math.floorDiv(nanos, 1_000_000_000L) * RATE + Math.floorMod(nanos, 1_000_000_000L) * RATE / 1_000_000_000L;
    }

    private void run() {
        Pointer client = null;
        Pointer capture = null;
        try {
            Com.enterThread();
            client = activate();
            Com.check("Initialize", Com.call(client, 3, 0, LOOPBACK, BUFFER, 0L, format(), Pointer.NULL));
            PointerByReference ref = new PointerByReference();
            Com.check("GetService", Com.call(client, 14, Com.guid(CAPTURE_CLIENT), ref));
            capture = ref.getValue();
            Com.check("Start", Com.call(client, 10));
            listen(capture);
            Com.call(client, 11);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Phase Core: clips have no sound: {}", e.toString());
        } finally {
            Com.release(capture);
            Com.release(client);
        }
    }

    private static Pointer activate() throws InterruptedException {
        synchronized (Handler.INSTANCE) {
            CountDownLatch latch = new CountDownLatch(1);
            Handler.INSTANCE.waiting = latch;
            Memory process = new Memory(12);
            process.setInt(0, 1); // the sound of a process
            process.setInt(4, (int) ProcessHandle.current().pid());
            process.setInt(8, 0); // with the processes it started
            Memory variant = new Memory(24);
            variant.clear();
            variant.setShort(0, (short) BLOB);
            variant.setInt(8, (int) process.size());
            variant.setPointer(16, process);
            PointerByReference ref = new PointerByReference();
            Com.check("ActivateAudioInterfaceAsync", Com.function("mmdevapi", "ActivateAudioInterfaceAsync").invokeInt(
                    new Object[]{new WString("VAD\\Process_Loopback"), Com.guid(AUDIO_CLIENT), variant, Handler.INSTANCE.object, ref}));
            Pointer operation = ref.getValue();
            try {
                if (!latch.await(3, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Windows did not answer");
                }
                IntByReference result = new IntByReference();
                PointerByReference client = new PointerByReference();
                Com.check("GetActivateResult", Com.call(operation, 3, result, client));
                Com.check("IAudioClient", result.getValue());
                return client.getValue();
            } finally {
                // Windows may read them until it answers
                Reference.reachabilityFence(process);
                Reference.reachabilityFence(variant);
                Com.release(operation);
            }
        }
    }

    /** 16-bit stereo, whatever the speakers play: Windows converts. */
    private static Memory format() {
        Memory out = new Memory(18);
        out.clear();
        out.setShort(0, (short) 1);
        out.setShort(2, (short) 2);
        out.setInt(4, RATE);
        out.setInt(8, RATE * SoundRing.FRAME);
        out.setShort(12, (short) SoundRing.FRAME);
        out.setShort(14, (short) 16);
        return out;
    }

    private void listen(Pointer capture) throws InterruptedException {
        long shift = clockShift();
        PointerByReference data = new PointerByReference();
        IntByReference frames = new IntByReference();
        IntByReference flags = new IntByReference();
        LongByReference position = new LongByReference();
        LongByReference clock = new LongByReference();
        while (!stopped) {
            int code = Com.call(capture, 3, data, frames, flags, position, clock);
            Com.check("GetBuffer", code);
            if (code != 0) {
                // nothing yet, and nothing to give back
                Thread.sleep(POLL_MS);
                continue;
            }
            int count = frames.getValue();
            byte[] bytes = (flags.getValue() & SILENT) != 0 ? null : data.getValue().getByteArray(0, count * SoundRing.FRAME);
            Com.check("ReleaseBuffer", Com.call(capture, 4, count));
            ring.write(frame(clock.getValue() * 100 + shift), bytes, count);
        }
    }

    /** What to add to the clock of the packets to get {@link System#nanoTime()}. */
    private static long clockShift() {
        LongByReference value = new LongByReference();
        Com.function("kernel32", "QueryPerformanceFrequency").invokeInt(new Object[]{value});
        long frequency = value.getValue();
        Com.function("kernel32", "QueryPerformanceCounter").invokeInt(new Object[]{value});
        long now = System.nanoTime();
        long ticks = value.getValue();
        return now - (ticks / frequency * 1_000_000_000L + ticks % frequency * 1_000_000_000L / frequency);
    }
}
