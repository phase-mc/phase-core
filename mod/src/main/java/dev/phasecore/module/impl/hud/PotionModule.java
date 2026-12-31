package dev.phasecore.module.impl.hud;

import dev.phasecore.compat.GuiImages;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Active effects with icon, level and time left; strings change once per second at most. */
public final class PotionModule extends HudModule {
    private static final int MAX = 12;
    private static final Comparator<MobEffectInstance> LONGEST_FIRST =
            (a, b) -> Integer.compare(b.getDuration(), a.getDuration());
    /** Left, a little under the middle: between the coordinates and the target card. */
    static final HudPosition PLACE = new HudPosition(0f, 0.5f, 4, 10);
    private final BoolSetting showLevel = add(new BoolSetting("show_level", true));

    /** Height of the widget with {@code count} effects (one row is kept for the editor). */
    static float height(int count) {
        return 4 + Math.max(1, count) * 20;
    }

    public PotionModule() {
        super(ModuleIds.POTIONS, ModuleCategory.INTERFACE, true);
        addPlate();
        hud(new Element());
    }

    private final class Element extends HudElement {
        private final List<Holder<MobEffect>> types = new ArrayList<>();
        private final List<MobEffectInstance> effects = new ArrayList<>();
        private final MobEffectInstance[] sample = new MobEffectInstance[2];
        private final String[] names = new String[MAX];
        private final String[] times = new String[MAX];
        private final boolean[] ending = new boolean[MAX];
        private final long[] keys = new long[MAX];
        private int count;
        private float textW;
        private int epoch = -1;
        private LocalPlayer seenBy;
        private int seenAge = -1;
        private boolean seenLevel;

        Element() {
            super(ModuleIds.POTIONS, PotionModule.this, PotionModule.this.style, PLACE);
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return count > 0;
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            LocalPlayer player = client.player;
            boolean langChanged = epoch != Txt.epoch();
            if (!preview && player != null && player == seenBy && player.tickCount == seenAge && seenLevel == showLevel.on()
                    && !langChanged) {
                // effects only change on ticks; the text width still follows the HUD scale
                measure();
                return;
            }
            seenBy = preview ? null : player;
            seenAge = player == null ? -1 : player.tickCount;
            seenLevel = showLevel.on();
            effects.clear();
            if (player != null) {
                for (MobEffectInstance e : player.getActiveEffects()) {
                    if (e.showIcon()) {
                        effects.add(e);
                    }
                }
            }
            if (effects.isEmpty() && preview) {
                if (sample[0] == null) {
                    //? if >=1.21.9 {
                    /*sample[0] = new MobEffectInstance(MobEffects.SPEED, 20 * 95, 1);
                    sample[1] = new MobEffectInstance(MobEffects.STRENGTH, 20 * 8, 0);
                    *///?} else {
                    sample[0] = new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 20 * 95, 1);
                    sample[1] = new MobEffectInstance(MobEffects.DAMAGE_BOOST, 20 * 8, 0);
                    //?}
                }
                effects.add(sample[0]);
                effects.add(sample[1]);
            }
            effects.sort(LONGEST_FIRST);
            //? if >=1.21 {
            float tickRate = client.level != null ? client.level.tickRateManager().tickrate() : 20f;
            //?}
            epoch = Txt.epoch();
            if (langChanged) {
                // rows without an effect right now would keep the old language
                Arrays.fill(names, null);
            }
            count = Math.min(MAX, effects.size());
            types.clear();
            for (int i = 0; i < count; i++) {
                MobEffectInstance e = effects.get(i);
                types.add(e.getEffect());
                long key = ((long) e.getEffect().hashCode() << 32) ^ ((long) e.getAmplifier() << 24)
                        ^ (e.isInfiniteDuration() ? -1 : e.getDuration() / 20) ^ (showLevel.on() ? 1L << 62 : 0);
                if (keys[i] != key || names[i] == null) {
                    keys[i] = key;
                    String name = Component.translatable(e.getDescriptionId()).getString();
                    if (showLevel.on() && e.getAmplifier() > 0 && e.getAmplifier() < 10) {
                        name += " " + Component.translatable("enchantment.level." + (e.getAmplifier() + 1)).getString();
                    }
                    names[i] = name;
                    //? if >=1.21 {
                    times[i] = MobEffectUtil.formatDuration(e, 1f, tickRate).getString();
                    //?} else
                    /*times[i] = MobEffectUtil.formatDuration(e, 1f).getString();*/
                    ending[i] = !e.isInfiniteDuration() && e.getDuration() < 20 * 10;
                }
            }
            measure();
        }

        private void measure() {
            float maxW = 0;
            for (int i = 0; i < count; i++) {
                maxW = Math.max(maxW, Math.max(Txt.measure(names[i], 1f), Txt.measureMono(times[i], 0.8f, Weight.MEDIUM)));
            }
            textW = maxW;
        }

        @Override
        public float width() {
            return 4 + 18 + 3 + textW + 5;
        }

        @Override
        public float height() {
            return PotionModule.height(count);
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            style.plate(g, width(), height());
            boolean sh = style.textShadow();
            for (int i = 0; i < count; i++) {
                float y = 4 + i * 20;
                g.beforeOther();
                GuiImages.effect(g.ctx(), types.get(i), 5, (int) y + 1, 16);
                g.flush();
                Txt.draw(g, names[i], 25, y + 1.5f, 1f, Colors.BONE, sh);
                Txt.mono(g, times[i], 25, y + 11f, 0.8f, ending[i] ? Colors.WARN : Colors.DUST, Weight.MEDIUM, sh);
            }
        }
    }
}
