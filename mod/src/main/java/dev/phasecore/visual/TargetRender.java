package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.CombatEvents;
import dev.phasecore.combat.FriendHits;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.combat.TargetRules;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;

/**
 * A mark in the world on the creature the player fights: the one hit last, or also the one under the crosshair within
 * reach. Four looks, all lit from the side like the moon: an orbit at the feet, a crescent around the body, a small mark
 * over the head and corner brackets. Behind walls it hides like everything else, unless the player allows otherwise
 * and the server rules do too. Friends' recent hits are marked here as well, with the friend's own colour.
 */
public final class TargetRender extends Module {
    private static final float FADE_MS = 220f;

    private final ChoiceSetting mode = add(new ChoiceSetting("tr_mode", "orbit", "orbit", "crescent", "mark", "brackets"));
    private final ChoiceSetting when = add(new ChoiceSetting("tr_target", "aim", "aim", "hit"));
    private final ChoiceSetting who = add(new ChoiceSetting("tr_who", "all", "all", "players"));
    private final ColorSetting color = add(ColorSetting.themed("tr_color", ColorSetting.THEME));
    private final FloatSetting size = add(new FloatSetting("tr_size", 1f, 0.6f, 1.6f, 0.1f, FloatSetting.Format.MULTIPLIER));
    private final FloatSetting speed = add(new FloatSetting("tr_speed", 1f, 0.25f, 2f, 0.25f, FloatSetting.Format.MULTIPLIER));
    /** The server rules know this option as {@code target_render.tr_walls}. */
    private final BoolSetting walls = add(new BoolSetting("tr_walls", false));

    private final Quaternionf turn = new Quaternionf();
    private final Anim shown = Anim.fade(0f, FADE_MS);
    private LivingEntity target;
    /** The creature that was marked last; it keeps the mark while the mark fades out. */
    private LivingEntity drawn;

    public TargetRender() {
        super(ModuleIds.TARGET_RENDER, ModuleCategory.COMBAT, false);
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (Features.targetRender != null && !ShadowPass.active()) {
                Features.targetRender.world(context);
            }
        });
    }

    @Override
    protected void onDisable() {
        target = null;
        drawn = null;
        shown.snap(0f);
    }

    public String mode() {
        return mode.get();
    }

    public int color() {
        return color.argb();
    }

    public float size() {
        return size.value();
    }

    public float speed() {
        return speed.value();
    }

    /** The creature marked now, or null. */
    public LivingEntity target() {
        return isActive() ? target : null;
    }

    public void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (!isActive() || player == null) {
            target = null;
            drawn = null;
            shown.snap(0f);
            return;
        }
        LivingEntity aimed = client.targetedEntity instanceof LivingEntity l && eligible(player, l)
                && player.squaredDistanceTo(l) <= TargetRules.AIM_REACH_SQ ? l : null;
        LivingEntity hit = CombatEvents.lastHit();
        if (hit != null && (!eligible(player, hit) || player.squaredDistanceTo(hit) > TargetRules.HIT_REACH_SQ)) {
            hit = null;
        }
        LivingEntity next = TargetRules.choose(when.is("aim"), aimed, hit);
        if (next != target) {
            target = next;
            if (next != null) {
                if (next != drawn) {
                    shown.snap(0f);
                }
                drawn = next;
            }
        }
        shown.set(target != null);
        if (drawn != null && (drawn.isRemoved() || drawn.getWorld() != player.getWorld())) {
            drawn = null;
            shown.snap(0f);
        }
    }

    private boolean eligible(ClientPlayerEntity player, LivingEntity e) {
        return e != player && e.getWorld() == player.getWorld() && TargetRules.eligible(CombatEvents.kind(e),
                Features.on(Features.friends) && Features.friends.isFriend(e), e.isAlive(), e.isInvisibleTo(player),
                e.isSpectator(), who.is("players"), Features.on(Features.friends) && Features.friends.skip.on());
    }

    private void world(WorldRenderContext context) {
        if (!(context.consumers() instanceof VertexConsumerProvider.Immediate consumers) || context.matrixStack() == null) {
            return;
        }
        float alpha = shown.get();
        boolean mark = isActive() && drawn != null && alpha > 0.01f && drawn.isAlive();
        boolean friends = Features.on(Features.friends) && Features.friends.marks.active()
                && CombatEvents.FRIEND_HITS.live(Motion.millis(), Features.friends.markMillis()) > 0;
        if (!mark && !friends) {
            return;
        }
        float delta = context.tickCounter().getTickDelta(false);
        Camera camera = context.camera();
        if (mark) {
            drawTarget(consumers, context.matrixStack(), camera, drawn, delta, alpha);
        }
        if (friends) {
            drawFriendMarks(consumers, context.matrixStack(), camera, delta);
        }
    }

    private void drawTarget(VertexConsumerProvider.Immediate consumers, MatrixStack m, Camera camera, LivingEntity e, float delta,
                            float alpha) {
        boolean through = walls.active();
        int c = Features.on(Features.friends) && Features.friends.isFriend(e) ? Features.friends.color() : color.argb();
        float k = size.value();
        float t = Motion.reduced() ? 0f : Motion.seconds() * speed.value();
        Vec3d cam = camera.getPos();
        double x = MathHelper.lerp(delta, e.lastRenderX, e.getX());
        double y = MathHelper.lerp(delta, e.lastRenderY, e.getY());
        double z = MathHelper.lerp(delta, e.lastRenderZ, e.getZ());
        float w = e.getWidth();
        float h = e.getHeight();
        RenderLayer quads = through ? WorldLayers.QUADS_WALLS : WorldLayers.QUADS;
        m.push();
        m.translate(x - cam.x, y - cam.y, z - cam.z);
        switch (mode.get()) {
            case "crescent" -> {
                m.translate(0f, h * 0.55f, 0f);
                m.multiply(turn.rotationY((float) (Math.PI - Math.toRadians(camera.getYaw()))));
                m.multiply(turn.rotationZ((float) Math.toRadians(35f + 18f * MathHelper.sin(t * 1.3f))));
                float r = Math.max(h * 0.6f, w * 0.95f) * k;
                TargetMarks.crescent(consumers.getBuffer(quads), m.peek(), r, 0.075f * k, alpha, c);
                consumers.draw(quads);
            }
            case "mark" -> {
                float bob = 0.06f * MathHelper.sin(t * 2.4f);
                m.translate(0f, h + 0.42f * k + bob, 0f);
                m.multiply(camera.getRotation());
                TargetMarks.diamond(consumers.getBuffer(quads), m.peek(), 0.13f * k, alpha, c);
                consumers.draw(quads);
            }
            case "brackets" -> {
                float grow = 0.06f * k + (Motion.reduced() ? 0f : 0.025f * MathHelper.sin(t * 2.2f));
                Box b = e.getBoundingBox();
                float hx = (float) (b.maxX - b.minX) / 2f + grow;
                float hz = (float) (b.maxZ - b.minZ) / 2f + grow;
                float scale = MinecraftClient.getInstance().getWindow().getFramebufferHeight() / 1080f;
                RenderLayer lines = WorldLayers.lines(2.5f * Math.max(1f, scale), through);
                TargetMarks.brackets(consumers.getBuffer(lines), m.peek(), -hx, -grow, -hz, hx, h + grow, hz,
                        0.24f * k, Colors.withAlpha(TargetMarks.edge(c, 0.15f), 0.95f * alpha));
                consumers.draw(lines);
            }
            default -> {
                m.translate(0f, 0.02f, 0f);
                m.multiply(turn.rotationX(MathHelper.HALF_PI));
                int lead = Math.floorMod((int) Math.floor(t * 0.55f * WorldLayers.SEGMENTS), WorldLayers.SEGMENTS);
                float r = (w * 0.5f + 0.3f) * k;
                TargetMarks.orbit(consumers.getBuffer(quads), m.peek(), r, 0.07f * k, lead, alpha, c);
                consumers.draw(quads);
            }
        }
        m.pop();
    }

    /** Whoever a friend hit lately: a small crescent of the friend's colour over the head, fading as the mark runs out. */
    private void drawFriendMarks(VertexConsumerProvider.Immediate consumers, MatrixStack m, Camera camera, float delta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) {
            return;
        }
        double now = Motion.millis();
        double keep = Features.friends.markMillis();
        int c = Features.friends.color();
        Vec3d cam = camera.getPos();
        FriendHits hits = CombatEvents.FRIEND_HITS;
        boolean any = false;
        for (int i = 0; i < FriendHits.SLOTS; i++) {
            int id = hits.target(i);
            float fresh = id < 0 ? 0f : hits.freshness(id, now, keep);
            if (fresh <= 0f || !(client.world.getEntityById(id) instanceof LivingEntity e) || !e.isAlive()
                    || e.isInvisibleTo(client.player) || isActive() && e == drawn && shown.get() > 0.5f) {
                continue;
            }
            float a = Math.min(1f, fresh * 4f);
            float bob = Motion.reduced() ? 0f : 0.04f * MathHelper.sin((float) (now / 1000.0) * 2f + i);
            m.push();
            m.translate(MathHelper.lerp(delta, e.lastRenderX, e.getX()) - cam.x,
                    MathHelper.lerp(delta, e.lastRenderY, e.getY()) + e.getHeight() + 0.38f + bob - cam.y,
                    MathHelper.lerp(delta, e.lastRenderZ, e.getZ()) - cam.z);
            m.multiply(camera.getRotation());
            TargetMarks.moon(consumers.getBuffer(WorldLayers.QUADS), m.peek(), 0.12f, a, c);
            m.pop();
            any = true;
        }
        if (any) {
            consumers.draw(WorldLayers.QUADS);
        }
    }
}
