package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.render.Txt;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.multiplayer.AddServerScreen;
import net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Keeps the place and the server of the player off the stream: coordinates, addresses, the server's sidebar. */
public final class StreamerModule extends Module {
    /** Starts of the debug screen lines that give the place away. */
    private static final String[] PLACES = {"XYZ:", "Block:", "Chunk:", "Chunk-relative:", "Targeted Block:", "Targeted Fluid:"};
    /** The replaced lines: they stay the same from frame to frame. */
    private static final String[] MASKS = new String[PLACES.length];
    private static String maskWord = "";

    private final BoolSetting coords = add(new BoolSetting("hide_coords", true));
    private final BoolSetting address = add(new BoolSetting("hide_address", true));
    private final BoolSetting sidebar = add(new BoolSetting("hide_sidebar", false));

    public StreamerModule() {
        super(ModuleIds.STREAMER, ModuleCategory.UTILITIES, false);
    }

    public static boolean hidesCoords() {
        return Features.on(Features.streamer) && Features.streamer.coords.on();
    }

    public static boolean hidesSidebar() {
        return Features.on(Features.streamer) && Features.streamer.sidebar.on();
    }

    public static List<String> debug(List<String> lines) {
        return hidesCoords() ? hide(lines, Txt.tr("phase-core.streamer.hidden")) : lines;
    }

    /** Works in the list the game has just built; only a list of another kind is copied. */
    static List<String> hide(List<String> lines, String word) {
        if (!word.equals(maskWord)) {
            maskWord = word;
            Arrays.fill(MASKS, null);
        }
        List<String> out = lines instanceof ArrayList ? lines : new ArrayList<>(lines);
        for (int i = 0; i < out.size(); i++) {
            String line = out.get(i);
            String shown = hide(line);
            if (shown != line) {
                out.set(i, shown);
            }
        }
        return out;
    }

    private static String hide(String line) {
        if (line != null) {
            // some lines begin with a formatting code
            int at = line.length() > 2 && line.charAt(0) == '§' ? 2 : 0;
            for (int p = 0; p < PLACES.length; p++) {
                if (line.startsWith(PLACES[p], at)) {
                    int end = at + PLACES[p].length();
                    if (MASKS[p] == null || !line.regionMatches(0, MASKS[p], 0, end)) {
                        MASKS[p] = line.substring(0, end) + " " + maskWord;
                    }
                    return MASKS[p];
                }
            }
        }
        return line;
    }

    /** Server addresses turn into dots where they are typed; the text itself is untouched. */
    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof DirectConnectScreen) && !(screen instanceof AddServerScreen)) {
                return;
            }
            TextFieldWidget field = null;
            for (Element e : screen.children()) {
                if (e instanceof TextFieldWidget t) {
                    // the address is the last field of both screens
                    field = t;
                }
            }
            if (field != null) {
                field.setRenderTextProvider((text, first) -> OrderedText.styledForwardsVisitedString(
                        Features.on(Features.streamer) && Features.streamer.address.on() ? "•".repeat(text.length()) : text, Style.EMPTY));
            }
        });
    }
}
