package dev.phasecore.ui.screen;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.setting.BoolSetting;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search of the Pult: grouped by category, best matches first, settings and system pages found too. */
class PultSearchTest {
    static final class TestModule extends Module {
        TestModule(String id, ModuleCategory category, String setting) {
            super(id, category, false);
            if (setting != null) {
                add(new BoolSetting(setting, true));
            }
        }
    }

    private static final Map<String, String> TEXT = new HashMap<>();

    static {
        TEXT.put("phase-core.module.zoom", "Зум");
        TEXT.put("phase-core.module.zoom.desc", "Приближение по клавише");
        TEXT.put("phase-core.module.fullbright", "Полная яркость");
        TEXT.put("phase-core.module.fullbright.desc", "Светло без факелов");
        TEXT.put("phase-core.module.hit_color", "Цвет удара");
        TEXT.put("phase-core.module.hit_color.desc", "Окраска цели");
        TEXT.put("phase-core.module.target_hud", "Карточка цели");
        TEXT.put("phase-core.module.target_hud.desc", "Здоровье и броня");
        TEXT.put("phase-core.setting.smooth", "Плавное приближение");
        TEXT.put("phase-core.pult.page.language", "Язык");
        TEXT.put("phase-core.pult.page.language.words", "русский english");
        TEXT.put("phase-core.pult.page.accent", "Акцент");
        TEXT.put("phase-core.pult.page.accent.words", "цвет тема");
    }

    private static final List<Module> MODULES = List.of(
            new TestModule("zoom", ModuleCategory.UTILITIES, "smooth"),
            new TestModule("fullbright", ModuleCategory.WORLD, null),
            new TestModule("hit_color", ModuleCategory.COMBAT, null),
            new TestModule("target_hud", ModuleCategory.COMBAT, null));

    private static List<SearchField.Hit> search(String query) {
        return SearchField.search(query, MODULES, key -> TEXT.getOrDefault(key, ""));
    }

    @Test
    void bothLanguagesAndTheOtherLayout() {
        Map<String, String> english = Map.of("phase-core.module.zoom", "Zoom", "phase-core.module.zoom.desc", "Closer on a key",
                "phase-core.module.hit_color", "Hit colour", "phase-core.pult.page.language", "Language");
        List<java.util.function.Function<String, String>> both = List.of(key -> english.getOrDefault(key, ""), key -> TEXT.getOrDefault(key, ""));
        assertEquals("zoom", SearchField.search("zoo", MODULES, both).get(0).module().id());
        List<SearchField.Hit> russian = SearchField.search("зум", MODULES, both);
        assertEquals(1, russian.size());
        assertEquals(0, russian.get(0).score());
        assertEquals("hit_color", SearchField.search("wdtn elfhf", MODULES, both).get(0).module().id());
        assertEquals("zoom", SearchField.search("ЯЩЩЬ", MODULES, both).get(0).module().id());
        assertEquals(SystemPage.LANGUAGE, SearchField.search("english", MODULES, both).get(0).page());
        assertTrue(SearchField.search("ъъъ", MODULES, both).isEmpty());
        assertTrue(LangText.both().stream().noneMatch(l -> l.apply("phase-core.pult.page.language").isEmpty()));
    }

    @Test
    void supportPageWaitsForAPlaceToPay() {
        assertFalse(SystemPage.shown(false).contains(SystemPage.SUPPORT));
        assertEquals(List.of(SystemPage.values()), SystemPage.shown(true));
        assertEquals(SystemPage.shown(dev.phasecore.Support.READY), SystemPage.shown());
        assertEquals("https://core.phase.yeskendir.com/support/", dev.phasecore.Support.page(true));
        assertEquals("https://core.phase.yeskendir.com/en/support/", dev.phasecore.Support.page(false));
    }

    @Test
    void emptyQueryFindsNothing() {
        assertTrue(search("").isEmpty());
        assertTrue(search("   ").isEmpty());
    }

    @Test
    void groupedByCategoryAndBestFirst() {
        List<SearchField.Hit> hits = search("цв");
        // Combat comes before System; inside Combat the name that starts with the query comes first
        assertEquals("hit_color", hits.get(0).module().id());
        assertEquals(0, hits.get(0).score());
        assertEquals(ModuleCategory.SYSTEM, hits.get(hits.size() - 1).category());
        assertEquals(SystemPage.ACCENT, hits.get(hits.size() - 1).page());
        for (int i = 1; i < hits.size(); i++) {
            assertTrue(hits.get(i - 1).category().ordinal() <= hits.get(i).category().ordinal());
        }
    }

    @Test
    void wordsInAnyOrderAndYoIsE() {
        assertEquals("fullbright", search("яркость полная").get(0).module().id());
        TEXT.put("phase-core.module.fullbright.desc", "Светло без факелов и всё");
        try {
            assertEquals("fullbright", search("все").get(0).module().id());
        } finally {
            TEXT.put("phase-core.module.fullbright.desc", "Светло без факелов");
        }
        assertEquals("target_hud", search("БРОНЯ").get(0).module().id(), "case does not matter");
    }

    @Test
    void settingsAndPagesAreFound() {
        List<SearchField.Hit> hits = search("плавное");
        assertEquals(1, hits.size());
        assertEquals("zoom", hits.get(0).module().id());
        assertEquals("smooth", hits.get(0).setting().id());
        List<SearchField.Hit> pages = search("english");
        assertEquals(1, pages.size());
        assertNull(pages.get(0).module());
        assertEquals(SystemPage.LANGUAGE, pages.get(0).page());
        assertEquals("zoom", search("zoom").get(0).module().id(), "the id finds the module too");
    }
}
