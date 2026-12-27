package dev.phasecore.visual;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import dev.phasecore.combat.CombatEvents;
import dev.phasecore.combat.FriendHits;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.combat.TargetRules;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.WorldDraw;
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
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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
        WorldDraw.afterEntities(context -> {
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

    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (!isActive() || player == null) {
            target = null;
            drawn = null;
            shown.snap(0f);
            return;
        }
        LivingEntity aimed = client.crosshairPickEntity instanceof LivingEntity l && eligible(player, l)
                && player.distanceToSqr(l) <= TargetRules.AIM_REACH_SQ ? l : null;
        LivingEntity hit = CombatEvents.lastHit();
        if (hit != null && (!eligible(player, hit) || player.distanceToSqr(hit) > TargetRules.HIT_REACH_SQ)) {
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
        if (drawn != null && (drawn.isRemoved() || drawn.level() != player.level())) {
            drawn = null;
            shown.snap(0f);
        }
    }

    private boolean eligible(LocalPlayer player, LivingEntity e) {
        return e != player && e.level() == player.level() && TargetRules.eligible(CombatEvents.kind(e),
                Features.on(Features.friends) && Features.friends.isFriend(e), e.isAlive(), e.isInvisibleTo(player),
                e.isSpectator(), who.is("players"), Features.on(Features.friends) && Features.friends.skip.on());
    }

    private void world(WorldDraw.Frame context) {
        float alpha = shown.get();
        boolean mark = isActive() && drawn != null && alpha > 0.01f && drawn.isAlive();
        boolean friends = Features.on(Features.friends) && Features.friends.marks.active()
                && CombatEvents.FRIEND_HITS.live(Motion.millis(), Features.friends.markMillis()) > 0;
        if (!mark && !friends) {
            return;
        }
        float delta = context.delta();
        Camera camera = context.camera();
        if (mark) {
            boolean through = walls.active();
            drawTarget(context.consumers(), context.matrices(), camera, drawn, delta, alpha, through ? WorldLayers.QUADS_WALLS : WorldLayers.QUADS);
            if (!through && ShadowPass.shaderPackInUse()) {
                // with only the sky behind it the pack would lay its clouds over the mark
                drawTarget(context.consumers(), context.matrices(), camera, drawn, delta, alpha, WorldLayers.QUADS_DEPTH);
            }
        }
        if (friends) {
            drawFriendMarks(context.consumers(), context.matrices(), camera, delta);
        }
    }

    private void drawTarget(MultiBufferSource.BufferSource consumers, PoseStack m, Camera camera, LivingEntity e, float delta,
                            float alpha, RenderType quads) {
        int c = Features.on(Features.friends) && Features.friends.isFriend(e) ? Features.friends.color() : color.argb();
        float k = size.value();
        float t = Motion.reduced() ? 0f : Motion.seconds() * speed.value();
        Vec3 cam = GameCompat.position(camera);
        double x = Mth.lerp(delta, e.xOld, e.getX());
        double y = Mth.lerp(delta, e.yOld, e.getY());
        double z = Mth.lerp(delta, e.zOld, e.getZ());
        float w = e.getBbWidth();
        float h = e.getBbHeight();
        m.pushPose();
        m.translate(x - cam.x, y - cam.y, z - cam.z);
        switch (mode.get()) {
            case "crescent" -> {
                m.translate(0f, h * 0.55f, 0f);
                m.mulPose(turn.rotationY((float) (Math.PI - Math.toRadians(GameCompat.yRot(camera)))));
                m.mulPose(turn.rotationZ((float) Math.toRadians(35f + 18f * Mth.sin(t * 1.3f))));
                float r = Math.max(h * 0.6f, w * 0.95f) * k;
                TargetMarks.crescent(consumers.getBuffer(quads), m.last(), r, 0.075f * k, alpha, c);
                consumers.endBatch(quads);
            }
            case "mark" -> {
                float bob = 0.06f * Mth.sin(t * 2.4f);
                m.translate(0f, h + 0.42f * k + bob, 0f);
                m.mulPose(camera.rotation());
                TargetMarks.diamond(consumers.getBuffer(quads), m.last(), 0.13f * k, alpha, c);
                consumers.endBatch(quads);
            }
            case "brackets" -> {
                float grow = 0.06f * k + (Motion.reduced() ? 0f : 0.025f * Mth.sin(t * 2.2f));
                AABB b = e.getBoundingBox();
                float hx = (float) (b.maxX - b.minX) / 2f + grow;
                float hz = (float) (b.maxZ - b.minZ) / 2f + grow;
                TargetMarks.brackets(consumers.getBuffer(quads), m.last(), -hx, -grow, -hz, hx, h + grow, hz,
                        0.24f * k, 0.018f * k, Colors.withAlpha(TargetMarks.edge(c, 0.15f), 0.95f * alpha));
                consumers.endBatch(quads);
            }
            default -> {
                m.translate(0f, 0.02f, 0f);
                m.mulPose(turn.rotationX(Mth.HALF_PI));
                int lead = Math.floorMod((int) Math.floor(t * 0.55f * WorldLayers.SEGMENTS), WorldLayers.SEGMENTS);
                float r = (w * 0.5f + 0.3f) * k;
                TargetMarks.orbit(consumers.getBuffer(quads), m.last(), r, 0.07f * k, lead, alpha, c);
                consumers.endBatch(quads);
            }
        }
        m.popPose();
    }

    /** Whoever a friend hit lately: a small crescent of the friend's colour over the head, fading as the mark runs out. */
    private void drawFriendMarks(MultiBufferSource.BufferSource consumers, PoseStack m, Camera camera, float delta) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) {
            return;
        }
        double now = Motion.millis();
        double keep = Features.friends.markMillis();
        int c = Features.friends.color();
        Vec3 cam = GameCompat.position(camera);
        FriendHits hits = CombatEvents.FRIEND_HITS;
        boolean any = false;
        for (int i = 0; i < FriendHits.SLOTS; i++) {
            int id = hits.target(i);
            float fresh = id < 0 ? 0f : hits.freshness(id, now, keep);
            if (fresh <= 0f || !(client.level.getEntity(id) instanceof LivingEntity e) || !e.isAlive()
                    || e.isInvisibleTo(client.player) || isActive() && e == drawn && shown.get() > 0.5f) {
                continue;
            }
            float a = Math.min(1f, fresh * 4f);
            float bob = Motion.reduced() ? 0f : 0.04f * Mth.sin((float) (now / 1000.0) * 2f + i);
            m.pushPose();
            m.translate(Mth.lerp(delta, e.xOld, e.getX()) - cam.x,
                    Mth.lerp(delta, e.yOld, e.getY()) + e.getBbHeight() + 0.38f + bob - cam.y,
                    Mth.lerp(delta, e.zOld, e.getZ()) - cam.z);
            m.mulPose(camera.rotation());
            TargetMarks.moon(consumers.getBuffer(WorldLayers.QUADS), m.last(), 0.12f, a, c);
            m.popPose();
            any = true;
        }
        if (any) {
            consumers.endBatch(WorldLayers.QUADS);
        }
    }
}
