package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.skin.LocalSkin;
import dev.phasecore.skin.SkinSettings;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Quaternionf;

/**
 * «Маскот»: a small moon with two eyes that floats by the player's shoulder, bobs slowly and lags a little behind turns
 * and steps. Three looks of the wardrobe: «Спутник» (bone with a dark half), «Уголёк» (dark with a warm lit side) and
 * «Иней» (ice). The choice lives in skin.json, shared with the launcher; the picker here writes it back and keeps every
 * other field. Only the player sees it: nothing about it goes over the network.
 */
public final class Mascot extends Module {
    /** Radius of the body at size 1, blocks. */
    public static final float RADIUS = 0.15f;
    private static final int LON = 14;
    private static final int LAT = 8;
    private static final float[] UX = new float[(LAT + 1) * (LON + 1)];
    private static final float[] UY = new float[(LAT + 1) * (LON + 1)];
    private static final float[] UZ = new float[(LAT + 1) * (LON + 1)];
    private static final int EYE = 8;
    private static final float[] EYE_COS = new float[EYE + 1];
    private static final float[] EYE_SIN = new float[EYE + 1];

    static {
        for (int la = 0; la <= LAT; la++) {
            double theta = Math.PI * la / LAT;
            for (int lo = 0; lo <= LON; lo++) {
                double phi = 2 * Math.PI * lo / LON;
                int i = la * (LON + 1) + lo;
                UX[i] = (float) (Math.sin(theta) * Math.cos(phi));
                UY[i] = (float) Math.cos(theta);
                UZ[i] = (float) (Math.sin(theta) * Math.sin(phi));
            }
        }
        for (int i = 0; i <= EYE; i++) {
            EYE_COS[i] = (float) Math.cos(2 * Math.PI * i / EYE);
            EYE_SIN[i] = (float) Math.sin(2 * Math.PI * i / EYE);
        }
    }

    public final ChoiceSetting kind = add(new ChoiceSetting("mascot", "none", "none", "sputnik", "ember", "ice"));
    private final FloatSetting size = add(new FloatSetting("mascot_size", 1f, 0.6f, 1.6f, 0.1f, FloatSetting.Format.MULTIPLIER));
    private final BoolSetting firstPerson = add(new BoolSetting("mascot_first_person", false));

    private final Quaternionf turn = new Quaternionf();
    private final int[] colors = new int[(LAT + 1) * (LON + 1)];
    private boolean syncing;
    private boolean placed;
    private World placedIn;
    private double mx;
    private double my;
    private double mz;
    private float myaw;

    public Mascot() {
        super(ModuleIds.MASCOT, ModuleCategory.CHARACTER, true);
        kind.notSaved();
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.on(Features.mascot) && !ShadowPass.active()) {
                Features.mascot.world(context);
            }
        });
    }

    /** The look: colours of the lit side, the night side and the eyes. */
    public record Look(int day, int night, int eyes) {
    }

    private static final Look SPUTNIK = new Look(Colors.BONE, 0xFF2B2A2E, 0xFF141416);
    private static final Look EMBER = new Look(Colors.SUN, 0xFF231C16, 0xFFF6E7C9);
    private static final Look ICE = new Look(Colors.ICE, 0xFF1B2B3B, 0xFF0E1822);

    /** Colours of a mascot, or null for "none". */
    public static Look look(String id) {
        return switch (id) {
            case "sputnik" -> SPUTNIK;
            case "ember" -> EMBER;
            case "ice" -> ICE;
            default -> null;
        };
    }

    /** The mascot now (the shared choice of skin.json). */
    public String chosen() {
        return kind.get();
    }

    public float size() {
        return size.value();
    }

    /** Takes over a choice made in the launcher or written to skin.json while the game runs. */
    public void tick(MinecraftClient client) {
        String stored = LocalSkin.get().mascot();
        if (!stored.equals(kind.get())) {
            syncing = true;
            kind.set(stored);
            syncing = false;
        }
    }

    @Override
    protected void onSettingChanged(Setting<?> setting) {
        if (setting == kind && !syncing && SkinSettings.knownMascot(kind.get())) {
            LocalSkin.get().setMascot(kind.get());
        }
    }

    @Override
    protected void onDisable() {
        placed = false;
    }

    private void world(WorldRenderContext context) {
        Look look = look(kind.get());
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity p = client.player;
        if (look == null || p == null || client.world == null || !(context.consumers() instanceof VertexConsumerProvider.Immediate consumers)
                || context.matrixStack() == null) {
            placed = false;
            return;
        }
        Camera camera = context.camera();
        float delta = context.tickCounter().getTickDelta(false);
        // where it wants to be: by the right shoulder, a little behind, bobbing slowly
        float scale = p.getScale();
        float body = MathHelper.lerpAngleDegrees(delta, p.prevBodyYaw, p.bodyYaw) * MathHelper.RADIANS_PER_DEGREE;
        float head = MathHelper.lerpAngleDegrees(delta, p.prevHeadYaw, p.headYaw);
        double fx = -MathHelper.sin(body);
        double fz = MathHelper.cos(body);
        double rx = -fz;
        double rz = fx;
        float bob = Motion.reduced() ? 0f : 0.06f * MathHelper.sin(Motion.seconds() * 1.7f);
        double side = 0.62 * scale;
        double tx = MathHelper.lerp(delta, p.lastRenderX, p.getX()) + rx * side - fx * 0.14 * scale;
        double ty = MathHelper.lerp(delta, p.lastRenderY, p.getY()) + (p.isInSneakingPose() ? 1.32 : 1.6) * scale + bob;
        double tz = MathHelper.lerp(delta, p.lastRenderZ, p.getZ()) + rz * side - fz * 0.14 * scale;
        float dt = Motion.frameSeconds();
        double dx = tx - mx;
        double dy = ty - my;
        double dz = tz - mz;
        if (!placed || placedIn != client.world || dx * dx + dy * dy + dz * dz > 36.0) {
            mx = tx;
            my = ty;
            mz = tz;
            myaw = head;
            placed = true;
            placedIn = client.world;
        } else {
            float k = 1f - (float) Math.exp(-dt * 6f);
            mx += dx * k;
            my += dy * k;
            mz += dz * k;
            myaw += MathHelper.wrapDegrees(head - myaw) * (1f - (float) Math.exp(-dt * 4f));
        }
        if (p.isInvisible() || p.isSpectator() || !firstPerson.on() && !camera.isThirdPerson() && camera.getFocusedEntity() == p) {
            return;
        }
        Vec3d cam = camera.getPos();
        MatrixStack m = context.matrixStack();
        m.push();
        m.translate(mx - cam.x, my - cam.y, mz - cam.z);
        float yaw = -myaw * MathHelper.RADIANS_PER_DEGREE;
        m.multiply(turn.rotationY(yaw));
        VertexConsumer v = consumers.getBuffer(WorldLayers.SOLID);
        body(v, m.peek(), RADIUS * size.value() * scale, yaw, look);
        m.pop();
        consumers.draw(WorldLayers.SOLID);
    }

    /** The round body lit from the side, then the two eyes just over its surface, facing where it looks (+Z). */
    private void body(VertexConsumer v, MatrixStack.Entry e, float r, float yaw, Look look) {
        float c = MathHelper.cos(yaw);
        float s = MathHelper.sin(yaw);
        for (int i = 0; i < colors.length; i++) {
            // the light is fixed in the world, the body turns: its normals go to the world by the same yaw
            float wx = UX[i] * c + UZ[i] * s;
            float wz = -UX[i] * s + UZ[i] * c;
            colors[i] = color(look, MoonLight.lit(wx, UY[i], wz));
        }
        for (int la = 0; la < LAT; la++) {
            for (int lo = 0; lo < LON; lo++) {
                int a = la * (LON + 1) + lo;
                int b = a + LON + 1;
                put(v, e, a, r);
                put(v, e, b, r);
                put(v, e, b + 1, r);
                put(v, e, a + 1, r);
            }
        }
        float ex = 0.34f;
        float ey = 0.14f;
        eye(v, e, r, ex, ey, look.eyes());
        eye(v, e, r, -ex, ey, look.eyes());
    }

    private void put(VertexConsumer v, MatrixStack.Entry e, int i, float r) {
        v.vertex(e, UX[i] * r, UY[i] * r, UZ[i] * r).color(colors[i]);
    }

    /** The lit side of the look, its night side and a warm touch on the terminator between them. */
    static int color(Look look, float lit) {
        int c = Colors.lerp(look.night(), look.day(), lit);
        return Colors.lerp(c, Colors.MOONLIGHT, 0.18f * MoonLight.edge(lit)) | 0xFF000000;
    }

    /** A small upright oval on the front of the body, a hair above the surface so it never fights with it. */
    private static void eye(VertexConsumer v, MatrixStack.Entry e, float r, float x, float y, int color) {
        float z = (float) Math.sqrt(Math.max(0f, 1f - x * x - y * y));
        // the eye's own frame: d out of the body, u across, w up along the surface
        float ux = z;
        float uz = -x;
        float ul = (float) Math.sqrt(ux * ux + uz * uz);
        ux /= ul;
        uz /= ul;
        float wx = y * uz;
        float wy = z * ux - x * uz;
        float wz = -y * ux;
        float cx = x * r * 1.012f;
        float cy = y * r * 1.012f;
        float cz = z * r * 1.012f;
        float ax = 0.1f * r;
        float ay = 0.16f * r;
        for (int i = 0; i < EYE; i++) {
            float x0 = cx + ux * EYE_COS[i] * ax + wx * EYE_SIN[i] * ay;
            float y0 = cy + wy * EYE_SIN[i] * ay;
            float z0 = cz + uz * EYE_COS[i] * ax + wz * EYE_SIN[i] * ay;
            float x1 = cx + ux * EYE_COS[i + 1] * ax + wx * EYE_SIN[i + 1] * ay;
            float y1 = cy + wy * EYE_SIN[i + 1] * ay;
            float z1 = cz + uz * EYE_COS[i + 1] * ax + wz * EYE_SIN[i + 1] * ay;
            v.vertex(e, cx, cy, cz).color(color);
            v.vertex(e, x0, y0, z0).color(color);
            v.vertex(e, x1, y1, z1).color(color);
            v.vertex(e, cx, cy, cz).color(color);
        }
    }
}
