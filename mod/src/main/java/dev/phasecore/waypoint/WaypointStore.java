package dev.phasecore.waypoint;

import dev.phasecore.config.ConfigIO;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Reads and writes the marks of the world being played: a singleplayer world keeps them in its own folder, so they
 * travel with its copies and go with it when it is deleted; servers share one file in the config folder. A file that
 * cannot be read is set aside as {@code .bak} before the first write, never overwritten.
 */
public final class WaypointStore {
    /** 200 marks take some 50 KB. */
    private static final long MAX_BYTES = 16L * 1024 * 1024;
    private static final Path IN_WORLD = Path.of("phase-core", "waypoints.json");

    private final Path servers;
    private Path file;
    private Path world;
    private String key;
    private Map<String, WaypointList> all = new LinkedHashMap<>();
    private WaypointList list = new WaypointList();
    private boolean foreign;

    public WaypointStore(Path servers) {
        this.servers = servers;
    }

    public WaypointList list() {
        return list;
    }

    /** Whether changes are kept after leaving. */
    public boolean persistent() {
        return file != null;
    }

    public void openWorld(Path folder) {
        close();
        world = folder;
        file = folder.resolve(IN_WORLD);
        list = read(file).flatMap(this::parsedWorld).orElseGet(WaypointList::new);
    }

    /** A null key is a place without a name: its marks live until the player leaves. */
    public void openServer(String name) {
        close();
        if (name == null) {
            return;
        }
        key = name;
        file = servers;
        all = read(file).flatMap(this::parsedServers).orElseGet(LinkedHashMap::new);
        list = all.getOrDefault(key, list);
    }

    public void close() {
        file = null;
        world = null;
        key = null;
        foreign = false;
        all = new LinkedHashMap<>();
        list = new WaypointList();
    }

    private Optional<WaypointList> parsedWorld(String text) {
        Optional<WaypointList> parsed = WaypointFile.parseWorld(text);
        foreign = parsed.isEmpty();
        return parsed;
    }

    private Optional<Map<String, WaypointList>> parsedServers(String text) {
        Optional<Map<String, WaypointList>> parsed = WaypointFile.parseServers(text);
        foreign = parsed.isEmpty();
        return parsed;
    }

    private Optional<String> read(Path path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) <= MAX_BYTES) {
                return Optional.of(Files.readString(path, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            // set aside below, like any file that is not ours
        }
        foreign = true;
        return Optional.empty();
    }

    /** Writes the current list; the caller tells the player when it fails. */
    public void save() throws IOException {
        if (file == null) {
            return;
        }
        if (world != null && !Files.isDirectory(world)) {
            throw new IOException("The world folder is gone");
        }
        if (foreign) {
            Files.move(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
            foreign = false;
        }
        if (world != null) {
            ConfigIO.writeAtomic(file, WaypointFile.world(list));
        } else {
            // written last, so the list of the file goes from the server left alone longest to this one
            all.remove(key);
            all.put(key, list);
            ConfigIO.writeAtomic(file, WaypointFile.servers(all));
        }
    }
}
