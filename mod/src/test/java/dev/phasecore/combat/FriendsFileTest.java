package dev.phasecore.combat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** friends.json: the contract's checks, the round trip, the move from config.json and re-reading on change. */
class FriendsFileTest {
    private static final String UUID_A = "0f6d2b7e-1c1e-4c6b-9a1a-1f2e3d4c5b6a";

    @Test
    void namesAreCheckedAsTheContractSays() {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            many.append(",{\"name\":\"p_").append(i).append("\"}");
        }
        FriendsFile.Data d = FriendsFile.parse("{\"schema\":1,\"updatedAt\":1764790000000,\"extra\":true,\"friends\":["
                + "{\"name\":\"Alex\",\"uuid\":\"" + UUID_A + "\",\"note\":\"?\"},"
                + "{\"name\":\"alex\"},{\"name\":\"ab\"},{\"name\":\"bad name\"},{\"name\":\"seventeen_letters\"},"
                + "{\"name\":\"Kai\",\"uuid\":\"not-a-uuid\"},{\"name\":5},\"Steve\",{\"name\":\"Mia\",\"uuid\":null}"
                + many + "]}").orElseThrow();
        assertEquals(1764790000000L, d.updatedAt());
        assertEquals(FriendList.MAX, d.friends().size(), "at most 200");
        assertEquals("Alex", d.friends().get(0).name);
        assertEquals(UUID_A, d.friends().get(0).uuid);
        assertEquals("Kai", d.friends().get(1).name, "repeats in any case, short and odd names are skipped");
        assertNull(d.friends().get(1).uuid, "a broken UUID is forgotten, the name stays");
        assertEquals("Mia", d.friends().get(2).name);
        assertTrue(FriendsFile.parse("[]").isEmpty());
        assertTrue(FriendsFile.parse("{oops").isEmpty());
        assertTrue(FriendsFile.parse("{}").orElseThrow().friends().isEmpty());
    }

    @Test
    void theFileRoundTrips(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("friends.json");
        List<FriendList.Entry> friends = List.of(new FriendList.Entry("Alex", UUID_A), new FriendList.Entry("Kai", null));
        FriendsFile.write(file, friends, 42L);
        JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(1, o.get("schema").getAsInt());
        assertTrue(o.getAsJsonArray("friends").get(1).getAsJsonObject().get("uuid").isJsonNull(), "string or null, as typed");
        FriendsFile.Data back = FriendsFile.read(file).orElseThrow();
        assertEquals(42L, back.updatedAt());
        assertEquals(2, back.friends().size());
        assertEquals(UUID_A, back.friends().get(0).uuid);
        assertFalse(Files.exists(dir.resolve("friends.json.tmp")));
    }

    @Test
    void theOldListJoinsAFileTheLauncherAlreadyWrote(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("friends.json");
        FriendsFile.write(file, List.of(new FriendList.Entry("Alex", null)), 9000L);
        FriendList list = new FriendList();
        FriendsSync sync = new FriendsSync(file, list, () -> 100L);
        assertTrue(sync.start(List.of(new FriendList.Entry("alex", null), new FriendList.Entry("Steve", null))));
        assertEquals(2, list.size());
        FriendsFile.Data d = FriendsFile.read(file).orElseThrow();
        assertEquals(9001L, d.updatedAt(), "newer than the launcher's, so the launcher takes it");
        assertEquals("Alex", d.friends().get(0).name);

        FriendList fresh = new FriendList();
        assertTrue(new FriendsSync(dir.resolve("none.json"), fresh, () -> 1L).start(List.of()));
        assertFalse(Files.exists(dir.resolve("none.json")), "nothing to move, nothing written");
    }

    @Test
    void changesInGameAreWrittenAndChangesOutsideAreRead(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("friends.json");
        FriendsFile.write(file, List.of(new FriendList.Entry("Alex", null)), 500L);
        AtomicLong now = new AtomicLong(100L);
        FriendList list = new FriendList();
        FriendsSync sync = new FriendsSync(file, list, now::get);
        sync.start(null);
        assertTrue(list.contains("Alex"));

        list.add("Steve", UUID.fromString(UUID_A));
        FriendsFile.Data written = FriendsFile.read(file).orElseThrow();
        assertEquals(2, written.friends().size());
        assertEquals(501L, written.updatedAt(), "always newer than what was read");
        int version = list.version();
        for (int i = 0; i < FriendsSync.POLL_TICKS; i++) {
            sync.tick();
        }
        assertEquals(version, list.version(), "our own write is not read back");

        // the launcher (or a second game) writes the file
        FriendsFile.write(file, List.of(new FriendList.Entry("Kai", null), new FriendList.Entry("Mia", null),
                new FriendList.Entry("Zoe", null)), 9000L);
        Files.setLastModifiedTime(file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 5000));
        for (int i = 0; i < FriendsSync.POLL_TICKS - 1; i++) {
            sync.tick();
        }
        assertTrue(list.contains("Steve"), "looked at only every 2 s");
        sync.tick();
        assertEquals(3, list.size());
        assertTrue(list.contains("Kai"));
        assertFalse(list.contains("Steve"));
        now.set(20000L);
        list.remove("Kai");
        assertEquals(20000L, FriendsFile.read(file).orElseThrow().updatedAt());
    }
}
