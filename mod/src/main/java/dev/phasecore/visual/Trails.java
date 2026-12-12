package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;
import java.util.List;

/**
 * «Следы»: a ribbon behind the player, from the feet or the back, only while moving. The accent near the player fades
 * to bone along the length and dies out with age; one edge of the ribbon catches the side light warmly, the other one
 * stays on the night side. Points live in fixed rings, so nothing is allocated per frame.
 */
public final class Trails extends Module {
    public static final int POINTS = 96;
    private static final int FRIEND_SLOTS = 8;
    private static final double MIN_STEP = 0.07;
    /** A friend's ring is freed when the friend was not seen this long, ms. */
    private static final double FORGET_MS = 3000.0;
    /** How many lengthwise strips stand in for the light across the ribbon under a shader pack. */
    private static final int PACK_STRIPS = 12;

    private final ChoiceSetting from = add(new ChoiceSetting("trail_from", "feet", "feet", "spine"));
    private final ColorSetting color = add(ColorSetting.themed("trail_color", ColorSetting.THEME));
    private final FloatSetting length = add(new FloatSetting("trail_length", 3f, 1f, 8f, 0.5f, FloatSetting.Format.NUMBER));
    private final FloatSetting width = add(new FloatSetting("trail_width", 0.16f, 0.05f, 0.4f, 0.01f, FloatSetting.Format.NUMBER));
    private final FloatSetting life = add(new FloatSetting("trail_life", 0.8f, 0.3f, 2f, 0.1f, FloatSetting.Format.NUMBER));
    private final BoolSetting friends = add(new BoolSetting("trail_friends", false));

    private final TrailBuffer own = new TrailBuffer(POINTS);
    private final TrailBuffer[] others = new TrailBuffer[FRIEND_SLOTS];
    private final int[] owner = new int[FRIEND_SLOTS];
    private final double[] seen = new double[FRIEND_SLOTS];
    // points of the ribbon being drawn, relative to the camera
    private final float[] px = new float[POINTS + 1];
    private final float[] py = new float[POINTS + 1];
    private final float[] pz = new float[POINTS + 1];
    private final float[] pu = new float[POINTS + 1];
    private final float[] pa = new float[POINTS + 1];
    private double ax;
    private double ay;
    private double az;

    public Trails() {
        super(ModuleIds.TRAILS, ModuleCategory.CHARACTER, false);
        for (int i = 0; i < FRIEND_SLOTS; i++) {
            others[i] = new TrailBuffer(POINTS);
        }
        Arrays.fill(owner, -1);
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.trails != null && !ShadowPass.active()) {
                Features.trails.world(context);
            }
        });
    }

    @Override
    protected void onDisable() {
        own.clear();
        for (int i = 0; i < FRIEND_SLOTS; i++) {
            others[i].clear();
            owner[i] = -1;
        }
    }

    public int color() {
        return color.argb();
    }

    public boolean fromFeet() {
        return from.is("feet");
    }

    public float length() {
        return length.value();
    }

    public float width() {
        return width.value();
    }

    private void world(WorldRenderContext context) {
        if (!isActive() || !(context.consumers() instanceof VertexConsumerProvider.Immediate consumers) || context.matrixStack() == null) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) {
            return;
        }
        double now = Motion.millis();
        double lifeMs = life.value() * 1000.0;
        float delta = context.tickCounter().getTickDelta(false);
        Camera camera = context.camera();
        MatrixStack.Entry e = context.matrixStack().peek();
        VertexConsumer v = consumers.getBuffer(WorldLayers.QUADS);
        boolean any = follow(v, e, camera, client.player, own, delta, now, lifeMs);
        if (friends.on() && Features.on(Features.friends)) {
            List<AbstractClientPlayerEntity> players = client.world.getPlayers();
            for (int i = 0; i < players.size(); i++) {
                AbstractClientPlayerEntity p = players.get(i);
                if (p != client.player && Features.friends.isFriend(p)) {
                    int slot = slot(p.getId(), now);
                    if (slot >= 0) {
                        any |= follow(v, e, camera, p, others[slot], delta, now, lifeMs);
                    }
                }
            }
        }
        for (int i = 0; i < FRIEND_SLOTS; i++) {
            if (owner[i] >= 0 && now - seen[i] > FORGET_MS) {
                owner[i] = -1;
                others[i].clear();
            }
        }
        if (any) {
            consumers.draw(WorldLayers.QUADS);
        }
    }

    /** The ring of a friend, kept while the friend is seen. */
    private int slot(int id, double now) {
        int free = -1;
        for (int i = 0; i < FRIEND_SLOTS; i++) {
            if (owner[i] == id) {
                seen[i] = now;
                return i;
            }
            if (owner[i] < 0 && free < 0) {
                free = i;
            }
        }
        if (free >= 0) {
            owner[free] = id;
            seen[free] = now;
            others[free].clear();
        }
        return free;
    }

    /** Samples the player's anchor, forgets old points and draws the ribbon; true when anything was drawn. */
    private boolean follow(VertexConsumer v, MatrixStack.Entry e, Camera camera, AbstractClientPlayerEntity p, TrailBuffer b, float delta,
                           double now, double lifeMs) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (p.isSpectator() || (p == client.player ? p.isInvisible() : p.isInvisibleTo(client.player))) {
            b.clear();
            return false;
        }
        anchor(p, delta);
        b.push(ax, ay, az, now, MIN_STEP);
        b.prune(now, lifeMs);
        if (b.size() == 0) {
            return false;
        }
        return ribbon(v, e, camera.getPos(), b, now, lifeMs);
    }

    /** Where the ribbon starts: at the feet, or behind the small of the back. */
    private void anchor(AbstractClientPlayerEntity p, float delta) {
        ax = MathHelper.lerp(delta, p.lastRenderX, p.getX());
        ay = MathHelper.lerp(delta, p.lastRenderY, p.getY());
        az = MathHelper.lerp(delta, p.lastRenderZ, p.getZ());
        float scale = p.getScale();
        if (fromFeet()) {
            ay += 0.06 * scale;
            return;
        }
        float yaw = MathHelper.lerpAngleDegrees(delta, p.prevBodyYaw, p.bodyYaw) * MathHelper.RADIANS_PER_DEGREE;
        ay += (p.isInSneakingPose() ? 0.82 : 1.0) * scale;
        // behind the back: against the facing (−sin yaw, 0, cos yaw)
        ax += MathHelper.sin(yaw) * 0.28 * scale;
        az -= MathHelper.cos(yaw) * 0.28 * scale;
    }

    private boolean ribbon(VertexConsumer v, MatrixStack.Entry e, Vec3d cam, TrailBuffer b, double now, double lifeMs) {
        float maxLen = length.value();
        int n = 0;
        px[0] = (float) (ax - cam.x);
        py[0] = (float) (ay - cam.y);
        pz[0] = (float) (az - cam.z);
        pu[0] = 0f;
        pa[0] = 1f;
        n = 1;
        float total = 0f;
        for (int i = 0; i < b.size() && n <= POINTS; i++) {
            float x = (float) (b.x(i) - cam.x);
            float y = (float) (b.y(i) - cam.y);
            float z = (float) (b.z(i) - cam.z);
            float dx = x - px[n - 1];
            float dy = y - py[n - 1];
            float dz = z - pz[n - 1];
            float d = MathHelper.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < 1e-4f) {
                continue;
            }
            float age = (float) Math.min(1.0, (now - b.time(i)) / lifeMs);
            if (total + d >= maxLen) {
                float k = (maxLen - total) / d;
                px[n] = px[n - 1] + dx * k;
                py[n] = py[n - 1] + dy * k;
                pz[n] = pz[n - 1] + dz * k;
                pu[n] = 1f;
                pa[n] = 1f - age;
                n++;
                break;
            }
            total += d;
            px[n] = x;
            py[n] = y;
            pz[n] = z;
            pu[n] = total / maxLen;
            pa[n] = 1f - age;
            n++;
        }
        if (n < 2) {
            return false;
        }
        // a short ribbon still fades to nothing at its end
        if (pu[n - 1] < 1f) {
            float end = pu[n - 1];
            for (int i = 1; i < n; i++) {
                pu[i] = end <= 0f ? 1f : pu[i] / end;
            }
        }
        int accent = color.argb();
        int strips = ShadowPass.shaderPackInUse() ? PACK_STRIPS : 1;
        float half = width.value() * 0.5f;
        float sxPrev = 0f;
        float syPrev = 1f;
        float szPrev = 0f;
        float lxA = 0f, lyA = 0f, lzA = 0f, lxB = 0f, lyB = 0f, lzB = 0f;
        int cAPrev = 0;
        int cBPrev = 0;
        for (int i = 0; i < n; i++) {
            int i0 = Math.max(0, i - 1);
            int i1 = Math.min(n - 1, i + 1);
            float tx = px[i1] - px[i0];
            float ty = py[i1] - py[i0];
            float tz = pz[i1] - pz[i0];
            // the side of the ribbon: across the path and across the view, so it always faces the camera
            float sx = ty * pz[i] - tz * py[i];
            float sy = tz * px[i] - tx * pz[i];
            float sz = tx * py[i] - ty * px[i];
            float sl = MathHelper.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl < 1e-5f) {
                sx = sxPrev;
                sy = syPrev;
                sz = szPrev;
            } else {
                sx /= sl;
                sy /= sl;
                sz /= sl;
                if (i > 0 && sx * sxPrev + sy * syPrev + sz * szPrev < 0f) {
                    sx = -sx;
                    sy = -sy;
                    sz = -sz;
                }
            }
            sxPrev = sx;
            syPrev = sy;
            szPrev = sz;
            float u = pu[i];
            float w = half * (1f - 0.75f * u) * (0.35f + 0.65f * pa[i]);
            float fade = (float) Math.pow(1f - u, 1.3f) * pa[i];
            int base = Colors.lerp(accent, Colors.BONE, u * 0.85f);
            // each edge is lit by how much it faces the side light: one edge warm, the other on the night side
            float cos = sx * MoonLight.SUN_X + sy * MoonLight.SUN_Y + sz * MoonLight.SUN_Z;
            float litA = MoonLight.terminator(cos);
            float litB = MoonLight.terminator(-cos);
            int cA = Colors.withAlpha(MoonLight.shade(base, 0.3f + 0.7f * litA), 0.85f * fade * (0.5f + 0.5f * litA));
            int cB = Colors.withAlpha(MoonLight.shade(base, 0.3f + 0.7f * litB), 0.85f * fade * (0.5f + 0.5f * litB));
            float xA = px[i] + sx * w;
            float yA = py[i] + sy * w;
            float zA = pz[i] + sz * w;
            float xB = px[i] - sx * w;
            float yB = py[i] - sy * w;
            float zB = pz[i] - sz * w;
            if (i > 0 && strips == 1) {
                v.vertex(e, lxA, lyA, lzA).color(cAPrev);
                v.vertex(e, xA, yA, zA).color(cA);
                v.vertex(e, xB, yB, zB).color(cB);
                v.vertex(e, lxB, lyB, lzB).color(cBPrev);
            } else if (i > 0) {
                // shader packs may paint a whole triangle with the colour of one vertex: a warm and a dark edge on the
                // same quad would turn into saw teeth, so here every strip has one colour across
                for (int s = 0; s < strips; s++) {
                    float k0 = (float) s / strips;
                    float k1 = (float) (s + 1) / strips;
                    int c = Colors.lerp(cA, cB, (s + 0.5f) / strips);
                    v.vertex(e, lxA + (lxB - lxA) * k0, lyA + (lyB - lyA) * k0, lzA + (lzB - lzA) * k0).color(c);
                    v.vertex(e, xA + (xB - xA) * k0, yA + (yB - yA) * k0, zA + (zB - zA) * k0).color(c);
                    v.vertex(e, xA + (xB - xA) * k1, yA + (yB - yA) * k1, zA + (zB - zA) * k1).color(c);
                    v.vertex(e, lxA + (lxB - lxA) * k1, lyA + (lyB - lyA) * k1, lzA + (lzB - lzA) * k1).color(c);
                }
            }
            lxA = xA;
            lyA = yA;
            lzA = zA;
            lxB = xB;
            lyB = yB;
            lzB = zB;
            cAPrev = cA;
            cBPrev = cB;
        }
        return true;
    }
}
