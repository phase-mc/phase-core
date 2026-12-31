package dev.phasecore.ui.screen;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * The search of the Pult: the line in the header and the search itself. Typing anywhere in the Pult goes here, so
 * the line has no focus of its own. It finds modules by name, description and the names of their settings, and the
 * pages of the System category, in Russian and in English whatever the game speaks; results come grouped by category.
 */
final class SearchField {
    static final int MAX = 32;

    /** A found tile: a module (with the setting that matched, if it was a setting) or a System page. */
    record Hit(ModuleCategory category, Module module, Setting<?> setting, SystemPage page, int score) {
    }

    /** The same keys of a Russian and an English keyboard. */
    private static final String RU = "йцукенгшщзхъфывапролджэячсмитьбю";
    private static final String EN = "qwertyuiop[]asdfghjkl;'zxcvbnm,.";

    private static final Comparator<Hit> ORDER = Comparator.comparingInt((Hit h) -> h.category().ordinal())
            .thenComparingInt(Hit::score);

    private SearchField() {
    }

    /** The line: night field with a faint edge, the hint or the query and a caret while there is a query. */
    static void draw(Gfx g, float x, float y, float w, float h, String query, String hint) {
        float r = 5f;
        boolean active = !query.isEmpty();
        g.round(x, y, w, h, r, Colors.withAlpha(Colors.BONE, 0.05f));
        g.stroke(x, y, w, h, r, g.px(), active ? Colors.withAlpha(ThemeAccent.current(), 0.55f) : Colors.withAlpha(Colors.BONE, 0.07f));
        Icons.draw(g, Icon.SEARCH, x + 10f, y + h / 2f, 9f, active ? Colors.DUST : Colors.ASH);
        float tx = x + 19f;
        float ty = y + (h - Txt.height(g, Txt.SMALL)) / 2f;
        float room = w - 26f;
        if (!active) {
            Txt.draw(g, hint, tx, ty, Txt.SMALL, Colors.ASH);
            return;
        }
        Txt.draw(g, query, tx, ty, Txt.SMALL, Colors.BONE);
        if (Motion.reduced() || (Motion.millis() % 1000) < 560) {
            float caret = tx + Math.min(room, Txt.width(g, query, Txt.SMALL)) + 1f;
            g.rect(caret, ty - 1f, g.px() * 1.5f, Txt.height(g, Txt.SMALL) + 2f, Colors.BONE);
        }
    }

    static String erase(String query, boolean all) {
        return all || query.isEmpty() ? "" : query.substring(0, query.length() - 1);
    }

    /** Lower case without the difference between "е" and "ё", for matching. */
    static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    /** Every word of the query is somewhere in the text. */
    static boolean matches(String[] words, String text) {
        for (String w : words) {
            if (!text.contains(w)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The search in several languages at once; the best match of a tile counts. A query that finds nothing is read
     * once more as typed in the other keyboard layout: «ghbwtk» is «прицел».
     */
    static List<Hit> search(String query, List<Module> modules, List<Function<String, String>> languages) {
        List<Hit> hits = merged(query, modules, languages);
        return hits.isEmpty() ? merged(otherLayout(query), modules, languages) : hits;
    }

    private static List<Hit> merged(String query, List<Module> modules, List<Function<String, String>> languages) {
        Map<Object, Hit> best = new HashMap<>();
        for (Function<String, String> tr : languages) {
            for (Hit hit : search(query, modules, tr)) {
                best.merge(hit.page() != null ? hit.page() : hit.module(), hit, (a, b) -> b.score() < a.score() ? b : a);
            }
        }
        // the map has no order of its own: equal scores keep the order of the modules and the pages
        List<Hit> hits = new ArrayList<>();
        for (Module m : modules) {
            if (best.containsKey(m)) {
                hits.add(best.get(m));
            }
        }
        for (SystemPage page : SystemPage.values()) {
            if (best.containsKey(page)) {
                hits.add(best.get(page));
            }
        }
        hits.sort(ORDER);
        return hits;
    }

    static String otherLayout(String query) {
        StringBuilder out = new StringBuilder();
        for (char c : query.toLowerCase(Locale.ROOT).toCharArray()) {
            int ru = RU.indexOf(c);
            int en = EN.indexOf(c);
            out.append(ru >= 0 ? EN.charAt(ru) : en >= 0 ? RU.charAt(en) : c);
        }
        return out.toString();
    }

    /**
     * Modules and pages for a query, grouped by category (in category order), the best match first inside a group:
     * the start of the name, then the name, then the descriptions, then a setting.
     *
     * @param tr resolves translation keys (the module, setting and page texts)
     */
    static List<Hit> search(String query, List<Module> modules, Function<String, String> tr) {
        List<Hit> hits = new ArrayList<>();
        String q = normalize(query).trim();
        if (q.isEmpty()) {
            return hits;
        }
        String[] words = q.split("\\s+");
        for (Module m : modules) {
            String name = normalize(tr.apply(m.nameKey()));
            int score = name.startsWith(q) ? 0 : matches(words, name) ? 1 : -1;
            if (score < 0) {
                String about = normalize(tr.apply(m.descKey()) + " " + tr.apply(m.longKey()) + " " + m.id().replace('_', ' '));
                score = matches(words, name + " " + about) ? 2 : -1;
            }
            if (score >= 0) {
                hits.add(new Hit(m.category(), m, null, null, score));
                continue;
            }
            for (Setting<?> s : m.settings()) {
                if (matches(words, normalize(tr.apply(s.nameKey())))) {
                    hits.add(new Hit(m.category(), m, s, null, 3));
                    break;
                }
            }
        }
        for (SystemPage page : SystemPage.values()) {
            String name = normalize(tr.apply(page.nameKey()));
            String about = normalize(tr.apply(page.descKey()) + " " + tr.apply(page.wordsKey()));
            int score = name.startsWith(q) ? 0 : matches(words, name) ? 1 : matches(words, name + " " + about) ? 2 : -1;
            if (score >= 0) {
                hits.add(new Hit(ModuleCategory.SYSTEM, null, null, page, score));
            }
        }
        hits.sort(ORDER);
        return hits;
    }
}
