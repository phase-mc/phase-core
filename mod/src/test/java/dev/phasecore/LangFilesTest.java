package dev.phasecore;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.ui.screen.SystemPage;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.preset.PresetManager;
import dev.phasecore.module.preset.VisualStyle;
import dev.phasecore.policy.BlockReason;
import dev.phasecore.skin.LauncherLibrary;
import dev.phasecore.ui.settings.Page;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.sky.SkyTheme;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every key the client shows exists in both languages, so no raw keys ever reach the screen. */
class LangFilesTest {
    private static final Path LANG = Path.of("src/main/resources/assets/phase-core/lang");
    private static final Path SOURCES = Path.of("src/main/java");
    private static JsonObject ru;
    private static JsonObject en;
    private static String allSource;

    @BeforeAll
    static void load() throws IOException {
        ru = JsonParser.parseString(Files.readString(LANG.resolve("ru_ru.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        en = JsonParser.parseString(Files.readString(LANG.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        StringBuilder sb = new StringBuilder();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                sb.append(Files.readString(p, StandardCharsets.UTF_8)).append('\n');
            }
        }
        allSource = sb.toString();
    }

    @Test
    void bothLanguagesHaveTheSameKeys() {
        assertEquals(new TreeSet<>(ru.keySet()), new TreeSet<>(en.keySet()));
    }

    @Test
    void noEmptyValuesAndMatchingPlaceholders() {
        Pattern spec = Pattern.compile("%(%|s|\\d+\\$s)");
        for (String key : ru.keySet()) {
            String r = ru.get(key).getAsString();
            String e = en.get(key).getAsString();
            assertFalse(r.isBlank(), key);
            assertFalse(e.isBlank(), key);
            assertEquals(count(spec, r), count(spec, e), "placeholders differ in " + key);
            assertEquals(r.replace("%%", "").replaceAll("%(\\d+\\$)?s", "").contains("%"), false, "stray % in " + key);
        }
    }

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int n = 0;
        while (m.find()) {
            if (!m.group(1).equals("%")) {
                n++;
            }
        }
        return n;
    }

    @Test
    void everyLiteralKeyInCodeExists() {
        Matcher m = Pattern.compile("\"((?:phase-core|key\\.phase-core|key\\.categories\\.phase-core)[a-z0-9_.-]*[a-z0-9_-])\"")
                .matcher(allSource);
        List<String> missing = new ArrayList<>();
        while (m.find()) {
            String key = m.group(1);
            if (key.equals("phase-core") || key.endsWith(".png")) {
                continue;
            }
            if (!ru.has(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(), "missing: " + missing);
    }

    @Test
    void dynamicKeyFamiliesExist() {
        List<String> needed = new ArrayList<>();
        for (String id : ModuleIds.ALL) {
            needed.add("phase-core.module." + id);
            needed.add("phase-core.module." + id + ".desc");
            needed.add("phase-core.module." + id + ".long");
        }
        for (ModuleCategory c : ModuleCategory.values()) {
            needed.add(c.translationKey());
            needed.add(c.hintKey());
        }
        for (SystemPage page : SystemPage.values()) {
            needed.add(page.nameKey());
            needed.add(page.descKey());
            needed.add(page.longKey());
            needed.add(page.wordsKey());
        }
        VisualStyle.ALL.forEach(s -> needed.add(s.nameKey()));
        for (SkyTheme t : SkyTheme.values()) {
            needed.add(t.nameKey());
        }
        for (ThemeAccent a : ThemeAccent.values()) {
            needed.add(a.nameKey());
        }
        for (String cape : LauncherLibrary.BUILTIN_CAPES) {
            needed.add("phase-core.cape." + cape);
        }
        for (BlockReason r : BlockReason.values()) {
            needed.add(r.translationKey());
        }
        PresetManager.builtIns().forEach(p -> needed.add(p.nameKey()));
        for (dev.phasecore.config.ShareCode.Problem p : dev.phasecore.config.ShareCode.Problem.values()) {
            needed.add(p.messageKey());
        }
        for (String d : new String[]{"north", "south", "east", "west"}) {
            needed.add("phase-core.dir." + d);
        }
        for (String s : new String[]{"running", "stopped", "missing", "unsupported", "checking"}) {
            needed.add("phase-core.network.desktop." + s);
        }
        for (String hud : new String[]{"fps", "cps", "keystrokes", "coordinates", "ping", "armor_hud", "potion_hud", "sprint_status", "phase_island", "target_hud",
                "cooldowns", "item_counter"}) {
            needed.add("phase-core.hud." + hud);
        }
        Matcher settings = Pattern.compile("(?:new (?:Bool|Float|Color|Choice|Key)Setting|ColorSetting\\.themed)\\(\"([a-z_]+)\"").matcher(allSource);
        while (settings.find()) {
            needed.add("phase-core.setting." + settings.group(1));
        }
        Matcher choices = Pattern.compile("new ChoiceSetting\\(\"[a-z_]+\", \"[a-z_]+\"((?:, \"[a-z_]+\")+)\\)").matcher(allSource);
        while (choices.find()) {
            for (String opt : choices.group(1).replace("\"", "").split(",")) {
                if (!opt.isBlank()) {
                    needed.add("phase-core.choice." + opt.trim());
                }
            }
        }
        List<String> missing = needed.stream().filter(k -> !ru.has(k)).distinct().toList();
        assertTrue(missing.isEmpty(), "missing: " + missing);
    }

    /** Settings pages: titles, subtitles, tabs and the prefixed tr("...") keys of the page builders. */
    @Test
    void settingsKeysExist() throws IOException {
        List<String> needed = new ArrayList<>();
        for (Page p : Page.values()) {
            needed.add(p.titleKey());
            needed.add(p.subtitleKey());
            needed.addAll(List.of(p.tabKeys()));
        }
        for (String c : new String[]{"master", "music", "record", "weather", "block", "hostile", "neutral", "player", "ambient", "voice"}) {
            needed.add("phase-core.opt.sound." + c);
        }
        for (String part : new String[]{"cape", "jacket", "left_sleeve", "right_sleeve", "left_pants_leg", "right_pants_leg", "hat"}) {
            needed.add("phase-core.opt.part." + part);
        }
        for (String preset : new String[]{"max_fps", "balanced", "quality"}) {
            needed.add("phase-core.settings.video.preset." + preset);
            needed.add("phase-core.settings.video.preset." + preset + ".desc");
        }
        Path dir = SOURCES.resolve("dev/phasecore/ui/settings");
        Pattern call = Pattern.compile("\\btrs?\\(((?:\"[a-z0-9_.]+\"(?:,\\s*)?)+)");
        Pattern literal = Pattern.compile("\"([a-z0-9_.]+)\"");
        String[][] builders = {{"Pages.java", "phase-core.opt."}, {"PhasePages.java", "phase-core.settings."}};
        for (String[] b : builders) {
            Matcher m = call.matcher(Files.readString(dir.resolve(b[0]), StandardCharsets.UTF_8));
            int found = 0;
            while (m.find()) {
                Matcher k = literal.matcher(m.group(1));
                while (k.find()) {
                    // "sound." + name and similar prefixes are covered by the families above
                    if (!k.group(1).endsWith(".")) {
                        needed.add(b[1] + k.group(1));
                        found++;
                    }
                }
            }
            assertTrue(found > 20, "no tr() keys found in " + b[0]);
        }
        List<String> missing = needed.stream().filter(k -> !ru.has(k) || !en.has(k)).distinct().toList();
        assertTrue(missing.isEmpty(), "missing: " + missing);
    }

    /** RU really is Russian and EN English for the new settings, not copies of each other. */
    @Test
    void settingsAreTranslated() {
        int same = 0;
        int total = 0;
        for (String key : ru.keySet()) {
            if (key.startsWith("phase-core.opt.") || key.startsWith("phase-core.settings.page.")) {
                total++;
                String r = ru.get(key).getAsString();
                if (r.equals(en.get(key).getAsString()) && r.chars().anyMatch(Character::isLetter)
                        && !r.contains("FPS") && !r.equals("Quake Pro")) {
                    same++;
                }
            }
        }
        assertTrue(total > 150, "settings keys: " + total);
        assertEquals(0, same, "untranslated settings strings");
    }
}
