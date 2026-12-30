package dev.phasecore.clip;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import dev.phasecore.os.Com;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * An MP4 with one track that Windows encodes in memory (Media Foundation): video as H.264, on the graphics card when it
 * can, or sound as AAC. Used by one thread at a time.
 */
final class MediaFile implements AutoCloseable {
    /** Units of time here: a hundred nanoseconds. */
    static final long SECOND = 10_000_000L;

    // attributes of a media type
    private static final String KIND = "48eba18e-f8c9-4687-bf11-0a74c9f96a8f";
    private static final String FORMAT = "f7e34c9a-42e8-4714-b74b-cb29d72c35e5";
    private static final String BITRATE = "20332624-fb0d-4d9e-bd0d-cbf6786c102e";
    private static final String INTERLACE = "e2724bb8-e676-4806-b4b2-a8d6efb44ccd";
    private static final String FRAME_SIZE = "1652c33d-d6b2-4012-b834-72030849a37d";
    private static final String FRAME_RATE = "c459a2e8-3d2c-4e44-b132-fee5156c7bb0";
    private static final String PIXEL_SHAPE = "c6376a1e-8d0a-4027-be45-6d9a0ad39bb6";
    private static final String STRIDE = "644b4e48-1e02-4516-b0eb-c01ca9d49ac6";
    private static final String MATRIX = "3e23d450-2c75-4d25-a00e-b91670d12327";
    private static final String RANGE = "c21b8ee5-b956-4071-8daf-325edf5cab11";
    private static final String PROFILE = "ad76a80b-2d5c-4e0b-b375-64e520137036";
    private static final String CHANNELS = "37e48bf5-645e-4c5b-89de-ada9e29b696a";
    private static final String SOUND_RATE = "5faeeae7-0290-4c31-9e8a-c534f68d9dba";
    private static final String BYTES_PER_SECOND = "1aab75c8-cfef-451c-ab95-ac034b8e1731";
    private static final String BLOCK = "322de230-9eeb-43bd-ab7a-ff412251541d";
    private static final String BITS = "f2deb57f-40fa-4764-aa33-ed4f2d1ff669";
    // attributes of the writer
    private static final String USE_HARDWARE = "a634a91c-822b-41b9-a494-4de4643612b0";
    private static final String NO_THROTTLING = "08b845d8-2b74-4afe-9d53-be16d2d5ae4f";
    private static final String CONTAINER = "150ff23f-4abc-478b-ac4f-e1916fba1cca";
    private static final String MP4 = "dc6cd05d-b9d0-40ef-bd35-fa622c1ab28a";
    /** Of the encoder: how many frames in a row may refer to later ones. */
    private static final String B_FRAMES = "8d390aac-dc5c-4200-b57f-814d04babab2";
    // kinds and formats
    private static final int VIDEO = 0x73646976;
    private static final int SOUND = 0x73647561;
    private static final int H264 = 0x34363248;
    private static final int NV12 = 0x3231564e;
    private static final int AAC = 0x1610;
    private static final int PCM = 1;
    private static final int PROGRESSIVE = 2;
    private static final int BT709 = 1;
    private static final int LIMITED = 2;
    private static final int HIGH_PROFILE = 100;
    private static final int VERSION = 0x20070;
    private static final int AAC_BYTES = 24_000;

    private static boolean started;

    private Pointer stream;
    private Pointer bytes;
    private Pointer writer;
    private int track;

    private MediaFile() {
    }

    static MediaFile video(int width, int height, int fps, int bitrate) {
        try {
            return video(width, height, fps, bitrate, true);
        } catch (Com.Refused e) {
            // the card may be busy or its encoder may not take this size: the processor does the work then
            return video(width, height, fps, bitrate, false);
        }
    }

    private static MediaFile video(int width, int height, int fps, int bitrate, boolean hardware) {
        return new MediaFile().open(hardware, out -> {
            picture(out, H264, width, height, fps);
            number(out, BITRATE, bitrate);
            number(out, PROFILE, HIGH_PROFILE);
        }, in -> {
            picture(in, NV12, width, height, fps);
            number(in, STRIDE, width);
        });
    }

    /** Takes 16-bit stereo. */
    static MediaFile sound(int rate) {
        return new MediaFile().open(false, out -> {
            sound(out, AAC, rate);
            number(out, BYTES_PER_SECOND, AAC_BYTES);
        }, in -> {
            sound(in, PCM, rate);
            number(in, BYTES_PER_SECOND, rate * SoundRing.FRAME);
            number(in, BLOCK, SoundRing.FRAME);
        });
    }

    private static void picture(Pointer type, int format, int width, int height, int fps) {
        kind(type, VIDEO, format);
        number(type, INTERLACE, PROGRESSIVE);
        pair(type, FRAME_SIZE, width, height);
        pair(type, FRAME_RATE, fps, 1);
        pair(type, PIXEL_SHAPE, 1, 1);
        number(type, MATRIX, BT709);
        number(type, RANGE, LIMITED);
    }

    private static void sound(Pointer type, int format, int rate) {
        kind(type, SOUND, format);
        number(type, CHANNELS, 2);
        number(type, SOUND_RATE, rate);
        number(type, BITS, 16);
    }

    private static synchronized void start() {
        if (!started) {
            Com.check("Media Foundation", Com.function("mfplat", "MFStartup").invokeInt(new Object[]{VERSION, 0}));
            started = true;
        }
    }

    private MediaFile open(boolean hardware, Consumer<Pointer> out, Consumer<Pointer> in) {
        start();
        PointerByReference ref = new PointerByReference();
        Pointer settings = null;
        Pointer outType = null;
        Pointer inType = null;
        Pointer encoder = null;
        try {
            stream = Com.function("shlwapi", "SHCreateMemStream").invokePointer(new Object[]{Pointer.NULL, 0});
            if (stream == null) {
                throw new IllegalStateException("No memory for a clip");
            }
            create("MFCreateMFByteStreamOnStream", stream, ref);
            bytes = ref.getValue();
            create("MFCreateAttributes", ref, 3);
            settings = ref.getValue();
            number(settings, USE_HARDWARE, hardware ? 1 : 0);
            number(settings, NO_THROTTLING, 1);
            id(settings, CONTAINER, MP4);
            Com.check("writer", Com.function("mfreadwrite", "MFCreateSinkWriterFromURL")
                    .invokeInt(new Object[]{Pointer.NULL, bytes, settings, ref}));
            writer = ref.getValue();
            create("MFCreateMediaType", ref);
            outType = ref.getValue();
            out.accept(outType);
            create("MFCreateMediaType", ref);
            inType = ref.getValue();
            in.accept(inType);
            create("MFCreateAttributes", ref, 1);
            encoder = ref.getValue();
            // frames come out in the order they went in: pieces are cut and joined between any two of them
            number(encoder, B_FRAMES, 0);
            IntByReference index = new IntByReference();
            Com.check("AddStream", Com.call(writer, 3, outType, index));
            track = index.getValue();
            Com.check("SetInputMediaType", Com.call(writer, 4, track, inType, encoder));
            Com.check("BeginWriting", Com.call(writer, 5));
            return this;
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        } finally {
            Com.release(encoder);
            Com.release(inType);
            Com.release(outType);
            Com.release(settings);
        }
    }

    private static void create(String function, Object... arguments) {
        Com.check(function, Com.function("mfplat", function).invokeInt(arguments));
    }

    private static void number(Pointer attributes, String key, int value) {
        Com.check("SetUINT32", Com.call(attributes, 21, Com.guid(key), value));
    }

    private static void pair(Pointer attributes, String key, int high, int low) {
        Com.check("SetUINT64", Com.call(attributes, 22, Com.guid(key), (long) high << 32 | low));
    }

    private static void id(Pointer attributes, String key, String value) {
        Com.check("SetGUID", Com.call(attributes, 24, Com.guid(key), Com.guid(value)));
    }

    private static void kind(Pointer type, int kind, int format) {
        id(type, KIND, media(kind));
        id(type, FORMAT, media(format));
    }

    private static String media(int code) {
        return String.format("%08x-0000-0010-8000-00aa00389b71", code);
    }

    /** Hands one frame over: {@code fill} writes it into memory the encoder reads. */
    void write(long time, long duration, int size, Consumer<ByteBuffer> fill) {
        PointerByReference ref = new PointerByReference();
        Pointer buffer = null;
        Pointer sample = null;
        try {
            create("MFCreateMemoryBuffer", size, ref);
            buffer = ref.getValue();
            Com.check("Lock", Com.call(buffer, 3, ref, Pointer.NULL, Pointer.NULL));
            try {
                fill.accept(ref.getValue().getByteBuffer(0, size));
            } finally {
                Com.call(buffer, 4);
            }
            Com.check("SetCurrentLength", Com.call(buffer, 6, size));
            create("MFCreateSample", ref);
            sample = ref.getValue();
            Com.check("SetSampleTime", Com.call(sample, 36, time));
            Com.check("SetSampleDuration", Com.call(sample, 38, duration));
            Com.check("AddBuffer", Com.call(sample, 42, buffer));
            Com.check("WriteSample", Com.call(writer, 6, track, sample));
        } finally {
            Com.release(sample);
            Com.release(buffer);
        }
    }

    /** Ends the file and gives it away; the writer is closed after that. */
    Memory finish() {
        try {
            Com.check("Finalize", Com.call(writer, 11));
            Memory place = new Memory(8);
            Com.check("Seek", Com.call(stream, 5, 0L, 2, place));
            long size = place.getLong(0);
            Com.check("Seek", Com.call(stream, 5, 0L, 0, place));
            if (size <= 0 || size > Integer.MAX_VALUE) {
                throw new IllegalStateException("An empty clip");
            }
            Memory out = new Memory(size);
            IntByReference got = new IntByReference();
            Com.check("Read", Com.call(stream, 3, out, (int) size, got));
            if (got.getValue() != size) {
                out.close();
                throw new IllegalStateException("The clip was cut short");
            }
            return out;
        } finally {
            close();
        }
    }

    @Override
    public void close() {
        Com.release(writer);
        Com.release(bytes);
        Com.release(stream);
        writer = null;
        bytes = null;
        stream = null;
    }
}
