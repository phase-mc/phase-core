package dev.phasecore.lan;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanGuestTest {
    private static final long NOW = 1_798_550_000_000L;
    private static final String GOOD = "{\"schema\":1,\"updated_at\":" + NOW + ",\"role\":\"guest\",\"online\":true,\"port\":51020,"
            + "\"world\":\"Base\",\"game_version\":null,\"host_name\":\"Alex\"}";

    @Test
    void onlyAFreshRoomOfAFriendCounts() {
        assertEquals(Optional.of(new LanGuest(51020, "Alex", "Base")), LanGuest.parse(GOOD, NOW));
        assertEquals(Optional.of(new LanGuest(51020, null, "Base")), LanGuest.parse(GOOD.replace("\"Alex\"", "null"), NOW));
        assertEquals(Optional.empty(), LanGuest.parse(GOOD, NOW + LanRoom.MAX_AGE_MS + 1));
        for (String bad : new String[]{GOOD.replace("guest", "host"), GOOD.replace("51020", "0"), GOOD.replace("\"Base\"", "null"), "", "[]"}) {
            assertEquals(Optional.empty(), LanGuest.parse(bad, NOW), bad);
        }
    }
}
