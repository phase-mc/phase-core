package dev.phasecore.combat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Friends are kept by name, with the UUID when known; adding, removing and the middle click agree. */
class FriendListTest {
    private static final UUID A = UUID.fromString("0f6d2b7e-1c1e-4c6b-9a1a-1f2e3d4c5b6a");
    private static final UUID B = UUID.fromString("5a4b3c2d-1e0f-4a1b-8c2d-3e4f5a6b7c8d");

    @Test
    void addAndRemoveByNameIgnoringCase() {
        FriendList list = new FriendList();
        AtomicInteger saves = new AtomicInteger();
        list.onChange(saves::incrementAndGet);
        assertTrue(list.add("Steve_42", null));
        assertTrue(list.contains("steve_42"));
        assertTrue(list.add("STEVE_42", null), "a known friend is no error");
        assertEquals(1, list.size());
        assertEquals("STEVE_42", list.entries().getFirst().name, "the newest spelling is kept");
        assertTrue(list.remove("steve_42"));
        assertFalse(list.remove("steve_42"));
        assertEquals(0, list.size());
        assertEquals(3, saves.get());
    }

    @Test
    void onlyPlayerNamesAreAccepted() {
        FriendList list = new FriendList();
        assertFalse(list.add("", null));
        assertFalse(list.add("seventeen_letters", null));
        assertFalse(list.add("has space", null));
        assertFalse(list.add("../x", null));
        assertFalse(list.add("Игрок", null));
        assertFalse(list.add("ab", null), "names have at least three letters");
        assertTrue(list.add("abc", null));
        assertTrue(FriendList.validName("Notch"));
        assertFalse(FriendList.validName(null));
    }

    @Test
    void theUuidWinsOverTheName() {
        FriendList list = new FriendList();
        list.add("Alex", A);
        assertTrue(list.contains("Alex", A));
        assertTrue(list.contains("Renamed", A), "a renamed friend stays a friend");
        assertFalse(list.contains("Alex", B), "someone else took the old name");
        assertTrue(list.contains("Alex", null), "without a UUID the name decides");
        list.add("Renamed", A);
        assertEquals(1, list.size());
        assertEquals("Renamed", list.entries().getFirst().name);
        assertEquals(A.toString(), list.entries().getFirst().uuid);
    }

    @Test
    void aNameAddedByHandLearnsItsUuid() {
        FriendList list = new FriendList();
        list.add("Kai", null);
        assertTrue(list.contains("Kai", B));
        list.add("Kai", B);
        assertEquals(B.toString(), list.entries().getFirst().uuid);
        assertEquals(1, list.size());
    }

    @Test
    void middleClickToggles() {
        FriendList list = new FriendList();
        assertTrue(list.toggle("Mia", A));
        assertTrue(list.contains("Mia", A));
        assertFalse(list.toggle("Mia", A));
        assertFalse(list.contains("Mia", A));
        assertEquals(0, list.size());
    }

    @Test
    void theListIsLimited() {
        FriendList list = new FriendList();
        for (int i = 0; i < FriendList.MAX; i++) {
            assertTrue(list.add("pl" + i, null));
        }
        assertFalse(list.add("one_more", null));
        assertEquals(FriendList.MAX, list.size());
    }

    @Test
    void loadDropsBrokenEntriesAndRepeats() {
        List<FriendList.Entry> stored = new ArrayList<>();
        stored.add(new FriendList.Entry("Ok_1", A.toString()));
        stored.add(null);
        stored.add(new FriendList.Entry("bad name", null));
        stored.add(new FriendList.Entry("ok_1", null));
        stored.add(new FriendList.Entry("Second", "not-a-uuid"));
        stored.add(new FriendList.Entry(null, B.toString()));
        FriendList list = new FriendList();
        int before = list.version();
        list.load(stored);
        assertEquals(2, list.size());
        assertNull(list.entries().get(1).uuid, "a broken UUID is forgotten, the name stays");
        assertTrue(list.version() > before);
        List<FriendList.Entry> out = list.export();
        out.getFirst().name = "changed";
        assertEquals("Ok_1", list.entries().getFirst().name, "the export is a copy");
    }
}
