package dev.phasecore.waypoint;

import org.joml.Matrix4fc;

/** Where a point of the world falls on the screen. Reused every frame, so nothing is allocated. */
public final class ScreenPoint {
    private static final float NEAR = 0.05f;

    public float x;
    public float y;
    /** In front of the camera; {@link #x} and {@link #y} mean nothing otherwise. */
    public boolean ahead;
    /** Which way to turn: a unit vector on the screen, y down. */
    public float dirX;
    public float dirY;

    /** @param rx the point relative to the camera */
    public void set(Matrix4fc m, float rx, float ry, float rz, float width, float height) {
        float cx = m.m00() * rx + m.m10() * ry + m.m20() * rz + m.m30();
        float cy = m.m01() * rx + m.m11() * ry + m.m21() * rz + m.m31();
        float w = m.m03() * rx + m.m13() * ry + m.m23() * rz + m.m33();
        ahead = w > NEAR;
        if (ahead) {
            x = (cx / w * 0.5f + 0.5f) * width;
            y = (0.5f - cy / w * 0.5f) * height;
        }
        // before the division the sides are right behind the camera too
        float dx = cx * width;
        float dy = -cy * height;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        dirX = len > 1.0e-4f ? dx / len : 0f;
        dirY = len > 1.0e-4f ? dy / len : 1f;
    }

    public boolean inside(float width, float height, float margin) {
        return ahead && x >= margin && x <= width - margin && y >= margin && y <= height - margin;
    }

    /** Moves the point to the edge of a frame, along the way to turn from the middle of the screen. */
    public void toEdge(float left, float top, float right, float bottom, float centerX, float centerY) {
        float kx = dirX > 0f ? (right - centerX) / dirX : dirX < 0f ? (left - centerX) / dirX : Float.MAX_VALUE;
        float ky = dirY > 0f ? (bottom - centerY) / dirY : dirY < 0f ? (top - centerY) / dirY : Float.MAX_VALUE;
        float k = Math.max(0f, Math.min(kx, ky));
        x = centerX + dirX * k;
        y = centerY + dirY * k;
    }
}
