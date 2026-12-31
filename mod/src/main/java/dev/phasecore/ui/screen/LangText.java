package dev.phasecore.ui.screen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Our own texts in Russian and English whatever language the game speaks. Only the search of the Pult needs them. */
final class LangText {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static List<Function<String, String>> both;

    private LangText() {
    }

    /** Read from the jar on the first search. */
    static List<Function<String, String>> both() {
        if (both == null) {
            both = List.of(read("ru_ru"), read("en_us"));
        }
        return both;
    }

    private static Function<String, String> read(String language) {
        Map<String, String> texts = new HashMap<>();
        try (InputStream in = LangText.class.getResourceAsStream("/assets/phase-core/lang/" + language + ".json")) {
            if (in != null) {
                JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                json.entrySet().forEach(e -> texts.put(e.getKey(), e.getValue().getAsString()));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("No texts of {} for the search", language, e);
        }
        return key -> texts.getOrDefault(key, "");
    }
}
