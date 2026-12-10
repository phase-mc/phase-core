package dev.phasecore.ui.settings;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsSearchTest {
    record E(String label, String context) {
    }

    private static final List<E> ENTRIES = List.of(
            new E("Дальность прорисовки", "Видео · Основные"),
            new E("Дальность симуляции", "Видео · Основные"),
            new E("Яркость", "Видео · Основные"),
            new E("Облака", "Видео · Качество"),
            new E("Громкость музыки", "Звук"),
            new E("Прыжок", "Управление · Движение · Пробел"),
            new E("Чувствительность мыши", "Управление"),
            new E("Ёлочные игрушки", "Звук"),
            new E("Render distance", "Video")
    );

    private static List<String> labels(String q) {
        return SettingsSearch.filter(q, ENTRIES, E::label, E::context).stream().map(E::label).toList();
    }

    @Test
    void emptyQueryMatchesNothing() {
        assertTrue(labels("").isEmpty());
        assertTrue(labels("   ").isEmpty());
        assertEquals(SettingsSearch.NONE, SettingsSearch.score("", "Яркость", ""));
    }

    @Test
    void caseAndPunctuationDoNotMatter() {
        assertEquals(List.of("Яркость"), labels("ЯРКОСТЬ!"));
        assertEquals(List.of("Render distance"), labels("render-DISTANCE"));
    }

    @Test
    void yoIsTheSameAsYe() {
        assertEquals(List.of("Ёлочные игрушки"), labels("елочные"));
    }

    @Test
    void everyWordMustMatch() {
        assertEquals(List.of("Дальность симуляции"), labels("даль сим"));
        assertTrue(labels("дальность звук").isEmpty());
    }

    @Test
    void contextFindsSectionAndKeyNames() {
        assertEquals(List.of("Прыжок"), labels("пробел"));
        List<String> video = labels("качество");
        assertEquals(List.of("Облака"), video);
    }

    @Test
    void labelPrefixRanksAboveContextAndSubstring() {
        List<String> r = labels("дальность");
        assertEquals(List.of("Дальность прорисовки", "Дальность симуляции"), r, "same score keeps order");
        int prefix = SettingsSearch.score("гром", "Громкость музыки", "");
        int word = SettingsSearch.score("муз", "Громкость музыки", "");
        int inner = SettingsSearch.score("кость", "Громкость музыки", "");
        int context = SettingsSearch.score("звук", "Громкость музыки", "Звук");
        assertTrue(prefix > word && word > inner && inner > context, prefix + " " + word + " " + inner + " " + context);
    }

    @Test
    void exactLabelWins() {
        List<E> list = List.of(new E("Звук шагов", ""), new E("Звук", ""));
        assertEquals("Звук", SettingsSearch.filter("звук", list, E::label, E::context).get(0).label());
    }
}
