package dev.phasecore.combat;

import java.util.Arrays;
import java.util.function.IntPredicate;

/**
 * Who a friend hit lately, from the server's damage packets: the cause (the one who attacked, also the shooter of an
 * arrow) or the direct source names the friend's entity. Fixed slots, nothing allocated per packet or frame; the
 * oldest mark gives way when all slots are taken.
 */
public final class FriendHits {
    public static final int SLOTS = 24;

    private final int[] target = new int[SLOTS];
    private final int[] friend = new int[SLOTS];
    private final double[] at = new double[SLOTS];

    public FriendHits() {
        clear();
    }

    public void clear() {
        Arrays.fill(target, -1);
        Arrays.fill(friend, -1);
        Arrays.fill(at, Double.NEGATIVE_INFINITY);
    }

    /**
     * A damage packet. Records the target when its cause or direct source is a friend and the target is not that friend.
     * Returns the friend's entity id, or -1.
     */
    public int damaged(int targetId, int causeId, int directId, double now, IntPredicate isFriend) {
        int who = causeId >= 0 && isFriend.test(causeId) ? causeId : directId >= 0 && isFriend.test(directId) ? directId : -1;
        if (who < 0 || who == targetId) {
            return -1;
        }
        int slot = -1;
        int oldest = 0;
        for (int i = 0; i < SLOTS; i++) {
            if (target[i] == targetId) {
                slot = i;
                break;
            }
            if (at[i] < at[oldest]) {
                oldest = i;
            }
        }
        if (slot < 0) {
            slot = oldest;
        }
        target[slot] = targetId;
        friend[slot] = who;
        at[slot] = now;
        return who;
    }

    /** The friend who hit this entity within {@code keepMs}, or -1. */
    public int friendOf(int targetId, double now, double keepMs) {
        for (int i = 0; i < SLOTS; i++) {
            if (target[i] == targetId) {
                return now - at[i] <= keepMs ? friend[i] : -1;
            }
        }
        return -1;
    }

    /** 1 right after the hit, falling to 0 when the mark runs out; 0 for unmarked entities. */
    public float freshness(int targetId, double now, double keepMs) {
        for (int i = 0; i < SLOTS; i++) {
            if (target[i] == targetId) {
                double age = now - at[i];
                return age < 0 || age > keepMs ? 0f : (float) (1.0 - age / keepMs);
            }
        }
        return 0f;
    }

    /** Slot access for drawing without a map: target id of the slot, or -1. */
    public int target(int slot) {
        return target[slot];
    }

    public int friend(int slot) {
        return friend[slot];
    }

    public double at(int slot) {
        return at[slot];
    }

    /** Number of marks still fresh. */
    public int live(double now, double keepMs) {
        int n = 0;
        for (int i = 0; i < SLOTS; i++) {
            if (target[i] >= 0 && now - at[i] <= keepMs) {
                n++;
            }
        }
        return n;
    }
}
