package dev.phasecore.waypoint;

import dev.phasecore.lan.LanGuest;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WorldKeyTest {
    private static final Optional<LanGuest> NONE = Optional.empty();

    @Test
    void oneServerHasOneName() {
        assertEquals("mc.example.net", WorldKey.server("MC.Example.net.", 25565, NONE));
        assertEquals("mc.example.net:25570", WorldKey.server("mc.example.net", 25570, NONE));
        assertEquals("[fd00::2]:25570", WorldKey.server("fd00::2", 25570, NONE));
        assertNull(WorldKey.server(" ", 25565, NONE));
        assertEquals("realm:Our realm", WorldKey.realm(" Our realm "));
        assertEquals("lan:Alex - World", WorldKey.lan("Alex - World"));
    }

    /** Phase LAN gives a friend's world another local port on every visit. */
    @Test
    void aFriendsWorldKeepsItsNameWithAnyPort() {
        Optional<LanGuest> friend = Optional.of(new LanGuest(51020, "Alex", "Base"));
        assertEquals("friend:Alex/Base", WorldKey.server("127.0.0.1", 51020, friend));
        assertEquals("friend:/Base", WorldKey.server("localhost", 51020, Optional.of(new LanGuest(51020, null, "Base"))));
        assertEquals("127.0.0.1:51021", WorldKey.server("127.0.0.1", 51021, friend), "another local server");
        assertEquals("mc.example.net:51020", WorldKey.server("mc.example.net", 51020, friend));
    }
}
