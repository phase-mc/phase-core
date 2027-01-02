package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.compat.ChatMessages;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.mixin.ChatLinesAccessor;
import dev.phasecore.mixin.ContainerBoundsAccessor;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.search.GameText;
import dev.phasecore.search.SearchPlace;
import dev.phasecore.search.SearchText;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.ChestsScreen;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Ctrl+F in containers and in the chat. Matching slots of a container stay bright, the chat shows matching messages
 * only. It reads what the player already sees: nothing is asked of the server and nothing is moved.
 */
public final class SearchModule extends Module {
    private static final int KEY_F = 70;
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_PAD_ENTER = 335;
    private static final int CTRL = 2;
    private static final int ALT = 4;

    private final BoolSetting inventory = add(new BoolSetting("search_inventory", true));
    private final BoolSetting chatToo = add(new BoolSetting("search_chat", true));
    private final BoolSetting dim = add(new BoolSetting("search_dim", true));

    /** What was read from a slot; read again only when its item changes. */
    private static final class Read {
        ItemStack stack;
        String text;
        int query;
        boolean found;
    }

    private final Map<Slot, Read> slots = new IdentityHashMap<>();
    private Screen owner;
    /** The field; null while the search is closed. */
    private EditBox box;
    private SearchPlace place = new SearchPlace(0, 0, 0);
    /** The button that leads to the other chests with the same thing; null while there are none. */
    private SearchPlace more;
    private SearchText query = SearchText.EMPTY;
    private int version;
    private boolean swallowRelease;

    public SearchModule() {
        super(ModuleIds.SEARCH, ModuleCategory.UTILITIES, true);
    }

    private boolean works(Screen screen) {
        if (!isActive()) {
            return false;
        }
        if (screen instanceof ChatScreen) {
            return chatToo.on();
        }
        // the creative inventory has a search of its own
        return inventory.on() && screen instanceof AbstractContainerScreen<?> && !(screen instanceof CreativeModeInventoryScreen);
    }

    // ---- keys -----------------------------------------------------------------------------------

    /**
     * A pressed or repeated key, by its GLFW code, so the layout of the keyboard does not matter. True when it belongs
     * to the search and the screen must not get it.
     */
    public boolean key(Screen screen, int key, int modifiers, boolean repeat, Consumer<EditBox> forward) {
        if (!works(screen)) {
            return false;
        }
        if (key == KEY_F && (modifiers & CTRL) != 0 && (modifiers & ALT) == 0) {
            if (!repeat) {
                open(screen);
            }
            return true;
        }
        if (box == null || owner != screen) {
            return false;
        }
        if (key == KEY_ESCAPE) {
            if (!repeat) {
                close(true);
            }
            return true;
        }
        // F keys (screenshot, full screen) and modifiers stay the game's
        if (!box.isFocused() || key >= 290 && key <= 314 || key >= 340 && key <= 347) {
            return false;
        }
        if ((key == KEY_ENTER || key == KEY_PAD_ENTER) && more != null) {
            if (!repeat) {
                elsewhere();
            }
            return true;
        }
        forward.accept(box);
        return true;
    }

    /** The field that takes typed characters now; null when they belong to the screen. */
    public EditBox typing(Screen screen) {
        return box != null && owner == screen && box.isFocused() ? box : null;
    }

    private void open(Screen screen) {
        if (owner != screen) {
            drop();
            owner = screen;
        }
        if (box == null) {
            box = new EditBox(Txt.font(), 0, 0, 100, 10, Component.translatable("phase-core.module.search"));
            box.setBordered(false);
            box.setMaxLength(SearchText.MAX_LENGTH);
            box.setTextColor(Colors.BONE);
            box.setResponder(this::changed);
            layout(screen);
        }
        focus(true);
    }

    /** Opens the search of a container with a query of another screen; the keys stay with the container. */
    public void show(Screen screen, String text) {
        if (works(screen)) {
            open(screen);
            box.setValue(text);
            focus(false);
        }
    }

    /** From the container to the list of the other chests that hold the same. */
    private void elsewhere() {
        Minecraft client = Minecraft.getInstance();
        String text = box.getValue();
        if (client.player != null) {
            // the server has to hear that the container is closed
            client.player.closeContainer();
            client.setScreen(new ChestsScreen(null, text));
        }
    }

    private void focus(boolean on) {
        boolean was = box.isFocused();
        // the screen's own field (chat line, name in the anvil)
        EditBox own = owner.getFocused() instanceof EditBox field ? field : null;
        if (on && own != null && owner instanceof ChatScreen) {
            own.setCanLoseFocus(true);
            own.setFocused(false);
        }
        box.setFocused(on);
        if (!on && was && own != null) {
            // also gives the text input back to it where the game switches that by focus
            own.setFocused(true);
            if (owner instanceof ChatScreen) {
                own.setCanLoseFocus(false);
            }
        }
    }

    /** Closes the field and forgets the query; {@code stays} while its screen remains open. */
    private void close(boolean stays) {
        if (box == null) {
            return;
        }
        boolean filtered = filtering();
        if (stays) {
            focus(false);
        } else {
            box.setFocused(false);
        }
        box = null;
        more = null;
        query = SearchText.EMPTY;
        slots.clear();
        if (filtered) {
            rebuildChat();
        }
    }

    private void drop() {
        close(false);
        owner = null;
        swallowRelease = false;
    }

    private void changed(String value) {
        SearchText next = SearchText.of(value);
        boolean was = filtering();
        query = next;
        version++;
        if (owner instanceof ChatScreen && (was || !next.isEmpty())) {
            rebuildChat();
        }
    }

    /** The game lays its lines out again from the whole history, which the search never touches. */
    private void rebuildChat() {
        Minecraft client = Minecraft.getInstance();
        client.gui.getChat().rescaleChat();
    }

    public void tick(Minecraft client) {
        if (owner != null && client.screen != owner) {
            drop();
        } else if (box != null && !works(owner)) {
            close(true);
        }
    }

    // ---- chat -----------------------------------------------------------------------------------

    private boolean filtering() {
        return box != null && owner instanceof ChatScreen && !query.isEmpty();
    }

    /** Whether a message gets lines in the chat now. */
    public boolean shows(GuiMessage message) {
        return !filtering() || query.matches(GameText.searchable(message.content()));
    }

    /** The message as it is laid out: with the found words marked while the chat is searched. */
    public GuiMessage marked(GuiMessage message) {
        if (!filtering()) {
            return message;
        }
        Component content = GameText.highlight(message.content(), query, ThemeAccent.current());
        return ChatMessages.with(message, content);
    }

    // ---- containers -----------------------------------------------------------------------------

    /** Over a slot, in the coordinates of its container. */
    public void slot(GuiGraphics context, Minecraft client, Slot slot) {
        if (box == null || query.isEmpty() || client.screen != owner) {
            return;
        }
        boolean found = found(client, slot);
        if (!found && !dim.on()) {
            return;
        }
        GuiPose.push(context);
        // the game draws the counts of items at 300
        GuiPose.raise(context, 320f);
        int x = slot.x;
        int y = slot.y;
        if (found) {
            int color = ThemeAccent.current();
            context.fill(x - 1, y - 1, x + 17, y, color);
            context.fill(x - 1, y + 16, x + 17, y + 17, color);
            context.fill(x - 1, y, x, y + 16, color);
            context.fill(x + 16, y, x + 17, y + 16, color);
        } else {
            context.fill(x, y, x + 16, y + 16, Colors.withAlpha(Colors.NIGHT, 0.7f));
        }
        GuiPose.pop(context);
    }

    private boolean found(Minecraft client, Slot slot) {
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || client.player == null) {
            return false;
        }
        Read read = slots.computeIfAbsent(slot, s -> new Read());
        if (read.stack == null || !ItemStack.isSameItemSameComponents(read.stack, stack)) {
            read.stack = stack.copy();
            read.text = GameText.item(stack, client.player);
            read.query = version - 1;
        }
        if (read.query != version) {
            read.query = version;
            read.found = query.matches(read.text);
        }
        return read.found;
    }

    // ---- the field ------------------------------------------------------------------------------

    private void layout(Screen screen) {
        if (screen instanceof AbstractContainerScreen<?>) {
            ContainerBoundsAccessor bounds = (ContainerBoundsAccessor) screen;
            place = SearchPlace.container(bounds.phasecore$left(), bounds.phasecore$top(), bounds.phasecore$width(),
                    bounds.phasecore$height(), screen.width, screen.height);
        } else {
            place = SearchPlace.chat(screen.width, screen.height);
        }
    }

    /** How many slots or messages were found, in words; empty without a query. */
    private String count(Minecraft client) {
        if (query.isEmpty()) {
            return "";
        }
        int n = 0;
        boolean chat = owner instanceof ChatScreen;
        if (chat) {
            // one line of every message ends it
            for (GuiMessage.Line line : ((ChatLinesAccessor) client.gui.getChat()).phasecore$lines()) {
                if (line.endOfEntry()) {
                    n++;
                }
            }
        } else if (owner instanceof AbstractContainerScreen<?> container) {
            for (Slot slot : container.getMenu().slots) {
                if (slot.isActive() && found(client, slot)) {
                    n++;
                }
            }
        }
        if (n == 0) {
            return Txt.tr("phase-core.search.none");
        }
        boolean russian = client.getLanguageManager().getSelected().startsWith("ru");
        String key = chat ? "phase-core.search.messages." : "phase-core.search.slots.";
        return Txt.tr(key + SearchText.plural(n, russian), n);
    }

    private void draw(Screen screen, GuiGraphics context) {
        if (box == null || owner != screen) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        layout(screen);
        String count = count(client);
        int countWidth = count.isEmpty() ? 0 : Txt.font().width(count) + 6;
        int x = place.x();
        int y = place.y();
        box.setX(x + 6);
        box.setY(y + 4);
        box.setWidth(place.width() - 12 - countWidth);
        GuiPose.push(context);
        // above the slots, below the tooltips of the game
        GuiPose.raise(context, 350f);
        Gfx g = Gfx.begin(context, (float) client.getWindow().getGuiScale());
        g.panel(x, y, place.width(), SearchPlace.HEIGHT, 4f, Colors.GLASS,
                box.isFocused() ? Colors.withAlpha(ThemeAccent.current(), 0.7f) : Colors.LINE_STRONG);
        g.flush();
        if (box.getValue().isEmpty()) {
            // to the right of the blinking cursor of the empty field
            context.drawString(Txt.font(), Txt.tr("phase-core.search.hint"), x + 14, y + 4, Colors.ASH, false);
        }
        //? if >=26.4 {
        /*box.extractRenderState(context);
        *///?} else if >=26.1 {
        /*box.extractRenderState(context, -1, -1, 0f);
        *///?} else {
        box.render(context, -1, -1, 0f);
        //?}
        if (!count.isEmpty()) {
            context.drawString(Txt.font(), count, x + place.width() - countWidth, y + 4, Colors.DUST, false);
        }
        more(screen, context, g);
        GuiPose.pop(context);
    }

    private void more(Screen screen, GuiGraphics context, Gfx g) {
        int chests = screen instanceof AbstractContainerScreen<?> && !query.isEmpty() ? Features.chests.elsewhere(box.getValue()) : 0;
        if (chests == 0) {
            more = null;
            return;
        }
        String label = Txt.tr("phase-core.chests.more", chests);
        int top = ((ContainerBoundsAccessor) screen).phasecore$top();
        more = place.more(Txt.font().width(label) + 16, place.y() < top, screen.width, screen.height);
        g.panel(more.x(), more.y(), more.width(), SearchPlace.HEIGHT, 4f, Colors.GLASS, Colors.withAlpha(ThemeAccent.current(), 0.7f));
        g.flush();
        context.drawString(Txt.font(), label, more.x() + 8, more.y() + 4, ThemeAccent.current(), false);
    }

    /** A click on the field is its own: beside a container it would otherwise throw the carried item. */
    private boolean click(Screen screen, double mouseX, double mouseY, Consumer<EditBox> forward) {
        swallowRelease = false;
        if (box == null || owner != screen) {
            return true;
        }
        if (more != null && more.holds(mouseX, mouseY)) {
            swallowRelease = true;
            elsewhere();
            return false;
        }
        if (place.holds(mouseX, mouseY)) {
            focus(true);
            forward.accept(box);
            swallowRelease = true;
            return false;
        }
        if (box.isFocused()) {
            focus(false);
        }
        return true;
    }

    private boolean release() {
        boolean pass = !swallowRelease;
        swallowRelease = false;
        return pass;
    }

    public void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (owner != null && owner != screen) {
                drop();
            }
            if (!(screen instanceof ChatScreen) && !(screen instanceof AbstractContainerScreen<?>)) {
                return;
            }
            // the same screen laid out anew (a new window size) keeps its search
            if (box != null) {
                focus(box.isFocused());
            }
            ScreenEvents.remove(screen).register(removed -> {
                if (owner == removed) {
                    drop();
                }
            });
            //? if >=26.4 {
            /*ScreenEvents.afterExtract(screen).register((s, context) -> draw(s, context));
            *///?} else if >=26.1 {
            /*ScreenEvents.afterExtract(screen).register((s, context, mouseX, mouseY, delta) -> draw(s, context));
            *///?} else {
            ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> draw(s, context));
            //?}
            //? if >=1.21.9 {
            /*ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> click(s, event.x(), event.y(), field -> field.mouseClicked(event, false)));
            ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> release());
            *///?} else {
            ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) -> click(s, mouseX, mouseY,
                    field -> field.mouseClicked(mouseX, mouseY, button)));
            ScreenMouseEvents.allowMouseRelease(screen).register((s, mouseX, mouseY, button) -> release());
            //?}
        });
    }
}
