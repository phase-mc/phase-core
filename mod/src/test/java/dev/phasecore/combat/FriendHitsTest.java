package dev.phasecore.combat;

import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The server's damage packet names who caused the damage; a friend's hit marks the target for a few seconds. */
class FriendHitsTest {
    private static final int FRIEND = 7;
    private static final int STRANGER = 9;
    private static final int ME = 1;
    private static final IntPredicate IS_FRIEND = id -> id == FRIEND;
    private static final double KEEP = 4000;

    @Test
    void aFriendsMeleeHitMarksTheTarget() {
        FriendHits hits = new FriendHits();
        assertEquals(FRIEND, hits.damaged(100, FRIEND, FRIEND, 1000, IS_FRIEND));
        assertEquals(FRIEND, hits.friendOf(100, 1000, KEEP));
        assertEquals(1f, hits.freshness(100, 1000, KEEP), 1e-6f);
    }

    @Test
    void aFriendsArrowCountsThroughTheCause() {
        FriendHits hits = new FriendHits();
        int arrow = 55;
        assertEquals(FRIEND, hits.damaged(100, FRIEND, arrow, 0, IS_FRIEND));
        assertEquals(FRIEND, hits.friendOf(100, 10, KEEP));
        // a source that only names the direct entity still counts
        assertEquals(FRIEND, hits.damaged(101, -1, FRIEND, 0, IS_FRIEND));
    }

    @Test
    void othersAndUnknownSourcesMarkNothing() {
        FriendHits hits = new FriendHits();
        assertEquals(-1, hits.damaged(100, STRANGER, STRANGER, 0, IS_FRIEND));
        assertEquals(-1, hits.damaged(100, ME, ME, 0, IS_FRIEND));
        assertEquals(-1, hits.damaged(100, -1, -1, 0, IS_FRIEND), "fall damage, lava and the like");
        assertEquals(-1, hits.damaged(FRIEND, FRIEND, FRIEND, 0, IS_FRIEND), "a friend hurting themselves");
        assertEquals(-1, hits.friendOf(100, 0, KEEP));
        assertEquals(0, hits.live(0, KEEP));
    }

    @Test
    void marksExpireAndRefresh() {
        FriendHits hits = new FriendHits();
        hits.damaged(100, FRIEND, FRIEND, 0, IS_FRIEND);
        assertEquals(0.5f, hits.freshness(100, 2000, KEEP), 1e-6f);
        assertEquals(FRIEND, hits.friendOf(100, KEEP, KEEP));
        assertEquals(-1, hits.friendOf(100, KEEP + 1, KEEP));
        assertEquals(0f, hits.freshness(100, KEEP + 1, KEEP));
        hits.damaged(100, FRIEND, FRIEND, 5000, IS_FRIEND);
        assertEquals(FRIEND, hits.friendOf(100, 8000, KEEP), "a new hit starts the time again");
        assertEquals(1, hits.live(8000, KEEP), "the same target keeps one slot");
    }

    @Test
    void theOldestMarkMakesRoom() {
        FriendHits hits = new FriendHits();
        for (int i = 0; i < FriendHits.SLOTS; i++) {
            hits.damaged(200 + i, FRIEND, FRIEND, i, IS_FRIEND);
        }
        assertEquals(FriendHits.SLOTS, hits.live(100, KEEP));
        hits.damaged(999, FRIEND, FRIEND, 100, IS_FRIEND);
        assertEquals(-1, hits.friendOf(200, 100, KEEP), "the first mark gave its slot away");
        assertEquals(FRIEND, hits.friendOf(201, 100, KEEP));
        assertEquals(FRIEND, hits.friendOf(999, 100, KEEP));
        assertEquals(FriendHits.SLOTS, hits.live(100, KEEP));
        hits.clear();
        assertTrue(hits.live(100, KEEP) == 0);
    }
}
