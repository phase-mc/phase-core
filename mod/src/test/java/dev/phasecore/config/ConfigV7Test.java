package dev.phasecore.config;

import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Schema 7: the old spaces become a category of the Pult, the sprint status becomes a module of its own. */
class ConfigV7Test {
    private static final String SPRINT = "\"toggle_sprint\":{\"enabled\":%s,\"settings\":{\"show_status\":%s,"
            + "\"background\":false,\"opacity\":0.4,\"accent\":true,\"toggle_key\":71}}";

    private static PhaseConfig read(String body) {
        return ConfigIO.fromJson("{\"schemaVersion\":6," + body + "}");
    }

    @Test
    void spaceBecomesCategory() {
        assertEquals("combat", read("\"moduleSpace\":\"visuals\"").pultCategory);
        assertEquals("interface", read("\"moduleSpace\":\"mods\"").pultCategory);
        assertEquals(PhaseConfig.SCHEMA_VERSION, read("\"moduleSpace\":\"mods\"").schemaVersion);
        assertTrue(PhaseConfig.SCHEMA_VERSION >= 7);
    }

    @Test
    void sprintStatusKeepsWhatThePlayerSaw() {
        PhaseConfig c = read("\"modules\":{" + SPRINT.formatted("true", "true") + "}");
        ModuleState status = c.modules.get("sprint_status");
        assertTrue(status.enabled);
        assertEquals(new JsonPrimitive(false), status.settings.get("background"));
        assertEquals(new JsonPrimitive(0.4), status.settings.get("opacity"));
        assertEquals(new JsonPrimitive(true), status.settings.get("accent"));
        ModuleState sprint = c.modules.get("toggle_sprint");
        assertTrue(sprint.enabled);
        assertFalse(sprint.settings.containsKey("show_status"));
        assertFalse(sprint.settings.containsKey("background"));
        assertEquals(new JsonPrimitive(71), sprint.settings.get("toggle_key"), "the key stays with Toggle Sprint");
    }

    @Test
    void hiddenOrOffStatusStaysOff() {
        assertFalse(read("\"modules\":{" + SPRINT.formatted("true", "false") + "}").modules.get("sprint_status").enabled);
        assertFalse(read("\"modules\":{" + SPRINT.formatted("false", "true") + "}").modules.get("sprint_status").enabled);
        assertNull(read("\"modules\":{\"fps\":{\"enabled\":true}}").modules.get("sprint_status"));
    }

    @Test
    void presetsGetTheStatusWhereTheyHadToggleSprint() {
        PhaseConfig c = read("\"presets\":[{\"id\":\"custom_1\",\"modules\":{\"toggle_sprint\":true,\"fps\":false}},"
                + "{\"id\":\"custom_2\",\"modules\":{\"fps\":true}}]");
        assertEquals(Boolean.TRUE, c.presets.get(0).modules.get("sprint_status"));
        assertNull(c.presets.get(1).modules.get("sprint_status"));
    }

    @Test
    void aCurrentConfigIsLeftAlone() {
        PhaseConfig c = ConfigIO.fromJson("{\"schemaVersion\":7,\"pultCategory\":\"utilities\",\"modules\":{"
                + SPRINT.formatted("true", "true") + ",\"sprint_status\":{\"enabled\":false}}}");
        assertEquals("utilities", c.pultCategory);
        assertFalse(c.modules.get("sprint_status").enabled);
    }
}
