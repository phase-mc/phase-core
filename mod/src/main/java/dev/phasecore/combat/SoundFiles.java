package dev.phasecore.combat;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The player's own sounds: {@code .ogg} files dropped into {@code config/phase-core/sounds/hit/} and {@code .../kill/}.
 * Only plain file names in that very folder count (no paths, no links, nothing hidden), up to {@link #MAX_BYTES}.
 * Free of game classes, so it is unit tested.
 */
public final class SoundFiles {
    public static final long MAX_BYTES = 1024 * 1024;
    /** The name before {@code .ogg}: up to this many characters, as in the contract. */
    public static final int MAX_STEM = 64;
    public static final int MAX_NAME = MAX_STEM + 4;
    /** A folder with more files is cut at this many, sorted by name (the launcher adds no more than this). */
    public static final int MAX_FILES = 32;

    private SoundFiles() {
    }

    /**
     * The contract's name, the same rule the launcher checks: {@code [A-Za-z0-9 _.-]{1,64}.ogg}, the part before
     * {@code .ogg} neither starting nor ending with a dot or a space, without {@code ..} and not a Windows device name.
     */
    public static boolean validName(String name) {
        if (name == null || !name.endsWith(".ogg")) {
            return false;
        }
        String stem = name.substring(0, name.length() - 4);
        if (stem.isEmpty() || stem.length() > MAX_STEM || stem.contains("..")
                || stem.startsWith(".") || stem.startsWith(" ") || stem.endsWith(".") || stem.endsWith(" ")) {
            return false;
        }
        for (int i = 0; i < stem.length(); i++) {
            char c = stem.charAt(i);
            boolean ok = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || " _.-".indexOf(c) >= 0;
            if (!ok) {
                return false;
            }
        }
        String lower = stem.toLowerCase(Locale.ROOT);
        boolean device = lower.equals("con") || lower.equals("prn") || lower.equals("aux") || lower.equals("nul")
                || (lower.startsWith("com") || lower.startsWith("lpt")) && lower.length() == 4
                && Character.isDigit(lower.charAt(3));
        return !device;
    }

    /** The file of a name inside the folder, or null when the name would leave it or is not a sound file. */
    public static Path resolve(Path folder, String name) {
        if (!validName(name)) {
            return null;
        }
        Path base = folder.toAbsolutePath().normalize();
        Path file = base.resolve(name).normalize();
        return file.getParent() != null && file.getParent().equals(base) ? file : null;
    }

    /** Whether a found file may be played: a valid name, a regular file (not a link) and not too large. */
    public static boolean usable(Path folder, String name) {
        Path file = resolve(folder, name);
        if (file == null || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try {
            long size = Files.size(file);
            return size > 0 && size <= MAX_BYTES;
        } catch (IOException e) {
            return false;
        }
    }

    /** Names of usable sounds in the folder, sorted; an empty list when the folder is missing. */
    public static List<String> list(Path folder) {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            return out;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path p : files) {
                String name = p.getFileName().toString();
                if (usable(folder, name)) {
                    out.add(name);
                }
            }
        } catch (IOException | SecurityException e) {
            return out;
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out.size() > MAX_FILES ? new ArrayList<>(out.subList(0, MAX_FILES)) : out;
    }

    /**
     * A resource path for the sound system: lower-case letters, digits and "/" only, hashed from the name, so any file name
     * gives a valid identifier. Changed files get a new path through the stamp, so the game never plays a stale copy.
     */
    public static String key(String kind, String name, long stamp) {
        long h = 1125899906842597L;
        for (int i = 0; i < name.length(); i++) {
            h = 31 * h + name.charAt(i);
        }
        h = 31 * h + stamp;
        return "user/" + kind + "/" + Long.toHexString(h & Long.MAX_VALUE);
    }
}
