package dev.phasecore.module.impl.hud;

import dev.phasecore.compat.GuiPose;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.Slots;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** How many of the items that matter are left in the whole inventory; a number becomes text only when it changes. */
public final class ItemCounterModule extends HudModule {
    /** A switch and the items it counts together; the first one is the icon. */
    private static final class Row {
        private final BoolSetting on;
        private final Item[] items;
        private ItemStack icon;
        private int count;
        private int shown = -1;
        private String text = "";

        private Row(BoolSetting on, Item... items) {
            this.on = on;
            this.items = items;
        }

        private boolean counts(Item item) {
            for (Item i : items) {
                if (i == item) {
                    return true;
                }
            }
            return false;
        }

        private ItemStack icon() {
            if (icon == null) {
                icon = new ItemStack(items[0]);
            }
            return icon;
        }

        private void refresh() {
            if (count != shown) {
                shown = count;
                text = Integer.toString(count);
            }
        }
    }

    /** Bottom left, on the line of the hotbar. */
    static final HudPosition PLACE = new HudPosition(0f, 1f, 4, -4);
    /** Half the hotbar and the offhand slot beside it, from the centre of the screen. */
    static final int OFFHAND = 91 + 29;
    /** Space kept between the counter and the offhand slot. */
    static final int CLEAR = 2;
    /** Space between two items of a row, and the step from one line to the next. */
    static final float GAP = 6f;
    static final float LINE = 18f;

    /**
     * "auto" (schema 8) is a row no wider than the space left of the offhand slot: on a narrow screen it wraps into
     * more lines, so it never runs into the hotbar. "horizontal" is one row whatever the width, "vertical" a column.
     */
    private final ChoiceSetting layout = add(new ChoiceSetting("layout", "auto", "auto", "vertical", "horizontal"));
    private final FloatSetting low = add(new FloatSetting("count_low", 3f, 0f, 16f, 1f, FloatSetting.Format.INTEGER));
    private final BoolSetting zero = add(new BoolSetting("count_zero", false));
    private final List<Row> rows = new ArrayList<>();
    private final BoolSetting hand = add(new BoolSetting("count_hand", true));

    /** Room for the counter left of the offhand slot, in the widget's own units. */
    static float room(int screenWidth, float scale) {
        return (screenWidth / 2f - OFFHAND - CLEAR - PLACE.ox) / Math.max(0.01f, scale);
    }

    /** How many items stand in one line when a line may be {@code room} wide. */
    static int columns(int count, float cell, float room) {
        int fit = (int) Math.floor((room - 2f) / (cell + GAP));
        return Math.max(1, Math.min(Math.max(1, count), fit));
    }

    /** Width of lines of {@code columns} items. */
    static float width(int columns, float cell) {
        return 2 + columns * (cell + GAP);
    }

    /** Height of {@code lines} lines of items. */
    static float height(int lines) {
        return 2 + Math.max(1, lines) * LINE;
    }

    public ItemCounterModule() {
        super(ModuleIds.ITEM_COUNTER, ModuleCategory.INTERFACE, false);
        rows.add(new Row(add(new BoolSetting("count_totem", true)), Items.TOTEM_OF_UNDYING));
        rows.add(new Row(add(new BoolSetting("count_gapple", true)), Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE));
        rows.add(new Row(add(new BoolSetting("count_pearl", true)), Items.ENDER_PEARL));
        rows.add(new Row(add(new BoolSetting("count_arrow", true)), Items.ARROW, Items.SPECTRAL_ARROW, Items.TIPPED_ARROW));
        rows.add(new Row(add(new BoolSetting("count_crystal", false)), Items.END_CRYSTAL));
        rows.add(new Row(add(new BoolSetting("count_exp", false)), Items.EXPERIENCE_BOTTLE));
        rows.add(new Row(add(new BoolSetting("count_firework", false)), Items.FIREWORK_ROCKET));
        addPlate();
        hud(new Element());
    }

    private final class Element extends HudElement {
        private final ItemStack[] icons = new ItemStack[rows.size() + 1];
        private final String[] texts = new String[rows.size() + 1];
        private final boolean[] few = new boolean[rows.size() + 1];
        private int shown;
        private float textW;
        private ItemStack held = ItemStack.EMPTY;
        private int heldCount = -1;
        private String heldText = "";
        /** Items in one line; one line holds all of them unless the screen is too narrow. */
        private int columns = 1;

        Element() {
            super(ModuleIds.ITEM_COUNTER, ItemCounterModule.this, ItemCounterModule.this.style, PLACE);
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return shown > 0;
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            LocalPlayer player = client.player;
            Inventory inventory = player == null ? null : player.getInventory();
            ItemStack inHand = player == null || !hand.on() ? ItemStack.EMPTY : player.getMainHandItem();
            int same = 0;
            boolean counted = !inHand.isStackable();
            for (int r = 0; r < rows.size(); r++) {
                Row row = rows.get(r);
                row.count = 0;
                counted |= row.on.on() && row.counts(inHand.getItem());
            }
            for (int s = 0; inventory != null && s < inventory.getContainerSize(); s++) {
                ItemStack stack = Slots.at(inventory, s);
                if (stack.isEmpty()) {
                    continue;
                }
                for (int r = 0; r < rows.size(); r++) {
                    Row row = rows.get(r);
                    if (row.on.on() && row.counts(stack.getItem())) {
                        row.count += stack.getCount();
                    }
                }
                if (!counted && stack.is(inHand.getItem())) {
                    same += stack.getCount();
                }
            }
            shown = 0;
            for (int r = 0; r < rows.size(); r++) {
                Row row = rows.get(r);
                if (row.on.on() && (row.count > 0 || zero.on() || preview)) {
                    row.refresh();
                    put(row.icon(), row.text, row.count <= low.value());
                }
            }
            if (!counted && !inHand.isEmpty()) {
                if (same != heldCount) {
                    heldCount = same;
                    heldText = Integer.toString(same);
                }
                held = inHand;
                put(held, heldText, false);
            }
            textW = 0f;
            for (int i = 0; i < shown; i++) {
                textW = Math.max(textW, Txt.measureMono(texts[i], 1f, Weight.MEDIUM));
            }
            int n = Math.max(1, shown);
            if (vertical()) {
                columns = 1;
            } else if (layout.is("horizontal")) {
                columns = n;
            } else {
                columns = ItemCounterModule.columns(n, cell(), room(client.getWindow().getGuiScaledWidth(), position().scale));
            }
        }

        private void put(ItemStack icon, String text, boolean isFew) {
            icons[shown] = icon;
            texts[shown] = text;
            few[shown] = isFew;
            shown++;
        }

        private boolean vertical() {
            return layout.is("vertical");
        }

        private int lines() {
            return (Math.max(1, shown) + columns - 1) / columns;
        }

        private float cell() {
            return 16 + 3 + textW;
        }

        @Override
        public float width() {
            return vertical() ? 8 + cell() : ItemCounterModule.width(columns, cell());
        }

        @Override
        public float height() {
            return vertical() ? 6 + Math.max(1, shown) * LINE - 2 : ItemCounterModule.height(lines());
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            style.plate(g, width(), height());
            for (int i = 0; i < shown; i++) {
                float x = vertical() ? 4 : 4 + i % columns * (cell() + GAP);
                float y = vertical() ? 3 + i * LINE : 2 + i / columns * LINE;
                g.beforeOther();
                GuiPose.push(g.ctx());
                GuiPose.translate(g.ctx(), x, y);
                g.ctx().renderItem(icons[i], 0, 0);
                GuiPose.pop(g.ctx());
                g.flush();
                Txt.mono(g, texts[i], x + 19, y + 4.5f, 1f, few[i] ? Colors.WARN : Colors.BONE, Weight.MEDIUM, style.textShadow());
            }
        }
    }
}
