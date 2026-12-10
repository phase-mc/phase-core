package dev.phasecore.hud;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SlotsTest {
    @Test
    void slotsFollowTheOrderOfTheInventory() {
        List<Integer> main = List.of(0, 1, 2);
        List<Integer> armor = List.of(3, 4);
        List<Integer> offHand = List.of(5);
        for (int i = 0; i < 6; i++) {
            assertEquals(i, Slots.pick(main, armor, offHand, i));
        }
    }
}
