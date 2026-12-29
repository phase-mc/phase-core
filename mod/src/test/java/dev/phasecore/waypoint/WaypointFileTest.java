package dev.phasecore.waypoint;

import dev.phasecore.ui.core.Colors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The files of the marked places and the list behind them. */
class WaypointFileTest {
    private static final String OVERWORLD = "minecraft:overworld";

    private static Waypoint mark(String name, int x) {
        return new Waypoint(name, x, 64, -20, OVERWORLD, Colors.ICE, true, 5);
    }

    @Test
    void aWorldComesBackAsItWasWritten() {
        WaypointList list = new WaypointList();
        list.add(mark("Дом «у реки» 🏠", -120));
        list.add(mark("Mine", 8).withVisible(false).withColor(Colors.CORAL));
        list.setDeath(new DeathPoint(1, -70, 3, "minecraft:the_nether", 9));
        WaypointList back = WaypointFile.parseWorld(WaypointFile.world(list)).orElseThrow();
        assertEquals(list.marks(), back.marks());
        assertEquals(list.death(), back.death());
    }

    @Test
    void brokenEntriesAreSkippedOneByOne() {
        String at = "\"x\":1,\"y\":2,\"z\":3,\"dimension\":\"minecraft:overworld\"";
        String json = "{\"schema\":1,\"marks\":[5,null,{},{\"name\":\"no place\"},{\"name\":\"  \"," + at + "},"
                + "{\"name\":\"far\",\"x\":1e12,\"y\":2,\"z\":3,\"dimension\":\"minecraft:overworld\"},"
                + "{\"name\":\"odd\",\"x\":1,\"y\":2,\"z\":3,\"dimension\":\"../up\"},"
                + "{\"name\":\"§cgood\\n\"," + at + ",\"color\":\"nonsense\",\"visible\":\"yes\"}],\"death\":{\"x\":1}}";
        WaypointList list = WaypointFile.parseWorld(json).orElseThrow();
        assertEquals(List.of(new Waypoint("cgood", 1, 2, 3, OVERWORLD, Colors.SUN, true, 0)), list.marks());
        assertNull(list.death());
        for (String bad : new String[]{"", "[]", "{", "null", "{}", "{\"schema\":2,\"marks\":[]}"}) {
            assertEquals(Optional.empty(), WaypointFile.parseWorld(bad).map(WaypointList::marks), bad);
        }
    }

    @Test
    void namesAreCleanedAndCut() {
        assertEquals("a b", Waypoint.cleanName("  a b\t"));
        assertNull(Waypoint.cleanName("\n § "));
        assertNull(Waypoint.cleanName(null));
        assertEquals(Waypoint.MAX_NAME, Waypoint.cleanName("🏠".repeat(50)).codePointCount(0, Waypoint.MAX_NAME * 2));
    }

    @Test
    void theListIsBoundedAndFindsMarksByIdentity() {
        WaypointList list = new WaypointList();
        Waypoint a = mark("same", 1);
        Waypoint b = mark("same", 1);
        list.add(a);
        list.add(b);
        assertEquals(1, list.remove(b));
        assertSame(a, list.marks().get(0));
        assertEquals(-1, list.remove(b));
        assertFalse(list.replace(b, a));
        assertTrue(list.insert(9, b));
        while (list.marks().size() < WaypointList.MAX) {
            assertTrue(list.add(mark("m", 2)));
        }
        assertFalse(list.add(mark("m", 2)));
    }

    @Test
    void automaticNamesTakeTheFirstFreeNumber() {
        WaypointList list = new WaypointList();
        assertEquals(1, list.nextNumber("Mark %s"));
        list.add(mark("Mark 1", 0));
        list.add(mark("mark 3", 0));
        assertEquals(2, list.nextNumber("Mark %s"));
    }

    @Test
    void aWorldKeepsItsMarksInItsOwnFolder(@TempDir Path dir) throws Exception {
        Path world = Files.createDirectory(dir.resolve("world"));
        WaypointStore store = new WaypointStore(dir.resolve("servers.json"));
        store.openWorld(world);
        store.list().add(mark("Home", 1));
        store.save();
        assertTrue(Files.isRegularFile(world.resolve("phase-core/waypoints.json")));
        assertFalse(Files.exists(dir.resolve("servers.json")));
        store.close();
        assertTrue(store.list().isEmpty());
        store.save();
        store.openWorld(world);
        assertEquals("Home", store.list().marks().get(0).name());
        // a deleted world is not brought back to life as a folder with one file
        store.openWorld(dir.resolve("gone"));
        store.list().add(mark("x", 1));
        assertThrows(IOException.class, store::save);
        assertFalse(Files.exists(dir.resolve("gone")));
    }

    @Test
    void serversShareOneFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("waypoints.json");
        WaypointStore store = new WaypointStore(file);
        store.openServer("a.example.com");
        store.list().add(mark("A", 1));
        store.save();
        store.openServer("b.example.com");
        assertTrue(store.list().isEmpty());
        store.list().add(mark("B", 1));
        store.save();
        store.openServer("a.example.com");
        assertEquals("A", store.list().marks().get(0).name());
        store.list().remove(store.list().marks().get(0));
        store.save();
        assertEquals(List.of("b.example.com"), List.copyOf(WaypointFile.parseServers(Files.readString(file)).orElseThrow().keySet()));
        // a place without a name keeps nothing and touches no file
        String before = Files.readString(file);
        store.openServer(null);
        assertFalse(store.persistent());
        store.list().add(mark("C", 1));
        store.save();
        assertEquals(before, Files.readString(file));
    }

    @Test
    void aForeignFileIsSetAsideNotOverwritten(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("waypoints.json");
        Files.writeString(file, "{\"schema\":7}");
        WaypointStore store = new WaypointStore(file);
        store.openServer("a.example.com");
        assertEquals("{\"schema\":7}", Files.readString(file), "reading changes nothing");
        store.list().add(mark("A", 1));
        store.save();
        assertEquals("{\"schema\":7}", Files.readString(dir.resolve("waypoints.json.bak")));
        assertTrue(WaypointFile.parseServers(Files.readString(file)).orElseThrow().containsKey("a.example.com"));
    }

    @Test
    void oldServersWithoutMarksGoFirst() {
        Map<String, WaypointList> all = new LinkedHashMap<>();
        for (int i = 0; i < WaypointFile.MAX_WORLDS + 2; i++) {
            WaypointList list = new WaypointList();
            if (i == 0) {
                list.add(mark("kept", 1));
            } else {
                list.setDeath(new DeathPoint(1, 2, 3, OVERWORLD, i));
            }
            all.put("s" + i, list);
        }
        Map<String, WaypointList> back = WaypointFile.parseServers(WaypointFile.servers(all)).orElseThrow();
        assertEquals(WaypointFile.MAX_WORLDS, back.size());
        assertTrue(back.containsKey("s0"));
        assertFalse(back.containsKey("s1") || back.containsKey("s2"));
        assertTrue(back.containsKey("s3"));
    }
}
