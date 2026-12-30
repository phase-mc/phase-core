package dev.phasecore.clip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * As much of the MP4 container as clips need: takes the encoded frames out of a file Windows made and puts frames of
 * several such files into one, without touching what is inside them.
 */
public final class Mp4 {
    public static final String VIDEO = "vide";
    public static final String SOUND = "soun";
    private static final int MOVIE_SCALE = 1000;
    /** Seconds since 1904, where the format counts from, to 1970. */
    private static final long EPOCH = 2_082_844_800L;

    /** One encoded frame: where it lies, how long it lasts in units of the track, and whether a player may start at it. */
    public record Sample(ByteBuffer source, int offset, int size, int duration, boolean key) {
    }

    /** @param description the {@code stsd} box, which tells a decoder how to read the frames */
    public record Track(String kind, int scale, int width, int height, byte[] description, List<Sample> samples) {
        public long duration() {
            long sum = 0;
            for (Sample s : samples) {
                sum += s.duration();
            }
            return sum;
        }
    }

    private Mp4() {
    }

    // ---- reading --------------------------------------------------------------------------------

    /** The first track of a kind in a whole file. */
    public static Track read(ByteBuffer file, String kind) throws IOException {
        ByteBuffer in = file.duplicate().clear().order(ByteOrder.BIG_ENDIAN);
        try {
            ByteBuffer movie = child(in, "moov");
            for (ByteBuffer track : children(movie, "trak")) {
                ByteBuffer media = child(track, "mdia");
                if (kind.equals(text(child(media, "hdlr"), 8))) {
                    return track(file, kind, track, media);
                }
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            throw new IOException("A broken MP4", e);
        }
        throw new IOException("No " + kind + " track");
    }

    private static Track track(ByteBuffer file, String kind, ByteBuffer track, ByteBuffer media) throws IOException {
        ByteBuffer header = child(media, "mdhd");
        int scale = header.getInt(header.get(0) == 1 ? 20 : 12);
        ByteBuffer place = child(track, "tkhd");
        int sides = place.limit() - 8;
        ByteBuffer table = child(child(media, "minf"), "stbl");
        if (!children(table, "ctts").isEmpty()) {
            throw new IOException("Frames out of order are not supported");
        }
        ByteBuffer sizes = child(table, "stsz");
        int count = sizes.getInt(8);
        int same = sizes.getInt(4);
        int[] durations = durations(child(table, "stts"), count);
        boolean[] keys = keys(children(table, "stss"), count);
        long[] offsets = offsets(table);
        ByteBuffer runs = child(table, "stsc");
        List<Sample> samples = new ArrayList<>(count);
        int run = 0;
        for (int chunk = 0; chunk < offsets.length && samples.size() < count; chunk++) {
            while (run + 1 < runs.getInt(4) && runs.getInt(8 + (run + 1) * 12) <= chunk + 1) {
                run++;
            }
            long at = offsets[chunk];
            for (int i = runs.getInt(8 + run * 12 + 4); i > 0 && samples.size() < count; i--) {
                int n = samples.size();
                int size = same != 0 ? same : sizes.getInt(12 + n * 4);
                if (size < 0 || at < 0 || at + size > file.capacity()) {
                    throw new IOException("A frame lies outside the file");
                }
                samples.add(new Sample(file, (int) at, size, durations[n], keys[n]));
                at += size;
            }
        }
        if (samples.size() != count) {
            throw new IOException("Frames are missing");
        }
        ByteBuffer description = child(table, "stsd");
        byte[] bytes = new byte[description.limit() + 8];
        ByteBuffer.wrap(bytes).putInt(bytes.length).put(ascii("stsd")).put(description.duplicate().clear());
        return new Track(kind, scale, place.getInt(sides) >>> 16, place.getInt(sides + 4) >>> 16, bytes, samples);
    }

    private static int[] durations(ByteBuffer box, int count) {
        int[] out = new int[count];
        int n = 0;
        for (int i = 0; i < box.getInt(4) && n < count; i++) {
            int to = Math.min(count, n + box.getInt(8 + i * 8));
            Arrays.fill(out, n, to, box.getInt(12 + i * 8));
            n = to;
        }
        return out;
    }

    private static boolean[] keys(List<ByteBuffer> boxes, int count) {
        boolean[] out = new boolean[count];
        if (boxes.isEmpty()) {
            // a track without the list has nothing but such frames
            Arrays.fill(out, true);
            return out;
        }
        ByteBuffer box = boxes.get(0);
        for (int i = 0; i < box.getInt(4); i++) {
            out[box.getInt(8 + i * 4) - 1] = true;
        }
        return out;
    }

    private static long[] offsets(ByteBuffer table) throws IOException {
        List<ByteBuffer> small = children(table, "stco");
        ByteBuffer box = small.isEmpty() ? child(table, "co64") : small.get(0);
        long[] out = new long[box.getInt(4)];
        for (int i = 0; i < out.length; i++) {
            out[i] = small.isEmpty() ? box.getLong(8 + i * 8) : box.getInt(8 + i * 4) & 0xffffffffL;
        }
        return out;
    }

    private static ByteBuffer child(ByteBuffer parent, String name) throws IOException {
        List<ByteBuffer> found = children(parent, name);
        if (found.isEmpty()) {
            throw new IOException("No " + name + " in the MP4");
        }
        return found.get(0);
    }

    /** The contents of the boxes of a name, each from zero. */
    private static List<ByteBuffer> children(ByteBuffer parent, String name) throws IOException {
        List<ByteBuffer> found = new ArrayList<>();
        long at = 0;
        while (at + 8 <= parent.limit()) {
            long size = parent.getInt((int) at) & 0xffffffffL;
            int head = 8;
            if (size == 1) {
                size = parent.getLong((int) at + 8);
                head = 16;
            } else if (size == 0) {
                size = parent.limit() - at;
            }
            if (size < head || at + size > parent.limit()) {
                throw new IOException("A broken box in the MP4");
            }
            if (name.equals(text(parent, (int) at + 4))) {
                found.add(parent.slice((int) at + head, (int) size - head).order(ByteOrder.BIG_ENDIAN));
            }
            at += size;
        }
        return found;
    }

    private static String text(ByteBuffer in, int at) {
        byte[] name = new byte[4];
        in.get(at, name);
        return new String(name, StandardCharsets.ISO_8859_1);
    }

    // ---- writing --------------------------------------------------------------------------------

    /** Frames of one track that lie next to each other in the file. */
    private record Chunk(int track, int first, int count, double time) {
    }

    /**
     * Writes a new file. The index comes first, so a clip starts playing before all of it is loaded, and the tracks take
     * turns every second.
     *
     * @param created milliseconds since 1970
     */
    public static void write(Path file, List<Track> tracks, long created) throws IOException {
        List<Chunk> chunks = new ArrayList<>();
        for (int t = 0; t < tracks.size(); t++) {
            chunks(t, tracks.get(t), chunks);
        }
        chunks.sort((a, b) -> Double.compare(a.time(), b.time()));
        long body = 0;
        for (Track track : tracks) {
            for (Sample s : track.samples()) {
                body += s.size();
            }
        }
        byte[] type = box("ftyp", ascii("isom"), ints(0x200), ascii("isomiso2avc1mp41"));
        // the index holds places in the file, and its own size moves them: it is built twice
        int head = type.length + index(tracks, chunks, 0, created).length + 8;
        if (head + body > Integer.MAX_VALUE) {
            throw new IOException("The clip is too large");
        }
        byte[] index = index(tracks, chunks, head, created);
        try (FileChannel out = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            all(out, ByteBuffer.wrap(type));
            all(out, ByteBuffer.wrap(index));
            all(out, ByteBuffer.wrap(join(ints((int) body + 8), ascii("mdat"))));
            for (Chunk chunk : chunks) {
                List<Sample> samples = tracks.get(chunk.track()).samples();
                for (int i = chunk.first(); i < chunk.first() + chunk.count(); i++) {
                    Sample s = samples.get(i);
                    all(out, s.source().slice(s.offset(), s.size()));
                }
            }
            out.force(true);
        }
    }

    private static void all(FileChannel out, ByteBuffer bytes) throws IOException {
        while (bytes.hasRemaining()) {
            out.write(bytes);
        }
    }

    private static void chunks(int number, Track track, List<Chunk> out) {
        long time = 0;
        long began = 0;
        int first = 0;
        int n = track.samples().size();
        for (int i = 0; i < n; i++) {
            time += track.samples().get(i).duration();
            if (time - began >= track.scale() || i == n - 1) {
                out.add(new Chunk(number, first, i + 1 - first, (double) began / track.scale()));
                first = i + 1;
                began = time;
            }
        }
    }

    private static byte[] index(List<Track> tracks, List<Chunk> chunks, int body, long created) {
        int when = (int) (created / 1000 + EPOCH);
        int[] places = new int[chunks.size()];
        int at = body;
        for (int i = 0; i < places.length; i++) {
            places[i] = at;
            Chunk c = chunks.get(i);
            for (int k = c.first(); k < c.first() + c.count(); k++) {
                at += tracks.get(c.track()).samples().get(k).size();
            }
        }
        long longest = 0;
        List<byte[]> parts = new ArrayList<>();
        for (int t = 0; t < tracks.size(); t++) {
            Track track = tracks.get(t);
            int length = (int) (track.duration() * MOVIE_SCALE / track.scale());
            longest = Math.max(longest, length);
            parts.add(trackBox(t, track, chunks, places, length, when));
        }
        parts.add(0, box("mvhd", ints(0, when, when, MOVIE_SCALE, (int) longest, 0x10000, 0x1000000, 0, 0), MATRIX,
                new byte[24], ints(tracks.size() + 1)));
        return box("moov", parts.toArray(byte[][]::new));
    }

    private static final byte[] MATRIX = ints(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000);

    private static byte[] trackBox(int number, Track track, List<Chunk> chunks, int[] places, int length, int when) {
        boolean video = VIDEO.equals(track.kind());
        List<Sample> samples = track.samples();
        ByteBuffer sizes = ByteBuffer.allocate(12 + samples.size() * 4).putInt(0).putInt(0).putInt(samples.size());
        List<Integer> keys = new ArrayList<>();
        List<int[]> times = new ArrayList<>();
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            sizes.putInt(s.size());
            if (s.key()) {
                keys.add(i + 1);
            }
            int[] last = times.isEmpty() ? null : times.get(times.size() - 1);
            if (last != null && last[1] == s.duration()) {
                last[0]++;
            } else {
                times.add(new int[]{1, s.duration()});
            }
        }
        List<Integer> offsets = new ArrayList<>();
        List<int[]> runs = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            if (chunks.get(i).track() == number) {
                offsets.add(places[i]);
                runs.add(new int[]{offsets.size(), chunks.get(i).count(), 1});
            }
        }
        List<byte[]> table = new ArrayList<>(List.of(track.description(), box("stts", ints(0, times.size()), flat(times)),
                box("stsc", ints(0, runs.size()), flat(runs)), box("stsz", sizes.array()),
                box("stco", ints(0, offsets.size()), flat(offsets.stream().map(o -> new int[]{o}).toList()))));
        if (keys.size() < samples.size()) {
            table.add(box("stss", ints(0, keys.size()), flat(keys.stream().map(k -> new int[]{k}).toList())));
        }
        byte[] about = video ? box("vmhd", ints(1, 0, 0)) : box("smhd", ints(0, 0));
        byte[] source = box("dinf", box("dref", ints(0, 1), box("url ", ints(1))));
        byte[] handler = box("hdlr", ints(0, 0), ascii(track.kind()), ints(0, 0, 0), ascii(video ? "Video\0" : "Sound\0"));
        return box("trak",
                box("tkhd", ints(3, when, when, number + 1, 0, length, 0, 0, 0, video ? 0 : 0x1000000), MATRIX,
                        ints(track.width() << 16, track.height() << 16)),
                box("mdia", box("mdhd", ints(0, when, when, track.scale(), (int) track.duration(), 0x55c40000)), handler,
                        box("minf", about, source, box("stbl", table.toArray(byte[][]::new)))));
    }

    private static byte[] box(String name, byte[]... parts) {
        byte[] body = join(parts);
        return join(ints(body.length + 8), ascii(name), body);
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static byte[] ints(int... values) {
        ByteBuffer out = ByteBuffer.allocate(values.length * 4);
        for (int v : values) {
            out.putInt(v);
        }
        return out.array();
    }

    private static byte[] flat(List<int[]> rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int[] row : rows) {
            out.writeBytes(ints(row));
        }
        return out.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }
}
