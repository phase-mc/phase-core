package dev.phasecore.module.impl.hud;

import dev.phasecore.compat.GuiPose;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Worn armour and held items with durability as a number, a percentage or the vanilla bar. */
public final class ArmorModule extends HudModule {
    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

    private final ChoiceSetting layout = add(new ChoiceSetting("layout", "vertical", "vertical", "horizontal"));
    private final ChoiceSetting durability = add(new ChoiceSetting("durability", "number", "number", "percent", "bar"));
    private final BoolSetting showHands = add(new BoolSetting("show_hands", true));

    public ArmorModule() {
        super(ModuleIds.ARMOR, ModuleCategory.INTERFACE, true);
        addPlate();
        hud(new Element());
    }

    private final class Element extends HudElement {
        private final ItemStack[] stacks = new ItemStack[SLOTS.length];
        private final String[] texts = new String[SLOTS.length];
        private final int[] colors = new int[SLOTS.length];
        private final int[] lastDamage = new int[SLOTS.length];
        private final int[] lastCount = new int[SLOTS.length];
        private int count;
        private float textW;
        private ItemStack[] sample;

        Element() {
            super(ModuleIds.ARMOR, ArmorModule.this, ArmorModule.this.style, new HudPosition(1f, 1f, -4, -4));
            for (int i = 0; i < SLOTS.length; i++) {
                stacks[i] = ItemStack.EMPTY;
                texts[i] = "";
                lastDamage[i] = Integer.MIN_VALUE;
            }
        }

        private ItemStack[] sample() {
            if (sample == null) {
                ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                sword.setDamageValue(312);
                ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
                chest.setDamageValue(120);
                sample = new ItemStack[]{new ItemStack(Items.DIAMOND_HELMET), chest, new ItemStack(Items.DIAMOND_LEGGINGS),
                        new ItemStack(Items.DIAMOND_BOOTS), sword, new ItemStack(Items.TOTEM_OF_UNDYING)};
            }
            return sample;
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return count > 0;
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            LocalPlayer player = client.player;
            boolean useSample = preview && (player == null || isEmpty(player));
            count = 0;
            float maxW = 0;
            for (int i = 0; i < SLOTS.length; i++) {
                if (!showHands.on() && i >= 4) {
                    continue;
                }
                ItemStack stack = useSample ? sample()[i] : (player == null ? ItemStack.EMPTY : player.getItemBySlot(SLOTS[i]));
                if (stack.isEmpty()) {
                    continue;
                }
                int k = count++;
                int dmg = stack.isDamageableItem() ? stack.getDamageValue() : -1;
                if (stacks[k] != stack || lastDamage[k] != dmg || lastCount[k] != stack.getCount()) {
                    stacks[k] = stack;
                    lastDamage[k] = dmg;
                    lastCount[k] = stack.getCount();
                    rebuild(k, stack);
                }
                maxW = Math.max(maxW, Txt.measureMono(texts[k], 1f, Weight.MEDIUM));
            }
            textW = maxW;
        }

        private boolean isEmpty(LocalPlayer player) {
            for (EquipmentSlot slot : SLOTS) {
                if (!player.getItemBySlot(slot).isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        private void rebuild(int k, ItemStack stack) {
            if (stack.isDamageableItem() && !durability.is("bar")) {
                int max = stack.getMaxDamage();
                int left = max - stack.getDamageValue();
                float f = max > 0 ? left / (float) max : 1f;
                texts[k] = durability.is("percent") ? Math.round(f * 100f) + "%" : Integer.toString(left);
                colors[k] = f > 0.5f ? Colors.BONE : (f > 0.2f ? Colors.WARN : Colors.DANGER);
            } else if (!stack.isDamageableItem() && stack.getCount() > 1) {
                texts[k] = Integer.toString(stack.getCount());
                colors[k] = Colors.BONE;
            } else {
                texts[k] = "";
                colors[k] = Colors.BONE;
            }
        }

        private boolean vertical() {
            return layout.is("vertical");
        }

        @Override
        public float width() {
            if (vertical()) {
                return 8 + 16 + (textW > 0 ? 4 + textW : 0);
            }
            return 8 + Math.max(1, count) * 18 - 2 + (textW > 18 ? textW - 16 : 0);
        }

        @Override
        public float height() {
            if (vertical()) {
                return 8 + Math.max(1, count) * 18 - 2;
            }
            return 8 + 16 + (textW > 0 ? 8 : 0);
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            style.plate(g, width(), height());
            boolean bar = durability.is("bar");
            for (int k = 0; k < count; k++) {
                ItemStack stack = stacks[k];
                float ix = vertical() ? 4 : 4 + k * 18;
                float iy = vertical() ? 4 + k * 18 : 4;
                g.beforeOther();
                GuiPose.push(g.ctx());
                GuiPose.translate(g.ctx(), ix, iy);
                g.ctx().renderItem(stack, 0, 0);
                if (bar) {
                    g.ctx().renderItemDecorations(Txt.font(), stack, 0, 0);
                }
                GuiPose.pop(g.ctx());
                g.flush();
                if (!texts[k].isEmpty()) {
                    if (vertical()) {
                        Txt.mono(g, texts[k], ix + 20, iy + 4.5f, 1f, colors[k], Weight.MEDIUM, style.textShadow());
                    } else {
                        float tw = Txt.measureMono(texts[k], 0.75f, Weight.MEDIUM);
                        Txt.mono(g, texts[k], ix + 8 - tw / 2f, iy + 17.5f, 0.75f, colors[k], Weight.MEDIUM, style.textShadow());
                    }
                }
            }
        }
    }
}
