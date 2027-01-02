package dev.phasecore.storage;

import dev.phasecore.search.SearchText;
import dev.phasecore.storage.Storage.Spot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** What is remembered of the opened containers: the list, the search in it and its files. */
class StorageTest {
    private static final String WORLD = "minecraft:overworld";
    private static final String CHEST = "minecraft:chest";

    private static StoredItem item(String id, int count, String text) {
        return new StoredItem("minecraft:" + id, count, null, SearchText.normalize(text), null);
    }

    private static Storage chest(int x, long seen, StoredItem... items) {
        return Storage.of(new Spot(x, 64, 0), null, WORLD, CHEST, null, seen, List.of(items));
    }

    /** The names of a Russian game. */
    private static String name(String id) {
        return switch (id) {
            case "minecraft:diamond" -> "Алмаз";
            case "minecraft:diamond_pickaxe" -> "Алмазная кирка";
            case "minecraft:diamond_ore" -> "Алмазная руда";
            case "minecraft:dirt" -> "Земля";
            default -> id;
        };
    }

    private static List<StorageList.Hit> find(StorageList list, String query) {
        return list.find(SearchText.of(query), query, s -> true, StorageTest::name);
    }

    @Test
    void equalStacksBecomeOne() {
        Storage s = chest(0, 1, item("diamond", 64, "a"), item("dirt", 3, "b"), item("diamond", 8, "a"), item("diamond", 1, "other"));
        assertEquals(List.of(item("diamond", 72, "a"), item("dirt", 3, "b"), item("diamond", 1, "other")), s.items());
    }

    @Test
    void bothHalvesAreOneChest() {
        StorageList list = new StorageList();
        Spot a = new Spot(5, 64, 0);
        Spot b = new Spot(6, 64, 0);
        list.put(Storage.of(b, a, WORLD, CHEST, null, 1, List.of(item("dirt", 1, "x"))));
        assertEquals(a, list.all().get(0).at());
        assertEquals(6.0, list.all().get(0).centerX());
        assertTrue(list.all().get(0).covers(b, WORLD));
        list.put(Storage.of(a, b, WORLD, CHEST, null, 2, List.of()));
        assertEquals(1, list.all().size());
        // one half was broken: the single chest takes the place of the double one
        list.put(Storage.of(b, null, WORLD, CHEST, null, 3, List.of()));
        assertEquals(1, list.all().size());
        // the same place of another dimension is another chest
        list.put(Storage.of(b, null, "minecraft:the_nether", CHEST, null, 4, List.of()));
        assertEquals(2, list.all().size());
        assertNull(list.at(a, WORLD));
        assertEquals(3, list.at(b, WORLD).seen());
    }

    @Test
    void oneEnderChestForAWorld() {
        StorageList list = new StorageList();
        list.put(Storage.of(new Spot(0, 1, 0), null, WORLD, Storage.ENDER_CHEST, null, 1, List.of()));
        list.put(Storage.of(new Spot(90, 1, 0), null, "minecraft:the_end", Storage.ENDER_CHEST, null, 2, List.of()));
        assertEquals(1, list.all().size());
        assertEquals(2, list.all().get(0).seen());
    }

    @Test
    void theOldestIsForgottenFirst() {
        StorageList list = new StorageList();
        for (int i = 0; i < StorageList.MAX + 5; i++) {
            list.put(chest(i, i));
        }
        assertEquals(StorageList.MAX, list.all().size());
        assertEquals(5, list.all().get(0).seen());
        // seen again: no longer the oldest
        list.put(chest(5, 9999));
        list.put(chest(-1, 10000));
        assertEquals(9999, list.at(new Spot(5, 64, 0), WORLD).seen());
        assertNull(list.at(new Spot(6, 64, 0), WORLD));
        assertEquals(7, list.all().get(0).seen());
    }

    @Test
    void forgottenComesBackUnlessSeenAnew() {
        StorageList list = new StorageList();
        Storage a = chest(1, 1);
        Storage b = chest(2, 2);
        list.put(a);
        list.put(b);
        assertTrue(list.remove(List.of(a, b)));
        assertFalse(list.remove(List.of(a)));
        Storage newer = chest(2, 7);
        list.put(newer);
        list.restore(List.of(a, b));
        assertEquals(List.of(a, newer), list.all());
    }

    @Test
    void theNamedThingGoesBeforeItsKin() {
        StorageList list = new StorageList();
        StoredItem dirt = item("dirt", 64, "Земля\nalmaz");
        StoredItem book = item("enchanted_book", 1, "Книга\nдля алмаз вещей");
        list.put(chest(1, 1, dirt, book, item("diamond_ore", 30, ""), item("diamond_pickaxe", 1, ""), item("diamond", 12, "")));
        list.put(chest(2, 2, dirt));
        List<StorageList.Hit> hits = find(list, "Алмаз");
        assertEquals(1, hits.size());
        assertEquals(List.of("minecraft:diamond", "minecraft:diamond_ore", "minecraft:diamond_pickaxe", "minecraft:enchanted_book"),
                hits.get(0).items().stream().map(StoredItem::id).toList());
        assertEquals(12, hits.get(0).count());
        assertEquals(List.of(), find(list, "  "));
        assertEquals(List.of(), find(list, "изумруд"));
        // left out as its chest is known to be gone
        assertEquals(List.of(), list.find(SearchText.of("алмаз"), "алмаз", s -> false, StorageTest::name));
    }

    @Test
    void boxesCountTogetherWithTheChest() {
        StorageList list = new StorageList();
        list.put(chest(1, 1, item("diamond", 5, "t"), new StoredItem("minecraft:diamond", 64, null, "t", "Склад"),
                new StoredItem("minecraft:diamond", 1, "Мой алмаз", "t", null)));
        StorageList.Hit hit = find(list, "алмаз").get(0);
        assertEquals(3, hit.items().size());
        assertEquals(69, hit.count());
        assertEquals("Склад", hit.box());
        assertTrue(hit.spread());
        assertFalse(find(list, "мой").get(0).spread());
    }

    @Test
    void aFileComesBackAsItWasWritten() {
        StorageList list = new StorageList();
        list.put(Storage.of(new Spot(-3, -60, 7), new Spot(-4, -60, 7), WORLD, CHEST, "Руда «у реки»", 5, List.of(
                item("diamond", 12, "Алмаз\nminecraft:diamond"), new StoredItem("minecraft:dirt", 1, "Моя", "земля", "Ящик"))));
        list.put(chest(9, 6));
        assertEquals(list.all(), StorageFile.parse(StorageFile.write(null, list.all()), null).orElseThrow().all());
        String server = StorageFile.write("mc.example.net", list.all());
        assertEquals(list.all(), StorageFile.parse(server, "mc.example.net").orElseThrow().all());
        assertEquals(Optional.empty(), StorageFile.parse(server, "mc.example.com").map(StorageList::all));
    }

    @Test
    void brokenEntriesAreSkippedOneByOne() {
        String json = "{\"schema\":1,\"texts\":[\"minecraft:overworld\",\"minecraft:chest\",\"minecraft:diamond\",\"t\",7,\"Bad Id\"],\"chests\":["
                + "5,null,{},{\"at\":[1,2],\"dimension\":0,\"block\":1},{\"at\":[1,2,1e12],\"dimension\":0,\"block\":1},"
                + "{\"at\":[1,2,3],\"dimension\":99,\"block\":1},{\"at\":[1,2,3],\"dimension\":0,\"block\":5},"
                + "{\"at\":[1,2,3],\"other\":\"x\",\"dimension\":0,\"block\":1},"
                + "{\"at\":[1,2,3],\"dimension\":0,\"block\":1,\"name\":\" §\\n\",\"seen\":\"x\",\"items\":"
                + "[7,[],[2,0,3,-1,-1],[2,-4,3,-1,-1],[2,5,4,-1,-1],[5,5,3,-1,-1],[2,5,3,-1,-1],[2,1e300,3,-1,-1]]}]}";
        List<Storage> all = StorageFile.parse(json, null).orElseThrow().all();
        assertEquals(List.of(Storage.of(new Spot(1, 2, 3), null, WORLD, CHEST, null, 0, List.of(new StoredItem("minecraft:diamond", 5, null, "t", null)))), all);
        for (String bad : new String[]{"", "[]", "{", "null", "{}", "{\"schema\":2,\"chests\":[]}"}) {
            assertEquals(Optional.empty(), StorageFile.parse(bad, null).map(StorageList::all), bad);
        }
    }

    @Test
    void namesAreOneCleanLine() {
        assertEquals("aРуда", StorageFile.name(" §aРуда\n"));
        assertNull(StorageFile.name(" § "));
        assertNull(StorageFile.name(null));
        assertEquals(100, StorageFile.name("x".repeat(500)).length());
    }

    @Test
    void everyPlaceHasItsOwnFile(@TempDir Path dir) throws Exception {
        Path world = Files.createDirectory(dir.resolve("world"));
        Path servers = dir.resolve("chests");
        StorageStore store = new StorageStore(servers);
        store.openWorld(world);
        store.list().put(chest(1, 1, item("dirt", 1, "x")));
        store.changed(100);
        store.tick(200);
        assertFalse(Files.exists(world.resolve("phase-core/chests.json")), "waits for more changes");
        store.openServer("mc.example.net");
        assertTrue(Files.exists(world.resolve("phase-core/chests.json")), "written on leaving");
        assertTrue(store.list().isEmpty());
        store.list().put(chest(2, 2));
        store.changed(100);
        store.openServer("mc.example.com:25570");
        assertTrue(store.list().isEmpty());
        store.openServer("mc.example.net");
        assertEquals(List.of(chest(2, 2)), store.list().all());
        store.openServer(null);
        store.list().put(chest(3, 3));
        store.changed(100);
        store.close();
        try (Stream<Path> files = Files.list(servers)) {
            assertEquals(List.of(StorageStore.fileName("mc.example.net")), files.map(f -> f.getFileName().toString()).toList());
        }
        assertFalse(store.takeFailure());
    }

    @Test
    void aFileOfAnotherKindIsSetAside(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("phase-core/chests.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"schema\":9}");
        StorageStore store = new StorageStore(dir);
        store.openWorld(dir);
        store.close();
        assertEquals("{\"schema\":9}", Files.readString(file), "untouched while nothing changed");
        store.openWorld(dir);
        for (int i = 1; i <= 2; i++) {
            store.list().put(chest(i, i));
            store.changed(1);
            store.tick(1_000_000);
        }
        store.close();
        assertEquals("{\"schema\":9}", Files.readString(file.resolveSibling("chests.json.bak")));
        assertEquals(2, StorageFile.parse(Files.readString(file), null).orElseThrow().all().size());
    }

    @Test
    void aDeletedWorldIsNotBroughtBack(@TempDir Path dir) throws Exception {
        Path world = Files.createDirectory(dir.resolve("world"));
        StorageStore store = new StorageStore(dir);
        store.openWorld(world);
        store.list().put(chest(1, 1));
        store.changed(1);
        Files.delete(world);
        store.close();
        assertFalse(Files.exists(world));
        assertTrue(store.takeFailure());
        assertFalse(store.takeFailure());
    }

    @Test
    void asideFilesAreAllKept(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("phase-core/chests.json");
        Files.createDirectories(file.getParent());
        for (String old : new String[]{"first", "second"}) {
            Files.writeString(file, old);
            StorageStore store = new StorageStore(dir);
            store.openWorld(dir);
            store.list().put(chest(1, 1));
            store.changed(1);
            store.close();
        }
        assertEquals("first", Files.readString(file.resolveSibling("chests.json.bak")));
        assertEquals("second", Files.readString(file.resolveSibling("chests.json.bak2")));
    }

    /** Another program holds the file while the world is entered: nothing of it is lost. */
    @Test
    void aFileOutOfReachIsReadLater(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("phase-core/chests.json");
        Files.createDirectories(file.getParent());
        String before = StorageFile.write(null, List.of(chest(1, 1), chest(2, 2)));
        Files.writeString(file, before);
        StorageStore store = new StorageStore(dir);
        try (FileChannel held = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            FileLock lock = held.lock();
            // only Windows keeps others from reading a locked file
            assumeTrue(unreadable(file));
            store.openWorld(dir);
            store.list().put(chest(2, 9));
            store.changed(1);
            store.tick(1_000_000);
            assertTrue(store.takeFailure());
            store.tick(2_000_000);
            assertFalse(store.takeFailure(), "told once");
            lock.release();
        }
        assertEquals(before, Files.readString(file));
        // read by itself, without another change, and the change from before is not lost
        store.tick(3_000_000);
        assertEquals(List.of(chest(1, 1), chest(2, 9)), store.list().all());
        store.close();
        assertEquals(List.of(chest(1, 1), chest(2, 9)), StorageFile.parse(Files.readString(file), null).orElseThrow().all());
        assertFalse(Files.exists(file.resolveSibling("chests.json.bak")));
    }

    @Test
    void aFailedWriteIsTriedAgain(@TempDir Path dir) throws Exception {
        Path world = Files.createDirectory(dir.resolve("world"));
        Path folder = world.resolve("phase-core");
        // a file where the folder has to be
        Files.writeString(folder, "x");
        StorageStore store = new StorageStore(dir);
        store.openWorld(world);
        store.list().put(chest(1, 1));
        store.changed(1);
        store.tick(10_000);
        for (int i = 0; i < 200 && !store.takeFailure(); i++) {
            Thread.sleep(10);
        }
        Files.delete(folder);
        store.tick(20_000);
        store.close();
        assertEquals(List.of(chest(1, 1)), StorageFile.parse(Files.readString(folder.resolve("chests.json")), null).orElseThrow().all());
    }

    private static boolean unreadable(Path file) {
        try {
            Files.readString(file);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    /** A full memory stays quick to search and small enough to read back. */
    @Test
    void aFullMemoryFitsItsFile() {
        List<Storage> all = new ArrayList<>();
        for (int i = 0; i < StorageList.MAX; i++) {
            StoredItem[] items = new StoredItem[54];
            for (int k = 0; k < items.length; k++) {
                items[k] = item("thing_" + (i + k) % 900, 64, "Предмет " + (i + k) % 900 + "\nminecraft:thing\nthing");
            }
            all.add(chest(i, i, items));
        }
        String json = StorageFile.write(null, all);
        assertTrue(json.length() < 8_000_000, "size " + json.length());
        long start = System.nanoTime();
        StorageList list = StorageFile.parse(json, null).orElseThrow();
        long parsed = System.nanoTime();
        List<StorageList.Hit> hits = list.find(SearchText.of("предмет 77"), "предмет 77", s -> true, id -> "Предмет " + id.replaceAll("\\D", ""));
        long searched = System.nanoTime();
        System.out.println("full memory: read " + (parsed - start) / 1_000_000 + " ms, searched " + (searched - parsed) / 1_000_000 + " ms");
        assertEquals(all, list.all());
        assertFalse(hits.isEmpty());
    }
}
