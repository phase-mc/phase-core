package dev.phasecore.storage;

import dev.phasecore.config.ConfigIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps the remembered containers on disk: a world of one's own has them in its folder, so they travel with its copies
 * and go with it when it is deleted; every server has a file of its own in the config folder. Written off the game's
 * thread, a few seconds after a change and when the world is left. A file of another kind is set aside as {@code .bak},
 * never overwritten; one that is only out of reach for a moment (a virus scanner, a slow disk) is read later and joined
 * with what was seen since.
 */
public final class StorageStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final Path IN_WORLD = Path.of("phase-core", "chests.json");
    /** A change waits this long for the next ones. */
    private static final long WAIT_MS = 5000;
    private static final long LEAVE_MS = 3000;

    private final Path servers;
    private final ExecutorService disk = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Phase Core chests");
        t.setDaemon(true);
        return t;
    });
    private Path file;
    private Path world;
    private String key;
    private StorageList list = new StorageList();
    /** Whether the file on disk is not ours to overwrite; belongs to the opened file, also after it is left. */
    private AtomicBoolean foreign = new AtomicBoolean();
    /** The file is there but did not open yet; it is not written before it has been read. */
    private boolean unread;
    /** When the first change not written yet came, 0 with everything written. */
    private long changedAt;
    private long triedAt;
    private Future<?> writing;
    /** Set when the opened file could not be written; belongs to it like {@link #foreign}. */
    private AtomicBoolean redo = new AtomicBoolean();
    /** The player and the log hear of a trouble with the opened file once, however often it is tried again. */
    private AtomicBoolean told = new AtomicBoolean();
    private volatile boolean failed;

    /** @param servers the folder for the files of servers */
    public StorageStore(Path servers) {
        this.servers = servers;
    }

    public StorageList list() {
        return list;
    }

    public void openWorld(Path folder) {
        close();
        world = folder;
        file = folder.resolve(IN_WORLD);
        read();
    }

    /** A null key is a place without a name: its containers are remembered until the player leaves. */
    public void openServer(String name) {
        close();
        if (name == null) {
            return;
        }
        key = name;
        file = servers.resolve(fileName(name));
        read();
    }

    /** Addresses hold characters a file name may not, so the file is named after their digest. */
    static String fileName(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12) + ".json";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Reads what was remembered before, under what was seen while the file was out of reach. */
    private void read() {
        unread = false;
        if (writing != null && !writing.isDone()) {
            // the last visit is still on its way to the disk
            unread = true;
            return;
        }
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= MAX_BYTES) {
                StorageList read = StorageFile.parse(Files.readString(file, StandardCharsets.UTF_8), key).orElse(null);
                if (read != null) {
                    list.restore(read.all());
                    return;
                }
            }
            strange();
        } catch (MalformedInputException e) {
            strange();
        } catch (IOException e) {
            trouble(told, "could not read the remembered chests", e);
            unread = true;
        }
    }

    private void strange() {
        foreign.set(true);
        LOGGER.warn("Phase Core: {} is no memory of chests and will be set aside", file);
    }

    private void trouble(AtomicBoolean known, String what, Exception e) {
        if (!known.getAndSet(true)) {
            LOGGER.warn("Phase Core: {}", what, e);
            failed = true;
        }
    }

    public void changed(long now) {
        if (changedAt == 0) {
            changedAt = now;
        }
    }

    public void tick(long now) {
        if (redo.getAndSet(false) && changedAt == 0) {
            changedAt = now;
        }
        if (unread && now - triedAt >= WAIT_MS) {
            triedAt = now;
            read();
        }
        if (changedAt != 0 && now - changedAt >= WAIT_MS && !unread) {
            write();
        }
    }

    /** True once after a write that did not work. */
    public boolean takeFailure() {
        boolean was = failed;
        failed = false;
        return was;
    }

    private void write() {
        if (file != null && unread) {
            read();
            if (unread) {
                // stays to be written
                return;
            }
        }
        changedAt = 0;
        if (file == null) {
            return;
        }
        Path to = file;
        Path in = world;
        String name = key;
        AtomicBoolean aside = foreign;
        AtomicBoolean again = redo;
        AtomicBoolean known = told;
        List<Storage> all = List.copyOf(list.all());
        writing = disk.submit(() -> {
            try {
                if (in != null && !Files.isDirectory(in)) {
                    throw new IOException("The world folder is gone");
                }
                if (aside.get()) {
                    Files.move(to, free(to));
                    aside.set(false);
                }
                ConfigIO.writeAtomic(to, fitting(name, all));
            } catch (IOException | RuntimeException e) {
                trouble(known, "could not save the remembered chests", e);
                again.set(true);
            }
        });
    }

    /** Never more than can be read back: without the half seen longest ago while it is too much. */
    private static String fitting(String name, List<Storage> all) {
        String text = StorageFile.write(name, all);
        while (text.length() > MAX_BYTES / 3 && all.size() > 1) {
            all = all.subList(all.size() / 2, all.size());
            text = StorageFile.write(name, all);
        }
        return text;
    }

    /** A name for the file set aside that is not taken yet. */
    private static Path free(Path file) {
        Path bak = file.resolveSibling(file.getFileName() + ".bak");
        for (int i = 2; Files.exists(bak, LinkOption.NOFOLLOW_LINKS); i++) {
            bak = file.resolveSibling(file.getFileName() + ".bak" + i);
        }
        return bak;
    }

    /** Leaves the world with everything written: its folder may be copied or deleted right after. */
    public void close() {
        if (changedAt != 0) {
            write();
        }
        if (writing != null) {
            try {
                writing.get(LEAVE_MS, TimeUnit.MILLISECONDS);
                writing = null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException e) {
                LOGGER.warn("Phase Core: the remembered chests are still being written", e);
            }
        }
        if (unread && changedAt != 0) {
            LOGGER.warn("Phase Core: what was seen in chests is not saved, {} could not be read", file);
        }
        changedAt = 0;
        triedAt = 0;
        file = null;
        world = null;
        key = null;
        unread = false;
        redo = new AtomicBoolean();
        told = new AtomicBoolean();
        foreign = new AtomicBoolean();
        list = new StorageList();
    }
}
