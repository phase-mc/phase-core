package dev.phasecore.compat;

import com.google.gson.JsonPrimitive;
import dev.phasecore.module.setting.KeySetting;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeysTest {
    @Test
    void namesAreTheGamesOwnAndLeadBackToTheKey() {
        assertEquals("key.keyboard.r", Keys.name(82));
        assertEquals("key.keyboard.right.shift", Keys.name(344));
        assertEquals("key.keyboard.f12", Keys.name(301));
        assertEquals("key.keyboard.keypad.0", Keys.name(320));
        assertEquals("key.keyboard.grave.accent", Keys.name(96));
        assertEquals("key.keyboard.menu", Keys.name(348));
        Set<String> seen = new HashSet<>();
        for (int code = 32; code <= 348; code++) {
            assertTrue(seen.add(Keys.name(code)), "one name per key: " + code);
            assertEquals(code, Keys.code(Keys.name(code)));
        }
    }

    @Test
    void whatIsNoKeyIsNone() {
        assertEquals("key.keyboard.unknown", Keys.name(Keys.NONE));
        assertEquals(Keys.NONE, Keys.code("key.keyboard.unknown"));
        assertEquals(Keys.NONE, Keys.code("key.mouse.left"));
        assertEquals(Keys.NONE, Keys.code("key.keyboard.9999"));
        assertEquals(Keys.NONE, Keys.code(null));
    }

    @Test
    void aSettingIsWrittenByNameAndStillReadsTheOldNumber() {
        KeySetting key = new KeySetting("toggle_key", KeySetting.NONE);
        assertEquals(new JsonPrimitive("key.keyboard.unknown"), key.toJson());
        key.fromJson(new JsonPrimitive(71));
        assertEquals(71, key.key());
        assertEquals(new JsonPrimitive("key.keyboard.g"), key.toJson());
        KeySetting other = new KeySetting("toggle_key", KeySetting.NONE);
        other.fromJson(key.toJson());
        assertEquals(71, other.key());
        other.fromJson(new JsonPrimitive(-1));
        assertEquals(KeySetting.NONE, other.key());
    }
}
