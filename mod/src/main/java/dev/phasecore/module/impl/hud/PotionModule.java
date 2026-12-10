package dev.phasecore.module.impl.hud;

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
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.texture.Sprite;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffectUtil;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Active effects with icon, level and time left; strings change once per second at most. */
public final class PotionModule extends HudModule {
    private static final int MAX = 12;
    private static final Comparator<StatusEffectInstance> LONGEST_FIRST =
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
        private final List<RegistryEntry<StatusEffect>> types = new ArrayList<>();
        private final List<StatusEffectInstance> effects = new ArrayList<>();
        private final StatusEffectInstance[] sample = new StatusEffectInstance[2];
        private final String[] names = new String[MAX];
        private final String[] times = new String[MAX];
        private final boolean[] ending = new boolean[MAX];
        private final long[] keys = new long[MAX];
        private int count;
        private float textW;
        private int epoch = -1;
        private ClientPlayerEntity seenBy;
        private int seenAge = -1;
        private boolean seenLevel;

        Element() {
            super(ModuleIds.POTIONS, PotionModule.this, PotionModule.this.style, PLACE);
        }

        @Override
        protected boolean hasContent(MinecraftClient client) {
            return count > 0;
        }

        @Override
        public void update(MinecraftClient client, boolean preview) {
            ClientPlayerEntity player = client.player;
            boolean langChanged = epoch != Txt.epoch();
            if (!preview && player != null && player == seenBy && player.age == seenAge && seenLevel == showLevel.on()
                    && !langChanged) {
                // effects only change on ticks; the text width still follows the HUD scale
                measure();
                return;
            }
            seenBy = preview ? null : player;
            seenAge = player == null ? -1 : player.age;
            seenLevel = showLevel.on();
            effects.clear();
            if (player != null) {
                for (StatusEffectInstance e : player.getStatusEffects()) {
                    if (e.shouldShowIcon()) {
                        effects.add(e);
                    }
                }
            }
            if (effects.isEmpty() && preview) {
                if (sample[0] == null) {
                    sample[0] = new StatusEffectInstance(StatusEffects.SPEED, 20 * 95, 1);
                    sample[1] = new StatusEffectInstance(StatusEffects.STRENGTH, 20 * 8, 0);
                }
                effects.add(sample[0]);
                effects.add(sample[1]);
            }
            effects.sort(LONGEST_FIRST);
            float tickRate = client.world != null ? client.world.getTickManager().getTickRate() : 20f;
            epoch = Txt.epoch();
            if (langChanged) {
                // rows without an effect right now would keep the old language
                Arrays.fill(names, null);
            }
            count = Math.min(MAX, effects.size());
            types.clear();
            for (int i = 0; i < count; i++) {
                StatusEffectInstance e = effects.get(i);
                types.add(e.getEffectType());
                long key = ((long) e.getEffectType().hashCode() << 32) ^ ((long) e.getAmplifier() << 24)
                        ^ (e.isInfinite() ? -1 : e.getDuration() / 20) ^ (showLevel.on() ? 1L << 62 : 0);
                if (keys[i] != key || names[i] == null) {
                    keys[i] = key;
                    String name = Text.translatable(e.getTranslationKey()).getString();
                    if (showLevel.on() && e.getAmplifier() > 0 && e.getAmplifier() < 10) {
                        name += " " + Text.translatable("enchantment.level." + (e.getAmplifier() + 1)).getString();
                    }
                    names[i] = name;
                    times[i] = StatusEffectUtil.getDurationText(e, 1f, tickRate).getString();
                    ending[i] = !e.isInfinite() && e.getDuration() < 20 * 10;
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
        public void render(Gfx g, MinecraftClient client, boolean preview) {
            style.plate(g, width(), height());
            boolean sh = style.textShadow();
            for (int i = 0; i < count; i++) {
                float y = 4 + i * 20;
                Sprite sprite = client.getStatusEffectSpriteManager().getSprite(types.get(i));
                g.beforeOther();
                g.ctx().drawSprite(5, (int) y + 1, 0, 16, 16, sprite);
                g.flush();
                Txt.draw(g, names[i], 25, y + 1.5f, 1f, Colors.BONE, sh);
                Txt.mono(g, times[i], 25, y + 11f, 0.8f, ending[i] ? Colors.WARN : Colors.DUST, Weight.MEDIUM, sh);
            }
        }
    }
}
