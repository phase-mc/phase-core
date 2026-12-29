package dev.phasecore.lan;

import dev.phasecore.lan.FriendInvite.Step;
import dev.phasecore.lan.LanStatus.Desktop;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The room file of Phase LAN and what the panel offers in every state. */
class FriendInviteTest {
    private static final long NOW = 1_798_550_000_000L;

    private static String file(String code, String state, int waiting) {
        return "{\"schema\":1,\"updated_at\":" + NOW + ",\"role\":\"host\",\"code\":" + code + ",\"code_state\":\"" + state
                + "\",\"port\":51234,\"players\":2,\"max_players\":8,\"waiting\":" + waiting + "}";
    }

    private static LanRoom room(String code, String state, int waiting) {
        return LanRoom.parse(file(code, state, waiting), NOW).orElseThrow();
    }

    @Test
    void aReadyCodeBecomesALink() {
        LanRoom room = room("\"K7F-2QX\"", "ready", 0);
        assertEquals("https://phase.yeskendir.com/join/#K7F-2QX", room.link());
        assertEquals(new LanRoom("K7F-2QX", LanRoom.Invite.READY, 51234, 2, 8, 0), room);
    }

    @Test
    void noLinkWithoutAWorkingCode() {
        assertNull(room("null", "pending", 0).link());
        assertNull(room("\"K7F-2QX\"", "off", 0).link());
        assertNull(room("\"K7F-2QX\"", "unavailable", 0).link());
        // letters outside the alphabet and foreign text never get into the clipboard
        for (String bad : new String[]{"\"K7F-2QI\"", "\"K7F2QX\"", "\"K7F-2QX#x\"", "\"\"", "5"}) {
            LanRoom room = room(bad, "ready", 0);
            assertNull(room.link(), bad);
            assertEquals(LanRoom.Invite.PENDING, room.invite(), bad);
        }
    }

    @Test
    void staleForeignAndBrokenFilesMeanNoRoom(@TempDir Path dir) throws Exception {
        String good = file("\"K7F-2QX\"", "ready", 0);
        assertTrue(LanRoom.parse(good, NOW + LanRoom.MAX_AGE_MS).isPresent());
        assertEquals(Optional.empty(), LanRoom.parse(good, NOW + LanRoom.MAX_AGE_MS + 1), "the app is gone");
        assertEquals(Optional.empty(), LanRoom.parse(good.replace("\"schema\":1", "\"schema\":2"), NOW));
        assertEquals(Optional.empty(), LanRoom.parse(good.replace("host", "guest"), NOW), "a friend's room");
        for (String bad : new String[]{"", "{", "[]", "null", "{\"schema\":\"1\"}"}) {
            assertEquals(Optional.empty(), LanRoom.parse(bad, NOW), bad);
        }
        Path path = dir.resolve("session.json");
        assertEquals(Optional.empty(), LanRoom.read(path, NOW));
        Files.writeString(path, good);
        assertTrue(LanRoom.read(path, NOW).isPresent());
        Files.writeString(path, good + " ".repeat(20_000));
        assertEquals(Optional.empty(), LanRoom.read(path, NOW));
    }

    @Test
    void everyStateHasOneNextStep() {
        long late = FriendInvite.PATIENCE_MS;
        assertEquals(Step.LOCAL_ONLY, FriendInvite.step(false, Desktop.NOT_INSTALLED, null, 0));
        assertEquals(Step.LOCAL_ONLY, FriendInvite.step(true, Desktop.UNSUPPORTED, null, late));
        assertEquals(Step.READY_TO_INVITE, FriendInvite.step(false, Desktop.STOPPED, null, 0));
        assertEquals(Step.READY_TO_INVITE, FriendInvite.step(false, Desktop.RUNNING, null, 0));
        assertEquals(Step.READY_TO_INVITE, FriendInvite.step(true, Desktop.STOPPED, null, 0), "opened without Phase LAN");
        assertEquals(Step.PREPARING, FriendInvite.step(true, Desktop.RUNNING, null, 0));
        assertEquals(Step.NO_ROOM, FriendInvite.step(true, Desktop.RUNNING, null, late));
        assertEquals(Step.PREPARING, FriendInvite.step(true, Desktop.RUNNING, room("null", "pending", 0), late));
        assertEquals(Step.NO_CODE, FriendInvite.step(true, Desktop.RUNNING, room("null", "unavailable", 0), late));
        assertEquals(Step.THIS_PC_ONLY, FriendInvite.step(true, Desktop.RUNNING, room("null", "off", 0), 0));
        assertEquals(Step.SHARED, FriendInvite.step(true, Desktop.RUNNING, room("\"K7F-2QX\"", "ready", 0), 0));
        assertEquals(Step.KNOCKING, FriendInvite.step(true, Desktop.RUNNING, room("\"K7F-2QX\"", "ready", 1), 0));
    }
}
