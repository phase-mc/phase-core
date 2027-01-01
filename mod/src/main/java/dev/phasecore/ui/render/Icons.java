package dev.phasecore.ui.render;

import dev.phasecore.ui.core.Colors;

/** Line icons on a 24-unit grid, drawn as anti-aliased strokes so they scale cleanly. */
public final class Icons {
    public enum Icon {
        SWORDS, HUD, EYE, PERSON, BOLT, HANGER, SEARCH, MOVE, LAYERS, GEAR, POWER, MOON, GLOBE, PLAY,
        BACK, CLOSE, CHECK, PLUS, CHEVRON_RIGHT, CHEVRON_DOWN, REFRESH, MIC, SHIRT, CAPE, SERVER, WORLD,
        NODES, EXIT, KEY, MONITOR, SPEAKER, CHAT, SLIDERS, PAUSE, WINDOWS, FOLDER, CHEVRON_LEFT, CHEVRON_UP,
        SUN, CUBE, LOCK, UNLOCK, TOOL, UNDO, RESET, TROPHY, CHART, CAMERA, PERSON_ADD, PEOPLE, COPY, PASTE, EDIT, PIN, HEART
    }

    /** One pen for every icon: drawing happens on the render thread and icons never nest. */
    private static final Pen PEN = new Pen();

    private Icons() {
    }

    /** Draws an icon centered at (cx, cy) inside a square of {@code size} units. */
    public static void draw(Gfx g, Icon icon, float cx, float cy, float size, int color) {
        float s = size / 24f;
        float w = Math.max(1.75f * s, g.px() * 1.6f);
        Pen p = PEN.at(g, cx - 12f * s, cy - 12f * s, s, w, color);
        switch (icon) {
            case SWORDS -> {
                p.line(5, 5, 15.5f, 15.5f);
                p.line(12.5f, 18.5f, 18.5f, 12.5f);
                p.line(16, 16, 19.5f, 19.5f);
                p.line(19, 5, 8.5f, 15.5f);
                p.line(5.5f, 12.5f, 11.5f, 18.5f);
                p.line(8, 16, 4.5f, 19.5f);
            }
            case HUD -> {
                p.rect(3.5f, 5, 17, 14, 2.5f);
                p.line(7, 9.5f, 11.5f, 9.5f);
                p.line(7, 13, 9.5f, 13);
                p.line(14, 14.5f, 17, 14.5f);
            }
            case EYE -> {
                p.arc(12, 15.75f, 9.75f, -157.4f, -22.6f);
                p.arc(12, 8.25f, 9.75f, 22.6f, 157.4f);
                p.circle(12, 12, 3);
            }
            case PERSON -> {
                p.circle(12, 8, 3.6f);
                p.arc(12, 21.5f, 7.5f, -158, -22);
            }
            case BOLT -> p.poly(true, 13, 3, 5.5f, 13.5f, 11.5f, 13.5f, 10.5f, 21, 18.5f, 10, 12.5f, 10);
            case HANGER -> {
                p.arc(12, 6, 2.5f, 180, 394);
                p.line(14.3f, 7, 12, 10);
                p.poly(true, 12, 10, 20.5f, 17.5f, 3.5f, 17.5f);
            }
            case SEARCH -> {
                p.circle(10.5f, 10.5f, 6.5f);
                p.line(15.5f, 15.5f, 20, 20);
            }
            case MOVE -> {
                p.line(12, 3.5f, 12, 20.5f);
                p.line(3.5f, 12, 20.5f, 12);
                p.poly(false, 9, 6.5f, 12, 3.5f, 15, 6.5f);
                p.poly(false, 9, 17.5f, 12, 20.5f, 15, 17.5f);
                p.poly(false, 6.5f, 9, 3.5f, 12, 6.5f, 15);
                p.poly(false, 17.5f, 9, 20.5f, 12, 17.5f, 15);
            }
            case LAYERS -> {
                p.poly(true, 12, 4, 20, 8.5f, 12, 13, 4, 8.5f);
                p.poly(false, 4, 12.5f, 12, 17, 20, 12.5f);
                p.poly(false, 4, 16.5f, 12, 21, 20, 16.5f);
            }
            case GEAR -> {
                p.circle(12, 12, 3);
                p.circle(12, 12, 7);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    p.line(12 + (float) Math.cos(a) * 7.2f, 12 + (float) Math.sin(a) * 7.2f,
                            12 + (float) Math.cos(a) * 9.6f, 12 + (float) Math.sin(a) * 9.6f);
                }
            }
            case POWER -> {
                p.arc(12, 13, 7.5f, -55, 235);
                p.line(12, 3.5f, 12, 11);
            }
            case SUN -> {
                p.circle(12, 12, 4f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    p.line(12 + (float) Math.cos(a) * 7f, 12 + (float) Math.sin(a) * 7f,
                            12 + (float) Math.cos(a) * 9.5f, 12 + (float) Math.sin(a) * 9.5f);
                }
            }
            case MOON -> g.moonPhase(cx, cy, 8f * s, 0.35f, false, color, Colors.fade(color, 0.22f));
            case GLOBE -> {
                p.circle(12, 12, 8.5f);
                p.ellipse(12, 12, 3.8f, 8.5f);
                p.line(3.5f, 12, 20.5f, 12);
            }
            case PLAY -> p.fill(8, 5.5f, 19, 12, 8, 18.5f);
            case BACK -> {
                p.line(19, 12, 5.5f, 12);
                p.poly(false, 11, 6, 5, 12, 11, 18);
            }
            case CLOSE -> {
                p.line(6.5f, 6.5f, 17.5f, 17.5f);
                p.line(17.5f, 6.5f, 6.5f, 17.5f);
            }
            case CHECK -> p.poly(false, 5, 12.5f, 10, 17, 19, 7.5f);
            case PLUS -> {
                p.line(12, 5, 12, 19);
                p.line(5, 12, 19, 12);
            }
            case CHEVRON_RIGHT -> p.poly(false, 9.5f, 6, 15.5f, 12, 9.5f, 18);
            case CHEVRON_DOWN -> p.poly(false, 6, 9.5f, 12, 15.5f, 18, 9.5f);
            case REFRESH -> {
                p.arc(12, 12, 7.5f, -50, 250);
                p.poly(false, 14.5f, 3.5f, 16.8f, 6.3f, 13.5f, 7.6f);
            }
            case MIC -> {
                p.rect(9, 3, 6, 11, 3);
                p.arc(12, 11, 6.5f, 0, 180);
                p.line(12, 17.5f, 12, 21);
            }
            case SHIRT -> {
                p.poly(false, 9, 4, 4, 7, 5.5f, 11, 7.5f, 10, 7.5f, 20, 16.5f, 20, 16.5f, 10, 18.5f, 11, 20, 7, 15, 4);
                p.arc(12, 4, 3, 0, 180);
            }
            case CAPE -> {
                p.poly(true, 7, 4, 17, 4, 19.5f, 20, 4.5f, 20);
                p.line(9.5f, 4, 9.5f, 7.5f);
                p.line(14.5f, 4, 14.5f, 7.5f);
            }
            case SERVER -> {
                p.rect(4, 4, 16, 6.5f, 2);
                p.rect(4, 13.5f, 16, 6.5f, 2);
                p.dot(7.5f, 7.25f, 1.1f);
                p.dot(7.5f, 16.75f, 1.1f);
            }
            case WORLD -> {
                p.poly(true, 12, 3, 20, 7.5f, 20, 16.5f, 12, 21, 4, 16.5f, 4, 7.5f);
                p.poly(false, 4, 7.5f, 12, 12, 20, 7.5f);
                p.line(12, 12, 12, 21);
            }
            case NODES -> {
                p.circle(12, 6, 2.6f);
                p.circle(6, 18, 2.6f);
                p.circle(18, 18, 2.6f);
                p.line(10.6f, 8.3f, 7.4f, 15.7f);
                p.line(13.4f, 8.3f, 16.6f, 15.7f);
                p.line(8.6f, 18, 15.4f, 18);
            }
            case EXIT -> {
                p.poly(false, 13, 4, 5, 4, 5, 20, 13, 20);
                p.line(10, 12, 20.5f, 12);
                p.poly(false, 16.5f, 8, 20.5f, 12, 16.5f, 16);
            }
            case MONITOR -> {
                p.rect(3, 4.5f, 18, 12, 2);
                p.line(9, 20, 15, 20);
                p.line(12, 16.5f, 12, 20);
            }
            case SPEAKER -> {
                p.poly(true, 4, 9.5f, 7.5f, 9.5f, 12, 5.5f, 12, 18.5f, 7.5f, 14.5f, 4, 14.5f);
                p.arc(13, 12, 3.8f, -50, 50);
                p.arc(13, 12, 7.2f, -50, 50);
            }
            case CHAT -> {
                p.rect(3.5f, 4.5f, 17, 12, 3);
                p.poly(false, 8, 16.5f, 7, 20.5f, 12, 16.5f);
            }
            case SLIDERS -> {
                p.line(4, 7, 20, 7);
                p.line(4, 12, 20, 12);
                p.line(4, 17, 20, 17);
                p.dot(9, 7, 2.2f);
                p.dot(15.5f, 12, 2.2f);
                p.dot(7, 17, 2.2f);
            }
            case PAUSE -> {
                p.line(9, 6, 9, 18);
                p.line(15, 6, 15, 18);
            }
            case WINDOWS -> {
                p.rect(3, 6, 12.5f, 10, 2);
                p.poly(false, 8.5f, 6, 8.5f, 3.5f, 21, 3.5f, 21, 13.5f, 15.5f, 13.5f);
            }
            case FOLDER -> p.poly(true, 3.5f, 6, 9.5f, 6, 11.5f, 8.5f, 20.5f, 8.5f, 20.5f, 18.5f, 3.5f, 18.5f);
            case CHEVRON_LEFT -> p.poly(false, 14.5f, 6, 8.5f, 12, 14.5f, 18);
            case CHEVRON_UP -> p.poly(false, 6, 14.5f, 12, 8.5f, 18, 14.5f);
            case KEY -> {
                p.rect(3, 6, 18, 12, 2.5f);
                p.line(7, 14, 17, 14);
                p.dot(7.5f, 10, 0.9f);
                p.dot(12, 10, 0.9f);
                p.dot(16.5f, 10, 0.9f);
            }
            case CUBE -> {
                p.poly(true, 12, 4, 19, 8, 19, 16, 12, 20, 5, 16, 5, 8);
                p.poly(false, 5, 8, 12, 12, 19, 8);
                p.line(12, 12, 12, 20);
            }
            case LOCK -> {
                p.rect(5.5f, 11, 13, 9.5f, 2.2f);
                p.arc(12, 11, 3.8f, 180, 360);
                p.line(8.2f, 11, 8.2f, 11.4f);
                p.line(15.8f, 11, 15.8f, 11.4f);
                p.dot(12, 15.6f, 1.1f);
            }
            case UNLOCK -> {
                p.rect(5.5f, 11, 13, 9.5f, 2.2f);
                p.arc(12, 9.8f, 3.8f, 180, 325);
                p.line(8.2f, 9.8f, 8.2f, 11f);
                p.dot(12, 15.6f, 1.1f);
            }
            case COPY -> {
                p.rect(8.5f, 8.5f, 11.5f, 11.5f, 2);
                p.poly(false, 4.5f, 15.5f, 4.5f, 4.5f, 15.5f, 4.5f);
            }
            case PASTE -> {
                p.rect(5, 5.5f, 14, 15, 2);
                p.rect(9, 3.5f, 6, 4, 1.2f);
                p.line(8.5f, 12.5f, 15.5f, 12.5f);
                p.line(8.5f, 16, 13.5f, 16);
            }
            case PIN -> {
                p.arc(12, 9.5f, 6, 150, 390);
                p.line(6.8f, 12.5f, 12, 20.5f);
                p.line(17.2f, 12.5f, 12, 20.5f);
                p.circle(12, 9.5f, 2);
            }
            case HEART -> {
                p.arc(8, 9, 4, 135, 360);
                p.arc(16, 9, 4, 180, 405);
                p.poly(false, 5.17f, 11.83f, 12, 18.9f, 18.83f, 11.83f);
            }
            case EDIT -> {
                p.poly(true, 5, 19, 5.5f, 15.5f, 15.5f, 5.5f, 18.5f, 8.5f, 8.5f, 18.5f);
                p.line(13.5f, 7.5f, 16.5f, 10.5f);
            }
            case TOOL -> {
                p.line(4.5f, 19.5f, 12, 12);
                p.arc(15.5f, 8.5f, 4.6f, 100, 350);
            }
            case UNDO -> {
                p.poly(false, 9, 14, 4, 9, 9, 4);
                p.line(4, 9, 14, 9);
                p.arc(14, 15, 6, -90, 90);
                p.line(14, 21, 11, 21);
            }
            case RESET -> {
                p.arc(12, 12, 8, -140, 180);
                p.line(5.9f, 6.9f, 4.5f, 8.5f);
                p.poly(false, 4.5f, 3.5f, 4.5f, 8.5f, 9.5f, 8.5f);
            }
            case TROPHY -> {
                p.poly(false, 8, 9, 8, 4, 16, 4, 16, 9);
                p.arc(12, 9, 4, 0, 180);
                p.poly(false, 8, 5, 4, 5, 4, 7);
                p.arc(7, 7, 3, 90, 180);
                p.poly(false, 16, 5, 20, 5, 20, 7);
                p.arc(17, 7, 3, 0, 90);
                p.line(12, 13, 12, 17);
                p.line(9, 20, 15, 20);
            }
            case CHART -> {
                p.line(5, 20, 5, 10);
                p.line(12, 20, 12, 4);
                p.line(19, 20, 19, 13);
            }
            case CAMERA -> {
                p.poly(true, 4, 8, 7, 8, 9, 5, 15, 5, 17, 8, 20, 8, 20, 19, 4, 19);
                p.circle(12, 13, 3.5f);
            }
            case PERSON_ADD -> {
                p.circle(9, 8, 3.2f);
                p.arc(9, 20.5f, 6, -160, -20);
                p.line(17, 8, 17, 14);
                p.line(14, 11, 20, 11);
            }
            case PEOPLE -> {
                p.circle(9, 8, 3.2f);
                p.arc(9, 20.5f, 6, -160, -20);
                p.arc(15.6f, 8.2f, 2.7f, -80, 80);
                p.line(18, 14.8f, 20.5f, 19);
            }
        }
    }

    /** Icon pen in grid units. */
    private static final class Pen {
        private Gfx g;
        private float ox, oy, s, w;
        private int color;

        Pen at(Gfx g, float ox, float oy, float s, float w, int color) {
            this.g = g;
            this.ox = ox;
            this.oy = oy;
            this.s = s;
            this.w = w;
            this.color = color;
            return this;
        }

        float x(float gx) {
            return ox + gx * s;
        }

        float y(float gy) {
            return oy + gy * s;
        }

        void line(float x1, float y1, float x2, float y2) {
            g.line(x(x1), y(y1), x(x2), y(y2), w, color);
        }

        void poly(boolean closed, float... pts) {
            int n = pts.length / 2;
            for (int i = 0; i < n - 1; i++) {
                line(pts[i * 2], pts[i * 2 + 1], pts[i * 2 + 2], pts[i * 2 + 3]);
            }
            if (closed && n > 2) {
                line(pts[(n - 1) * 2], pts[(n - 1) * 2 + 1], pts[0], pts[1]);
            }
        }

        void fill(float... pts) {
            int n = pts.length / 2;
            float[] xs = new float[n];
            float[] ys = new float[n];
            for (int i = 0; i < n; i++) {
                xs[i] = x(pts[i * 2]);
                ys[i] = y(pts[i * 2 + 1]);
            }
            g.polygon(xs, ys, n, color);
        }

        void circle(float cx, float cy, float r) {
            g.ring(x(cx), y(cy), r * s + w / 2f, w, color);
        }

        void dot(float cx, float cy, float r) {
            g.circle(x(cx), y(cy), r * s + w * 0.25f, color);
        }

        void arc(float cx, float cy, float r, float fromDeg, float toDeg) {
            g.arc(x(cx), y(cy), r * s, (float) Math.toRadians(fromDeg), (float) Math.toRadians(toDeg), w, color);
        }

        void ellipse(float cx, float cy, float rx, float ry) {
            int seg = 28;
            float px = cx + rx, py = cy;
            for (int i = 1; i <= seg; i++) {
                double a = Math.PI * 2 * i / seg;
                float nx = cx + (float) Math.cos(a) * rx;
                float ny = cy + (float) Math.sin(a) * ry;
                g.line(x(px), y(py), x(nx), y(ny), w, color);
                px = nx;
                py = ny;
            }
        }

        void rect(float rx, float ry, float rw, float rh, float r) {
            g.stroke(x(rx) - w / 2f, y(ry) - w / 2f, rw * s + w, rh * s + w, r * s + w / 2f, w, color);
        }
    }
}
