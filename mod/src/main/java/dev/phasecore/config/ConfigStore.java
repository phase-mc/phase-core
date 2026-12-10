package dev.phasecore.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The folder {@code config/phase-core/configs/}: one file per named config, written atomically. A file is skipped when
 * it is larger than 256 KB, not an object or of another {@code kind}; at most 100 are read. Ids are derived from the
 * name, so no text of the player ever becomes a path by itself. Free of game classes.
 */
public final class ConfigStore {
    public static final long MAX_BYTES = 256 * 1024;
    public static final int MAX_CONFIGS = 100;
    public static final int MAX_ID = 40;
    private static final Pattern ID = Pattern.compile("[a-z0-9-]{1," + MAX_ID + "}");
    private static final Map<Character, String> RU = Map.ofEntries(
            Map.entry('а', "a"), Map.entry('б', "b"), Map.entry('в', "v"), Map.entry('г', "g"), Map.entry('д', "d"),
            Map.entry('е', "e"), Map.entry('ё', "e"), Map.entry('ж', "zh"), Map.entry('з', "z"), Map.entry('и', "i"),
            Map.entry('й', "y"), Map.entry('к', "k"), Map.entry('л', "l"), Map.entry('м', "m"), Map.entry('н', "n"),
            Map.entry('о', "o"), Map.entry('п', "p"), Map.entry('р', "r"), Map.entry('с', "s"), Map.entry('т', "t"),
            Map.entry('у', "u"), Map.entry('ф', "f"), Map.entry('х', "kh"), Map.entry('ц', "ts"), Map.entry('ч', "ch"),
            Map.entry('ш', "sh"), Map.entry('щ', "shch"), Map.entry('ъ', ""), Map.entry('ы', "y"), Map.entry('ь', ""),
            Map.entry('э', "e"), Map.entry('ю', "yu"), Map.entry('я', "ya"));

    /** Thrown when the folder already holds {@value #MAX_CONFIGS} configs. */
    public static final class FullException extends IOException {
        public FullException() {
            super("configs folder is full");
        }
    }

    private final Path dir;

    public ConfigStore(Path dir) {
        this.dir = dir;
    }

    public Path dir() {
        return dir;
    }

    /** An id of a file the player may own: the pattern of the contract and not one of the built-ins. */
    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches() && !id.startsWith(NamedConfig.BUILT_IN_PREFIX);
    }

    /**
     * Id for a name: Latin letters and digits stay, Russian letters are spelled in Latin by the contract's table,
     * everything else becomes a dash; repeats get {@code -2}, {@code -3}… An id that would read {@code phase} or
     * {@code phase-…} gets {@code my-} in front. Same steps as the launcher, so both sides derive the same id.
     */
    public static String deriveId(String name, Predicate<String> taken) {
        StringBuilder b = new StringBuilder();
        for (char c : (name == null ? "" : name).toLowerCase(Locale.ROOT).toCharArray()) {
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                b.append(c);
            } else if (RU.containsKey(c)) {
                b.append(RU.get(c));
            } else {
                b.append('-');
            }
        }
        String base = trim(trim(b.toString().replaceAll("-+", "-"), Integer.MAX_VALUE), MAX_ID);
        if (base.isEmpty()) {
            base = "config";
        }
        if (base.equals("phase") || base.startsWith(NamedConfig.BUILT_IN_PREFIX)) {
            base = trim("my-" + base, MAX_ID);
        }
        if (!taken.test(base)) {
            return base;
        }
        for (int n = 2; ; n++) {
            String suffix = "-" + n;
            String id = trim(base, MAX_ID - suffix.length()) + suffix;
            if (!taken.test(id)) {
                return id;
            }
        }
    }

    private static String trim(String s, int max) {
        String t = s.length() > max ? s.substring(0, max) : s;
        int from = 0;
        int to = t.length();
        while (from < to && t.charAt(from) == '-') {
            from++;
        }
        while (to > from && t.charAt(to - 1) == '-') {
            to--;
        }
        return t.substring(from, to);
    }

    private Path file(String id) {
        return dir.resolve(id + ".json");
    }

    /** Whether an id is in use by any file, even a broken one, or by a built-in. */
    public boolean taken(String id) {
        return id.startsWith(NamedConfig.BUILT_IN_PREFIX) || Files.exists(file(id), LinkOption.NOFOLLOW_LINKS);
    }

    /** The player's configs, newest first; broken, oversized and foreign files are skipped. */
    public List<NamedConfig> list() {
        List<NamedConfig> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : stream) {
                files.add(p);
            }
        } catch (IOException e) {
            return out;
        }
        files.sort(Comparator.comparing(p -> p.getFileName().toString()));
        for (Path p : files) {
            if (out.size() >= MAX_CONFIGS) {
                break;
            }
            String fileName = p.getFileName().toString();
            read(fileName.substring(0, fileName.length() - ".json".length())).ifPresent(out::add);
        }
        out.sort(Comparator.comparingLong((NamedConfig c) -> c.updatedAt).reversed().thenComparing(c -> c.id));
        return out;
    }

    /** Number of files a new config would join; broken ones count too, they still take room in the folder. */
    private int count() {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int n = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
            for (Path ignored : stream) {
                n++;
            }
        } catch (IOException e) {
            return 0;
        }
        return n;
    }

    public Optional<NamedConfig> read(String id) {
        if (!validId(id)) {
            return Optional.empty();
        }
        Path p = file(id);
        try {
            if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) || Files.size(p) > MAX_BYTES) {
                return Optional.empty();
            }
            NamedConfig c = NamedConfig.parse(Files.readString(p, StandardCharsets.UTF_8));
            if (c == null) {
                return Optional.empty();
            }
            c.id = id;
            if (c.name.isEmpty()) {
                c.name = id;
            }
            return Optional.of(c);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * Writes a new file for the config under an id derived from its name; sets its id and times. The name must be
     * valid ({@link NamedConfig#validName}).
     */
    public NamedConfig saveAs(NamedConfig config, long now) throws IOException {
        if (!NamedConfig.validName(config.name)) {
            throw new IllegalArgumentException("bad config name");
        }
        if (count() >= MAX_CONFIGS) {
            throw new FullException();
        }
        NamedConfig c = config.copy();
        c.name = config.name.strip();
        c.id = deriveId(c.name, this::taken);
        c.builtIn = false;
        c.nameKey = null;
        c.createdAt = now;
        c.updatedAt = now;
        write(c);
        return c;
    }

    /** Rewrites an existing file of the player with new content; the name and the creation time stay. */
    public NamedConfig update(String id, NamedConfig content, long now) throws IOException {
        NamedConfig old = read(id).orElseThrow(() -> new IOException("no config " + id));
        NamedConfig c = content.copy();
        c.id = id;
        c.builtIn = false;
        c.nameKey = null;
        c.name = old.name;
        c.createdAt = old.createdAt > 0 ? old.createdAt : now;
        c.updatedAt = Math.max(now, old.updatedAt + 1);
        write(c);
        return c;
    }

    /** Gives a config a new name; its id and file stay. */
    public NamedConfig rename(String id, String name, long now) throws IOException {
        if (!NamedConfig.validName(name)) {
            throw new IllegalArgumentException("bad config name");
        }
        NamedConfig c = read(id).orElseThrow(() -> new IOException("no config " + id));
        c.name = name.strip();
        c.updatedAt = Math.max(now, c.updatedAt + 1);
        write(c);
        return c;
    }

    /** Removes one file of the player; false when there was none. */
    public boolean delete(String id) throws IOException {
        if (!validId(id)) {
            return false;
        }
        return Files.deleteIfExists(file(id));
    }

    private void write(NamedConfig c) throws IOException {
        if (!validId(c.id)) {
            throw new IOException("bad config id " + c.id);
        }
        Files.createDirectories(dir);
        ConfigIO.writeAtomic(file(c.id), c.toFileJson());
    }
}
