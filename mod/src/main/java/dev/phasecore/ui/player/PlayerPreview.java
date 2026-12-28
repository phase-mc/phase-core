package dev.phasecore.ui.player;

import dev.phasecore.compat.PlayerFigure;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.Gfx;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;

import java.util.function.Predicate;

/**
 * A player model drawn straight from the model parts, so it works in the lobby without a world.
 * Drag to turn it: the shown yaw eases after the cursor and stops with it (no fling, no body inertia),
 * the head follows the cursor and the arms breathe gently. The cape hangs still on the back at a fixed
 * angle whatever the turn, so it never flares out or shakes while the model is spun.
 */
public final class PlayerPreview {
    private final PlayerFigure figure = new PlayerFigure();
    /** Shown yaw offset; it eases toward {@link #target} so the turn is never jerky. */
    private float spin;
    private float target;
    private boolean dragging;
    private float headYaw;
    private float headPitch;
    private final float baseYaw;
    /** Skin layers shown (null: all of them, like the lobby). */
    private Predicate<PlayerModelPart> parts;
    private HumanoidArm mainArm = HumanoidArm.RIGHT;
    private final Anim armPose = Anim.move(0f, 420f);

    /** Degrees per UI unit of drag. */
    private static final float SENSITIVITY = 0.75f;
    /** How fast the shown yaw catches up with the target, 1/s. */
    private static final float FOLLOW = 12f;
    /** Angle of the cape away from the back, degrees: constant, like a cape at rest. */
    public static final float CAPE_TILT = 8f;

    public PlayerPreview(float baseYaw) {
        this.baseYaw = baseYaw;
    }

    /**
     * Shows the skin layers the way the game options have them, and the main hand slightly raised
     * (the arm eases over when the hand changes).
     */
    public void parts(Predicate<PlayerModelPart> visible, HumanoidArm main) {
        this.parts = visible;
        this.mainArm = main == null ? HumanoidArm.RIGHT : main;
    }

    private boolean shown(PlayerModelPart part) {
        return parts == null || parts.test(part);
    }

    public void beginDrag() {
        dragging = true;
    }

    /** Horizontal drag in UI units: the model turns the way the cursor moves, like the launcher viewer. */
    public void drag(float dx) {
        target += -dx * SENSITIVITY;
    }

    public void endDrag() {
        dragging = false;
    }

    public boolean dragging() {
        return dragging;
    }

    public void resetSpin() {
        target = 0f;
    }

    /** Cape angle for any spin speed and time: always {@link #CAPE_TILT}. */
    public static float capeTilt(float spinSpeed, float seconds) {
        return CAPE_TILT;
    }

    /**
     * Draws the player standing on {@code feetY}, {@code height} units tall.
     * Mouse coordinates use the same units, for the head look.
     */
    public void render(Gfx g, float cx, float feetY, float height, float mouseX, float mouseY,
                       ResourceLocation skin, boolean thin, ResourceLocation cape) {
        float dt = Math.min(0.1f, Motion.frameSeconds());
        if (Motion.reduced()) {
            spin = target;
        } else {
            spin += (target - spin) * (1f - (float) Math.exp(-dt * FOLLOW));
        }
        float size = height / 1.8f;
        float centerY = feetY - height / 2f;

        // head looks toward the cursor in screen space, within neck limits
        float headY = feetY - height * 0.86f;
        float wantYaw = (float) Math.toDegrees(Math.atan((cx - mouseX) / (height * 0.9f))) * 0.9f;
        float wantPitch = (float) Math.toDegrees(Math.atan((headY - mouseY) / (height * 0.9f))) * -0.6f;
        float rel = Mth.wrapDegrees(wantYaw - spin);
        rel = Math.clamp(rel, -45f, 45f);
        if (Motion.reduced()) {
            rel = 0f;
            wantPitch = 0f;
        }
        float k = 1f - (float) Math.exp(-dt * 10f);
        headYaw += (rel - headYaw) * k;
        headPitch += (Math.clamp(wantPitch, -25f, 25f) - headPitch) * k;

        g.flush();
        float raise = 0f;
        if (parts != null) {
            // the raised main hand: the arm comes forward a little, like holding an item
            armPose.set(mainArm == HumanoidArm.LEFT ? -1f : 1f);
            raise = armPose.get();
        }
        figure.draw(g.ctx(), new PlayerFigure.Look(cx, centerY, size, baseYaw + spin, headYaw, headPitch,
                Motion.reduced() ? 0f : Motion.seconds() * 20f, raise, capeTilt(0f, 0f), this::shown), skin, thin, cape);
    }
}
