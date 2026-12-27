package dev.phasecore.module.impl.hud;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.Slots;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.visual.MoonDial;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Items of the inventory that are cooling down, with a filling moon and the seconds left. */
public final class CooldownsModule extends HudModule {
    private static final int MAX = 6;
    private static final int CELL = 24;
    private static final int PEARL_TICKS = 20;

    public CooldownsModule() {
        super(ModuleIds.COOLDOWNS, ModuleCategory.COMBAT, false);
        addStyle();
        hud(new Element());
    }

    /** Length of a cooldown in ticks from how far its progress fell; 0 while it is not known yet. */
    static int total(float before, float now, int ticks) {
        float fell = before - now;
        return ticks <= 0 || fell <= 1e-5f ? 0 : Math.round(ticks / fell);
    }

    /** "0.8", "12": tenths below ten seconds. */
    static String seconds(int tenths) {
        return tenths >= 100 ? Integer.toString((tenths + 9) / 10) : tenths / 10 + "." + tenths % 10;
    }

    private final class Element extends HudElement {
        private final ItemStack[] icons = new ItemStack[MAX];
        private final Item[] items = new Item[MAX];
        private final float[] progress = new float[MAX];
        private final int[] total = new int[MAX];
        private final int[] tenths = new int[MAX];
        private final String[] texts = new String[MAX];
        private int count;
        private int seenAge = -1;
        private LocalPlayer seenBy;
        private boolean sample;

        Element() {
            super(ModuleIds.COOLDOWNS, CooldownsModule.this, CooldownsModule.this.style, new HudPosition(0.5f, 0.5f, 0, 36));
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return count > 0;
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            LocalPlayer player = client.player;
            if (sample || player != seenBy) {
                sample = false;
                count = 0;
                seenBy = player;
                seenAge = -1;
            }
            if (player != null && player.tickCount != seenAge) {
                int passed = seenAge < 0 ? 0 : player.tickCount - seenAge;
                seenAge = player.tickCount;
                tick(player, passed);
            }
            if (preview && count == 0) {
                sample = true;
                add(new ItemStack(Items.ENDER_PEARL), 0.6f);
                total[0] = PEARL_TICKS;
                time(0);
            }
        }

        private void tick(LocalPlayer player, int passed) {
            int kept = 0;
            for (int i = 0; i < count; i++) {
                float now = GameCompat.cooldown(player, icons[i], 0f);
                if (now <= 0f) {
                    continue;
                }
                // a new cooldown of the same item starts over
                total[kept] = now > progress[i] ? 0 : total[i] > 0 ? total[i] : total(progress[i], now, passed);
                items[kept] = items[i];
                icons[kept] = icons[i];
                texts[kept] = texts[i];
                tenths[kept] = tenths[i];
                progress[kept] = now;
                time(kept++);
            }
            count = kept;
            Inventory inventory = player.getInventory();
            for (int s = 0; s < inventory.getContainerSize() && count < MAX; s++) {
                ItemStack stack = Slots.at(inventory, s);
                if (!stack.isEmpty() && !known(stack.getItem())) {
                    float now = GameCompat.cooldown(player, stack, 0f);
                    if (now > 0f) {
                        add(stack.copyWithCount(1), now);
                    }
                }
            }
        }

        private boolean known(Item item) {
            for (int i = 0; i < count; i++) {
                if (items[i] == item) {
                    return true;
                }
            }
            return false;
        }

        private void add(ItemStack stack, float now) {
            icons[count] = stack;
            items[count] = stack.getItem();
            progress[count] = now;
            total[count] = 0;
            tenths[count] = -1;
            texts[count] = "";
            count++;
        }

        private void time(int i) {
            int left = total[i] <= 0 ? -1 : Math.max(1, Math.round(progress[i] * total[i] / 2f));
            if (left != tenths[i]) {
                tenths[i] = left;
                texts[i] = left < 0 ? "" : seconds(left);
            }
        }

        @Override
        public float width() {
            return 4 + Math.max(1, count) * CELL;
        }

        @Override
        public float height() {
            return 30;
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            style.plate(g, width(), height());
            float delta = GameCompat.partialTick(client);
            for (int i = 0; i < count; i++) {
                float x = 2 + i * CELL;
                g.beforeOther();
                GuiPose.push(g.ctx());
                GuiPose.translate(g.ctx(), x + (CELL - 16) / 2f, 3f);
                g.ctx().renderItem(icons[i], 0, 0);
                GuiPose.pop(g.ctx());
                g.flush();
                float p = sample || client.player == null ? progress[i]
                        : GameCompat.cooldown(client.player, icons[i], delta);
                float w = Txt.measureMono(texts[i], 0.75f, Weight.MEDIUM);
                float left = x + (CELL - 8f - w) / 2f;
                MoonDial.draw(g, left + 3f, 24.5f, 2.8f, 1f - p, style.accent());
                Txt.mono(g, texts[i], left + 8f, 21.8f, 0.75f, Colors.BONE, Weight.MEDIUM, style.textShadow());
            }
        }
    }
}
