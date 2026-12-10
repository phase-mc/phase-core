package dev.phasecore.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Schemas 5 and 6: widgets nobody moved take their new places, the others stay where the player put them. */
class ConfigV5Test {
    private static String widget(String id, float ax, float ay, int ox, int oy) {
        return "\"" + id + "\":{\"ax\":" + ax + ",\"ay\":" + ay + ",\"ox\":" + ox + ",\"oy\":" + oy + ",\"scale\":1.0}";
    }

    private static PhaseConfig read(int schema, String... widgets) {
        return ConfigIO.fromJson("{\"schemaVersion\":" + schema + ",\"hud\":{" + String.join(",", widgets) + "}}");
    }

    @Test
    void untouchedWidgetsMove() {
        PhaseConfig c = read(4, widget("keystrokes", 0f, 1f, 4, -4), widget("coordinates", 0f, 0f, 4, 58),
                widget("sprint_status", 0f, 0f, 4, 94), widget("potion_hud", 0f, 0.5f, 4, 0), widget("fps", 0f, 0f, 4, 4));
        assertEquals(java.util.Set.of("fps"), c.hud.keySet());
        assertEquals(PhaseConfig.SCHEMA_VERSION, c.schemaVersion);
    }

    @Test
    void chosenPlacesStay() {
        PhaseConfig c = read(4, widget("keystrokes", 0f, 1f, 4, -5), widget("coordinates", 1f, 0f, 4, 58));
        assertEquals(-5, c.hud.get("keystrokes").oy);
        assertEquals(1f, c.hud.get("coordinates").ax);
        assertTrue(ConfigIO.fromJson("{\"schemaVersion\":4,\"hud\":{\"keystrokes\":{\"ax\":0,\"ay\":1,\"ox\":4,\"oy\":-4,\"scale\":1.5}}}")
                .hud.containsKey("keystrokes"), "a scaled widget is a chosen one");
    }

    @Test
    void targetCardMovesOnce() {
        assertFalse(read(5, widget("target_hud", 0.5f, 0.5f, 96, 34)).hud.containsKey("target_hud"));
        assertEquals(90, read(5, widget("target_hud", 0.5f, 0.5f, 90, 34)).hud.get("target_hud").ox);
        assertTrue(read(6, widget("target_hud", 0.5f, 0.5f, 96, 34)).hud.containsKey("target_hud"));
    }

    @Test
    void newFilesAreNotTouchedAgain() {
        assertTrue(read(5, widget("keystrokes", 0f, 1f, 4, -4)).hud.containsKey("keystrokes"));
        assertFalse(read(3, widget("sprint_status", 0f, 0f, 4, 76)).hud.containsKey("sprint_status"));
    }
}
