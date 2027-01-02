package dev.phasecore.module;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every module sits in exactly one category of the Pult, and the Pult shows them in the agreed order. */
class ModuleSpacesTest {
    private static final Path SOURCES = Path.of("src/main/java/dev/phasecore");

    /** Category per module id, read from the {@code super(ModuleIds.X, ModuleCategory.Y, ...)} calls. */
    private static Map<String, List<ModuleCategory>> declared() throws IOException, ReflectiveOperationException {
        Map<String, List<ModuleCategory>> found = new TreeMap<>();
        Pattern module = Pattern.compile("super\\(ModuleIds\\.([A-Z_]+), (?:ModuleCategory\\.([A-Z_]+), )?(?:true|false)");
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = module.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) {
                    String id = (String) ModuleIds.class.getField(m.group(1)).get(null);
                    // HUD modules without a category land in Interface
                    ModuleCategory c = m.group(2) == null ? ModuleCategory.INTERFACE : ModuleCategory.valueOf(m.group(2));
                    found.computeIfAbsent(id, k -> new ArrayList<>()).add(c);
                }
            }
        }
        return found;
    }

    @Test
    void everyModuleIsInExactlyOneCategory() throws Exception {
        Map<String, List<ModuleCategory>> declared = declared();
        assertEquals(new HashSet<>(ModuleIds.ALL), declared.keySet());
        assertEquals(ModuleIds.ALL.size(), Set.copyOf(ModuleIds.ALL).size(), "no duplicates");
        assertEquals(56, ModuleIds.ALL.size());
        declared.forEach((id, categories) -> assertEquals(1, categories.size(), id + " is declared once"));
    }

    @Test
    void layoutOfThePult() throws Exception {
        Map<ModuleCategory, Set<String>> by = new EnumMap<>(ModuleCategory.class);
        declared().forEach((id, categories) -> by.computeIfAbsent(categories.get(0), k -> new HashSet<>()).add(id));
        assertEquals(Set.of("target_hud", "target_render", "hit_effects", "hit_particles", "hit_sounds", "hit_color", "hitbox",
                "friends", "totem", "cooldowns", "combo", "reach"), by.get(ModuleCategory.COMBAT));
        assertEquals(Set.of("view_model", "clean_view", "china_hat", "trails", "jump_circles", "mascot"),
                by.get(ModuleCategory.CHARACTER));
        assertEquals(Set.of("time_changer", "fullbright", "fog_light", "ambient", "block_overlay", "nametags", "waypoints", "motion_blur"),
                by.get(ModuleCategory.WORLD));
        assertEquals(Set.of("fps", "cps", "keystrokes", "coordinates", "ping", "armor_hud", "potion_hud", "item_counter",
                "saturation", "sprint_status", "clock", "speed", "chat", "crosshair", "phase_island", "glass_hud", "smooth_ui"), by.get(ModuleCategory.INTERFACE));
        assertEquals(Set.of("toggle_sprint", "zoom", "freelook", "lock_slot", "container_preview", "screenshots", "streamer_mode",
                "sounds", "quiet_background", "fast_screens", "search", "clips", "chest_memory"), by.get(ModuleCategory.UTILITIES));
        assertNull(by.get(ModuleCategory.SYSTEM), "System holds pages, not modules");
    }

    @Test
    void categoriesAndTheirIds() {
        assertEquals(List.of("combat", "character", "world", "interface", "utilities", "system"),
                Stream.of(ModuleCategory.values()).map(ModuleCategory::id).toList());
        assertFalse(ModuleCategory.SYSTEM.holdsModules());
        assertTrue(ModuleCategory.COMBAT.holdsModules());
        assertEquals(ModuleCategory.WORLD, ModuleCategory.byId("world"));
        assertEquals(ModuleCategory.DEFAULT, ModuleCategory.byId("hud"));
        assertEquals(ModuleCategory.DEFAULT, ModuleCategory.byId(null));
        assertEquals(ModuleCategory.COMBAT, ModuleCategory.fromSpace("visuals"));
        assertEquals(ModuleCategory.INTERFACE, ModuleCategory.fromSpace("mods"));
    }
}
