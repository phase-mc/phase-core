package dev.phasecore.config;

import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Schema 8: the look of the HUD, and the target card moves left of the held sword unless the player moved it. */
class ConfigV8Test {
    private static final String OLD_CARD = "\"target_hud\":{\"ax\":0.5,\"ay\":0.5,\"ox\":0,\"oy\":70,\"scale\":1}";

    @Test
    void hudLookDefaultsToThePlate() {
        assertEquals(10, PhaseConfig.SCHEMA_VERSION);
        assertEquals("plate", new PhaseConfig().hudLook);
        assertEquals("plate", ConfigIO.fromJson("{\"schemaVersion\":7}").hudLook);
        assertEquals("glass", ConfigIO.fromJson("{\"schemaVersion\":8,\"hudLook\":\"glass\"}").hudLook);
        assertEquals("line", ConfigIO.fromJson("{\"schemaVersion\":8,\"hudLook\":\"line\"}").hudLook);
        assertEquals("plate", ConfigIO.fromJson("{\"schemaVersion\":8,\"hudLook\":\"neon\"}").hudLook);
        assertEquals("plate", ConfigIO.fromJson("{\"schemaVersion\":8,\"hudLook\":{\"a\":1}}").hudLook);
        assertEquals("plate", ConfigIO.fromJson("{\"schemaVersion\":8,\"hudLook\":null}").hudLook);
    }

    @Test
    void anUntouchedTargetCardTakesItsNewPlace() {
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{" + OLD_CARD + "}}");
        assertNull(c.hud.get("target_hud"));
        assertEquals(PhaseConfig.SCHEMA_VERSION, c.schemaVersion);
    }

    @Test
    void aMovedTargetCardStays() {
        PhaseConfig moved = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{\"target_hud\":{\"ax\":0.5,\"ay\":0.5,\"ox\":-40,\"oy\":70,\"scale\":1}}}");
        assertNotNull(moved.hud.get("target_hud"));
        assertEquals(-40, moved.hud.get("target_hud").ox);
        PhaseConfig scaled = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{\"target_hud\":{\"ax\":0.5,\"ay\":0.5,\"ox\":0,\"oy\":70,\"scale\":1.5}}}");
        assertNotNull(scaled.hud.get("target_hud"));
        PhaseConfig current = ConfigIO.fromJson("{\"schemaVersion\":8,\"hud\":{" + OLD_CARD + "}}");
        assertNotNull(current.hud.get("target_hud"), "a schema 8 file is the player's own choice");
    }

    @Test
    void theLeftColumnIsReStackedUnlessMoved() {
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{"
                + "\"sprint_status\":{\"ax\":0,\"ay\":0,\"ox\":4,\"oy\":58,\"scale\":1},"
                + "\"coordinates\":{\"ax\":0,\"ay\":0,\"ox\":4,\"oy\":76,\"scale\":1},"
                + "\"cps\":{\"ax\":0,\"ay\":0,\"ox\":4,\"oy\":40,\"scale\":1},"
                + "\"potion_hud\":{\"ax\":0,\"ay\":0.5,\"ox\":4,\"oy\":8,\"scale\":1},"
                + "\"fps\":{\"ax\":0,\"ay\":0,\"ox\":4,\"oy\":4,\"scale\":1}}}");
        for (String id : new String[]{"sprint_status", "coordinates", "cps", "potion_hud"}) {
            assertNull(c.hud.get(id), id);
        }
        assertNotNull(c.hud.get("fps"), "the FPS keeps its place");
        PhaseConfig moved = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{"
                + "\"coordinates\":{\"ax\":0,\"ay\":0,\"ox\":4,\"oy\":120,\"scale\":1}}}");
        assertEquals(120, moved.hud.get("coordinates").oy);
    }

    @Test
    void anUntouchedItemCounterWraps() {
        String row = "\"item_counter\":{\"enabled\":true,\"settings\":{\"layout\":\"horizontal\",\"count_low\":3}}";
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":7,\"modules\":{" + row + "}}");
        assertNull(c.modules.get("item_counter").settings.get("layout"), "takes the new default, auto");
        assertEquals(new JsonPrimitive(3), c.modules.get("item_counter").settings.get("count_low"));
        PhaseConfig atDefault = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{\"item_counter\":"
                + "{\"ax\":0,\"ay\":1,\"ox\":4,\"oy\":-4,\"scale\":1}},\"modules\":{" + row + "}}");
        assertNull(atDefault.modules.get("item_counter").settings.get("layout"));
        PhaseConfig moved = ConfigIO.fromJson("{\"schemaVersion\":7,\"hud\":{\"item_counter\":"
                + "{\"ax\":0.5,\"ay\":0,\"ox\":0,\"oy\":30,\"scale\":1}},\"modules\":{" + row + "}}");
        assertEquals(new JsonPrimitive("horizontal"), moved.modules.get("item_counter").settings.get("layout"),
                "a moved counter keeps its row");
        PhaseConfig column = ConfigIO.fromJson("{\"schemaVersion\":7,\"modules\":{"
                + "\"item_counter\":{\"enabled\":true,\"settings\":{\"layout\":\"vertical\"}}}}");
        assertEquals(new JsonPrimitive("vertical"), column.modules.get("item_counter").settings.get("layout"));
    }

    @Test
    void oldPaletteColoursFollowTheTheme() {
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":7,\"modules\":{"
                + "\"sprint_status\":{\"enabled\":true,\"settings\":{\"accent\":\"#FF2F5BFF\",\"opacity\":0.8}},"
                + "\"coordinates\":{\"enabled\":true,\"settings\":{\"accent\":\"#ffa78bfa\"}},"
                + "\"hit_color\":{\"enabled\":true,\"settings\":{\"hit_color\":\"#FFF2B65A\"}},"
                + "\"saturation\":{\"enabled\":true,\"settings\":{\"saturation_color\":\"#FFF2B65A\"}},"
                + "\"crosshair\":{\"enabled\":true,\"settings\":{\"crosshair_color\":\"#FFF8FAFC\",\"crosshair_shape\":\"dot\"}},"
                + "\"hitbox\":{\"enabled\":false,\"settings\":{\"hitbox_color\":\"#FFF2B65A\"}},"
                + "\"block_overlay\":{\"enabled\":true,\"settings\":{\"outline_color\":\"#FF10B981\"}}}}");
        assertEquals(new JsonPrimitive("theme"), c.modules.get("sprint_status").settings.get("accent"), "the old blue");
        assertEquals(new JsonPrimitive(0.8), c.modules.get("sprint_status").settings.get("opacity"));
        assertEquals(new JsonPrimitive("theme"), c.modules.get("coordinates").settings.get("accent"), "violet");
        assertEquals(new JsonPrimitive("theme"), c.modules.get("hit_color").settings.get("hit_color"));
        assertEquals(new JsonPrimitive("theme"), c.modules.get("saturation").settings.get("saturation_color"));
        assertEquals(new JsonPrimitive("#FFEDE9E1"), c.modules.get("crosshair").settings.get("crosshair_color"));
        assertEquals(new JsonPrimitive("dot"), c.modules.get("crosshair").settings.get("crosshair_shape"));
        assertEquals(new JsonPrimitive("#FFF2B65A"), c.modules.get("hitbox").settings.get("hitbox_color"), "a sun picked on purpose");
        assertEquals(new JsonPrimitive("#FF5FD39A"), c.modules.get("block_overlay").settings.get("outline_color"));
    }

    @Test
    void aCurrentConfigKeepsItsColours() {
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":8,\"modules\":{"
                + "\"sprint_status\":{\"enabled\":true,\"settings\":{\"accent\":\"#FF2F5BFF\"}}}}");
        assertEquals(new JsonPrimitive("#FF2F5BFF"), c.modules.get("sprint_status").settings.get("accent"));
    }
}
