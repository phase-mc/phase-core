package dev.phasecore.combat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Keeps the friend list and friends.json in step: read at start, read again when the file changed (checked on the
 * client tick, at most every 2 s, no thread of its own), written atomically with a newer {@code updatedAt} whenever a
 * friend is added or removed in game. Free of game classes.
 */
public final class FriendsSync {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    /** 2 s at 20 ticks a second. */
    static final int POLL_TICKS = 40;

    private final Path file;
    private final FriendList list;
    private final LongSupplier clock;
    private long modified = Long.MIN_VALUE;
    private long size = -1L;
    private long updatedAt;
    private int pollTicks;

    public FriendsSync(Path file, FriendList list, LongSupplier clock) {
        this.file = file;
        this.list = list;
        this.clock = clock;
    }

    /**
     * At start: moves the friends config.json kept up to schema 9 into friends.json, then reads the file and starts
     * writing every change. Returns true when the old list was taken over, so config.json may forget it.
     */
    public boolean start(List<FriendList.Entry> legacy) {
        boolean moved = migrate(legacy);
        reload();
        list.onChange(this::save);
        return moved;
    }

    /**
     * The move of schema 10: without friends.json the old list becomes the file. When the launcher already wrote one,
     * friends it does not have yet are added, so nobody marked in game before the update is lost.
     */
    boolean migrate(List<FriendList.Entry> legacy) {
        if (legacy == null || legacy.isEmpty()) {
            return true;
        }
        FriendList merged = new FriendList();
        FriendsFile.Data existing = FriendsFile.read(file).orElse(null);
        if (existing != null) {
            merged.load(existing.friends());
            int before = merged.size();
            for (FriendList.Entry e : legacy) {
                if (e != null && FriendList.validName(e.name) && !merged.contains(e.name)) {
                    merged.add(e.name, uuid(e.uuid));
                }
            }
            if (merged.size() == before) {
                return true;
            }
        } else {
            merged.load(legacy);
            if (merged.size() == 0) {
                return true;
            }
        }
        try {
            long stamp = Math.max(clock.getAsLong(), existing == null ? 0L : existing.updatedAt() + 1);
            FriendsFile.write(file, merged.export(), stamp);
            return true;
        } catch (IOException e) {
            LOGGER.warn("Phase Core: could not move the friends into {}: {}", file, e.getMessage());
            return false;
        }
    }

    private static java.util.UUID uuid(String text) {
        String clean = FriendList.cleanUuid(text);
        return clean == null ? null : java.util.UUID.fromString(clean);
    }

    /** Called every client tick; looks at the file every 2 s and reads it when someone else changed it. */
    public void tick() {
        if (++pollTicks < POLL_TICKS) {
            return;
        }
        pollTicks = 0;
        if (stamp() != modified || sizeOf() != size) {
            reload();
        }
    }

    /** Reads the file into the list; a missing or broken file leaves the list as it is. */
    void reload() {
        modified = stamp();
        size = sizeOf();
        FriendsFile.read(file).ifPresent(data -> {
            updatedAt = data.updatedAt();
            list.load(data.friends());
        });
    }

    /** A friend was added or removed in game. */
    void save() {
        updatedAt = Math.max(clock.getAsLong(), updatedAt + 1);
        try {
            FriendsFile.write(file, list.export(), updatedAt);
        } catch (IOException e) {
            LOGGER.warn("Phase Core: could not write {}: {}", file, e.getMessage());
        }
        // our own write is no change from outside
        modified = stamp();
        size = sizeOf();
    }

    public long updatedAt() {
        return updatedAt;
    }

    private long stamp() {
        try {
            return Files.isRegularFile(file) ? Files.getLastModifiedTime(file).toMillis() : -1L;
        } catch (IOException e) {
            return -1L;
        }
    }

    private long sizeOf() {
        try {
            return Files.isRegularFile(file) ? Files.size(file) : -1L;
        } catch (IOException e) {
            return -1L;
        }
    }
}
