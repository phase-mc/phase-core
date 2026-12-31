package dev.phasecore.compat;

import dev.phasecore.waypoint.ScreenPoint;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
//? if >=26.1 {
/*import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.mixin.GameRendererAccessor;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
*///?}

/**
 * How the world of the current frame is seen: the camera and its full matrix, with zoom and view bobbing, so a point
 * of the world lands on the HUD exactly where the world shows it.
 */
public final class WorldView {
    private static final Matrix4f MATRIX = new Matrix4f();
    private static Vec3 eye = Vec3.ZERO;
    //? if >=26.1 {
    /*private static final PoseStack BOB = new PoseStack();
    private static final Matrix4f PROJECTION = new Matrix4f();
    *///?}

    private WorldView() {
    }

    /** The matrices the world is drawn with in this frame. */
    public static void set(Matrix4fc projection, Matrix4fc view, Vec3 camera) {
        projection.mul(view, MATRIX);
        eye = camera;
    }

    /** Called once per HUD frame before {@link #project}. */
    public static void refresh(Minecraft client) {
        //? if >=26.1 {
        /*// here the HUD is collected before the world is drawn, so the frame's matrix is put together as the world does it
        GameRenderState state = client.gameRenderer.getGameRenderState();
        CameraRenderState camera = state.levelRenderState.cameraRenderState;
        BOB.pushPose();
        GameRendererAccessor renderer = (GameRendererAccessor) client.gameRenderer;
        renderer.phasecore$bobHurt(camera, BOB);
        if (state.optionsRenderState.bobView) {
            renderer.phasecore$bobView(camera, BOB);
        }
        set(PROJECTION.set(camera.projectionMatrix).mul(BOB.last().pose()), camera.viewRotationMatrix, camera.pos);
        BOB.popPose();
        *///?}
    }

    public static void project(double x, double y, double z, float width, float height, ScreenPoint out) {
        out.set(MATRIX, (float) (x - eye.x), (float) (y - eye.y), (float) (z - eye.z), width, height);
    }

    public static Vec3 eye() {
        return eye;
    }
}
