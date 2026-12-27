package dev.phasecore.visual;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.hud.Notices;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * When a totem saves someone (the player or anyone in sight): a ring of moon shards bursts out of them in the accent,
 * and every player's totems are counted until they die or the world changes; the count shows on the target card and,
 * if wanted, other players' totems as a quiet line on the Island. The game's own totem on screen can be made smaller;
 * it is never hidden unless the player asks for that in «Clean view».
 */
public final class TotemPops extends Module {
    private static final int SHARDS = 20;

    private final BoolSetting burst = add(new BoolSetting("totem_burst", true));
    private final ColorSetting color = add(ColorSetting.themed("totem_color", ColorSetting.THEME));
    private final BoolSetting count = add(new BoolSetting("totem_count", true));
    private final BoolSetting others = add(new BoolSetting("totem_others", false));
    private final FloatSetting screen = add(new FloatSetting("totem_screen", 1f, 0.3f, 1f, 0.05f, FloatSetting.Format.PERCENT));

    public TotemPops() {
        super(ModuleIds.TOTEM, ModuleCategory.COMBAT, false);
        color.visibleWhen(burst::on);
    }

    /** Size of the game's totem animation on screen, 1 for the game's own. */
    public float screenScale() {
        return isActive() ? screen.value() : 1f;
    }

    public int burstColor() {
        return color.argb();
    }

    /** Whether the target card shows totem counts. */
    public boolean counts() {
        return isActive() && count.on();
    }

    /** Called on entity status 35; {@code n} is the player's count so far (0 for creatures). */
    public void popped(Minecraft client, LivingEntity entity, int n) {
        if (burst.on() && client.player != null && !entity.isInvisibleTo(client.player)) {
            burst(entity);
        }
        if (others.on() && entity instanceof Player p && p != client.player && n > 0) {
            Notices.show(Notices.Kind.INFO, Txt.tr("phase-core.island.totem.other", GameCompat.name(p.getGameProfile()), n), 2000);
        }
    }

    /** A flat ring of shards around the body at chest height, a few stars between them. */
    private void burst(LivingEntity e) {
        double now = Motion.millis();
        double cx = e.getX();
        double cy = e.getY() + e.getBbHeight() * 0.55;
        double cz = e.getZ();
        int c = color.argb();
        int warm = Colors.lerp(c, Colors.MOONLIGHT, 0.35f);
        float turn = (float) (now % 3600.0 / 3600.0) * Mth.TWO_PI;
        for (int i = 0; i < SHARDS; i++) {
            float a = turn + Mth.TWO_PI * i / SHARDS;
            float speed = 2.6f + (i % 3) * 0.35f;
            float up = 0.35f + (i % 4) * 0.12f;
            boolean star = i % 5 == 0;
            MoonParticles.POOL.spawn(now, cx, cy, cz, Mth.cos(a) * speed, up, Mth.sin(a) * speed,
                    star ? 0.6f : 1.4f, 2.1f, star ? 900f : 1150f, star ? 0.11f : 0.1f,
                    star ? MoonParticles.STAR : MoonParticles.SHARD, i % 2 == 0 ? c : warm, i / (float) SHARDS);
        }
    }
}
