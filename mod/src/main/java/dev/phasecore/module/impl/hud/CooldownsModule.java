package dev.phasecore.module.impl.hud;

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
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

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
        private ClientPlayerEntity seenBy;
        private boolean sample;

        Element() {
            super(ModuleIds.COOLDOWNS, CooldownsModule.this, CooldownsModule.this.style, new HudPosition(0.5f, 0.5f, 0, 36));
        }

        @Override
        protected boolean hasContent(MinecraftClient client) {
            return count > 0;
        }

        @Override
        public void update(MinecraftClient client, boolean preview) {
            ClientPlayerEntity player = client.player;
            if (sample || player != seenBy) {
                sample = false;
                count = 0;
                seenBy = player;
                seenAge = -1;
            }
            if (player != null && player.age != seenAge) {
                int passed = seenAge < 0 ? 0 : player.age - seenAge;
                seenAge = player.age;
                tick(player, passed);
            }
            if (preview && count == 0) {
                sample = true;
                add(new ItemStack(Items.ENDER_PEARL), 0.6f);
                total[0] = PEARL_TICKS;
                time(0);
            }
        }

        private void tick(ClientPlayerEntity player, int passed) {
            int kept = 0;
            for (int i = 0; i < count; i++) {
                float now = player.getItemCooldownManager().getCooldownProgress(items[i], 0f);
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
            PlayerInventory inventory = player.getInventory();
            for (int s = 0; s < inventory.size() && count < MAX; s++) {
                ItemStack stack = Slots.at(inventory, s);
                if (!stack.isEmpty() && !known(stack.getItem())) {
                    float now = player.getItemCooldownManager().getCooldownProgress(stack.getItem(), 0f);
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
        public void render(Gfx g, MinecraftClient client, boolean preview) {
            style.plate(g, width(), height());
            float delta = client.getRenderTickCounter().getTickDelta(false);
            for (int i = 0; i < count; i++) {
                float x = 2 + i * CELL;
                g.beforeOther();
                g.ctx().getMatrices().push();
                g.ctx().getMatrices().translate(x + (CELL - 16) / 2f, 3f, 0f);
                g.ctx().drawItem(icons[i], 0, 0);
                g.ctx().getMatrices().pop();
                g.flush();
                float p = sample || client.player == null ? progress[i]
                        : client.player.getItemCooldownManager().getCooldownProgress(items[i], delta);
                float w = Txt.measureMono(texts[i], 0.75f, Weight.MEDIUM);
                float left = x + (CELL - 8f - w) / 2f;
                MoonDial.draw(g, left + 3f, 24.5f, 2.8f, 1f - p, style.accent());
                Txt.mono(g, texts[i], left + 8f, 21.8f, 0.75f, Colors.BONE, Weight.MEDIUM, style.textShadow());
            }
        }
    }
}
