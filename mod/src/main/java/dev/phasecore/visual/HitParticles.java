package dev.phasecore.visual;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.SplittableRandom;

/**
 * A few particles of light at the point of each confirmed hit of the player: shards of the moon, sparks, rising
 * bubbles or small stars. A critical hit gives more and larger ones if the player wants. Only the player sees them.
 */
public final class HitParticles extends Module {
    private static final int[] SWATCHES = {Colors.BONE, Colors.MOONLIGHT, Colors.SUN, Colors.ICE, Colors.MINT, Colors.CORAL};

    private final ChoiceSetting shape = add(new ChoiceSetting("hp_shape", "shards", "shards", "sparks", "bubbles", "stars"));
    private final ColorSetting color = add(ColorSetting.themed("hp_color", ColorSetting.THEME, SWATCHES));
    private final FloatSetting amount = add(new FloatSetting("hp_amount", 10f, 4f, 24f, 1f, FloatSetting.Format.INTEGER));
    private final FloatSetting size = add(new FloatSetting("hp_size", 1f, 0.5f, 2f, 0.1f, FloatSetting.Format.MULTIPLIER));
    private final FloatSetting life = add(new FloatSetting("hp_life", 0.8f, 0.4f, 1.6f, 0.1f, FloatSetting.Format.NUMBER));
    private final BoolSetting crit = add(new BoolSetting("hp_crit", true));

    private final SplittableRandom random = new SplittableRandom();

    public HitParticles() {
        super(ModuleIds.HIT_PARTICLES, ModuleCategory.COMBAT, false);
    }

    public String shape() {
        return shape.get();
    }

    public int color() {
        return color.argb();
    }

    public float amount() {
        return amount.value();
    }

    public float size() {
        return size.value();
    }

    /** Life of a particle, seconds. */
    public float life() {
        return life.value();
    }

    /** A confirmed hit of the player at this point. */
    public void hit(Vec3 at, boolean critical) {
        boolean boost = critical && crit.on();
        int n = Math.round(amount.value() * (boost ? 1.6f : 1f));
        int kind = switch (shape.get()) {
            case "sparks" -> MoonParticles.SPARK;
            case "bubbles" -> MoonParticles.BUBBLE;
            case "stars" -> MoonParticles.STAR;
            default -> MoonParticles.SHARD;
        };
        int c = boost ? Colors.lerp(color.argb(), Colors.MOONLIGHT, 0.3f) : color.argb();
        double now = Motion.millis();
        float base = size.value() * (boost ? 1.25f : 1f);
        // the burst leans toward the one who hit, so it isn't swallowed by the target's body
        Vec3 eye = GameCompat.position(Minecraft.getInstance().gameRenderer.getMainCamera());
        double dx = eye.x - at.x;
        double dy = eye.y - at.y;
        double dz = eye.z - at.z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float ox = len > 1e-4 ? (float) (dx / len) : 0f;
        float oy = len > 1e-4 ? (float) (dy / len) : 0f;
        float oz = len > 1e-4 ? (float) (dz / len) : 0f;
        double sx = at.x + ox * 0.12;
        double sy = at.y + oy * 0.12;
        double sz0 = at.z + oz * 0.12;
        for (int i = 0; i < n; i++) {
            // a direction on the sphere, a little more up than down
            float u = (float) random.nextDouble(-0.6, 1.0);
            float a = (float) random.nextDouble(0, Mth.TWO_PI);
            float side = Mth.sqrt(1f - u * u);
            float speed = (float) random.nextDouble(1.1, 2.6) * (kind == MoonParticles.BUBBLE ? 0.45f : 1f);
            float vx = (side * Mth.cos(a) + ox * 0.9f) * speed;
            float vy = (u + oy * 0.9f) * speed;
            float vz = (side * Mth.sin(a) + oz * 0.9f) * speed;
            float gravity = switch (kind) {
                case MoonParticles.SPARK -> 7f;
                case MoonParticles.BUBBLE -> -1.4f;
                case MoonParticles.STAR -> 1.2f;
                default -> 4f;
            };
            float drag = kind == MoonParticles.SPARK ? 3.2f : 2.4f;
            float ms = life.value() * 1000f * (float) random.nextDouble(0.7, 1.15);
            float sz = base * (float) random.nextDouble(0.7, 1.2) * (kind == MoonParticles.SPARK ? 0.07f : 0.08f);
            MoonParticles.POOL.spawn(now, sx, sy, sz0, vx, vy, vz, gravity, drag, ms, sz, kind, c,
                    (float) random.nextDouble());
        }
    }
}
