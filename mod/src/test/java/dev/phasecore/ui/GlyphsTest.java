package dev.phasecore.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.phasecore.ui.render.Glyphs;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The glyph table is exactly what every shipped Phase face has (Onest, Unbounded, JetBrains Mono), and nothing
 * the Phase UI writes itself (translations, literals in the UI code) needs a glyph outside it — so no boxes
 * on screen in any family.
 */
class GlyphsTest {
    private static final Path FONTS = Path.of("src/main/resources/assets/phase-core/font");
    private static final String[] FAMILIES = {"onest", "unbounded", "jetbrains"};
    private static final Path LANG = Path.of("src/main/resources/assets/phase-core/lang");
    private static final Path UI_SOURCES = Path.of("src/main/java/dev/phasecore");

    private static List<Path> fonts() throws IOException {
        List<Path> all = new ArrayList<>();
        for (String family : FAMILIES) {
            try (Stream<Path> files = Files.list(FONTS.resolve(family))) {
                all.addAll(files.filter(p -> p.toString().endsWith(".ttf")).sorted().toList());
            }
        }
        return all;
    }

    @Test
    void tableIsWhatEveryShippedFontHas() throws Exception {
        List<Path> fonts = fonts();
        assertEquals(10, fonts.size());
        boolean[] inAll = new boolean[0x3000];
        java.util.Arrays.fill(inAll, true);
        for (Path p : fonts) {
            Font font;
            try (InputStream in = Files.newInputStream(p)) {
                font = Font.createFont(Font.TRUETYPE_FONT, in);
            }
            List<String> missing = new ArrayList<>();
            for (int cp = 0x20; cp <= 0x2FFF; cp++) {
                if (invisible(cp)) {
                    continue;
                }
                boolean has = font.canDisplay(cp);
                inAll[cp] &= has;
                if (Glyphs.has(cp) && !has) {
                    missing.add(Integer.toHexString(cp));
                }
            }
            assertTrue(missing.isEmpty(), p.getFileName() + " lacks " + missing);
        }
        List<String> left = new ArrayList<>();
        for (int cp = 0x20; cp <= 0x2FFF; cp++) {
            if (!invisible(cp) && inAll[cp] && !Glyphs.has(cp)) {
                left.add(Integer.toHexString(cp));
            }
        }
        assertTrue(left.isEmpty(), "in every font but not in the table: " + left);
    }

    /** Controls, format characters and combining marks: AWT reports them as displayable in any font. */
    private static boolean invisible(int cp) {
        int type = Character.getType(cp);
        return type == Character.CONTROL || type == Character.FORMAT || type == Character.NON_SPACING_MARK
                || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR || type == Character.UNASSIGNED;
    }

    @Test
    void tableIsSortedAndKnownGapsStayOut() {
        int[][] r = Glyphs.ranges();
        for (int i = 1; i < r.length; i++) {
            assertTrue(r[i][0] > r[i - 1][1], "ranges overlap or are unsorted at " + i);
        }
        assertEquals(425, Glyphs.count());
        // the four arrows and the rouble sign are in every face; the check mark and the euro sign are not
        assertTrue(Glyphs.has(0x2192) && Glyphs.has(0x2190) && Glyphs.has(0x20BD));
        assertTrue(!Glyphs.has(0x2713) && !Glyphs.has(0x20AC));
        assertTrue(Glyphs.has('›') && Glyphs.has('‹') && Glyphs.has('↑') && Glyphs.has('↓') && Glyphs.has('…') && Glyphs.has('·'));
        assertTrue(Glyphs.covers("Ёлка ёж Ґ «Привет» — 100 % №1"));
        assertTrue(!Glyphs.covers("中文"));
    }

    @Test
    void everyTranslationIsDrawableInEveryFace() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String lang : new String[]{"ru_ru.json", "en_us.json"}) {
            JsonObject o = JsonParser.parseString(Files.readString(LANG.resolve(lang), StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                String v = e.getValue().getAsString();
                if (!Glyphs.covers(v)) {
                    bad.add(lang + " " + e.getKey() + " = " + v);
                }
            }
        }
        assertTrue(bad.isEmpty(), "glyphs missing in the Phase faces: " + bad);
    }

    @Test
    void everyStringLiteralInTheCodeIsDrawable() throws IOException {
        Pattern chars = Pattern.compile("'(?:[^'\\\\\\n]|\\\\.)+'");
        Pattern strings = Pattern.compile("\"(?:[^\"\\\\\\n]|\\\\.)*\"");
        List<String> bad = new ArrayList<>();
        try (Stream<Path> files = Files.walk(UI_SOURCES)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String src = Files.readString(p, StandardCharsets.UTF_8);
                src = src.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
                src = chars.matcher(src).replaceAll("' '");
                Matcher m = strings.matcher(src);
                while (m.find()) {
                    String literal = m.group();
                    if (!Glyphs.covers(literal)) {
                        bad.add(p.getFileName() + ": " + literal);
                    }
                }
            }
        }
        assertTrue(bad.isEmpty(), "glyphs missing in the Phase faces: " + bad);
    }
}
