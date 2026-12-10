package dev.phasecore.module.impl.hud;

import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudLook;
import dev.phasecore.hud.HudManager;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.KeyLabels;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;

/** WASD, jump and mouse buttons; a press lights up at once and fades out softly. */
public final class KeystrokesModule extends HudModule {
    private static final float KEY = 18f;
    private static final float GAP = 2f;
    private static final float MOUSE_H = 14f;
    private static final float SPACE_H = 9f;
    /** Bottom right, left of the armour. */
    static final HudPosition PLACE = new HudPosition(1f, 1f, -62, -4);

    private final BoolSetting showMouse = add(new BoolSetting("show_mouse", true));
    private final BoolSetting showSpace = add(new BoolSetting("show_space", true));
    private final BoolSetting showCps = add(new BoolSetting("show_cps_keys", false));
    private final HudManager hud;

    /** Height of the widget: two rows of keys, then the mouse buttons and the jump bar when shown. */
    static float height(boolean mouse, boolean space) {
        return KEY * 2 + GAP + (mouse ? GAP + MOUSE_H : 0) + (space ? GAP + SPACE_H : 0);
    }

    public KeystrokesModule(HudManager hud) {
        super(ModuleIds.KEYSTROKES, ModuleCategory.INTERFACE, false);
        this.hud = hud;
        showCps.visibleWhen(showMouse::on);
        addStyle();
        hud(new Element());
    }

    private final class Element extends HudElement {
        private final Anim[] fade = new Anim[7];
        private final boolean[] down = new boolean[7];
        private final String[] labels = new String[7];
        private long labelsAt;
        private int lcps = -1;
        private int rcps = -1;
        private String lText = "";
        private String rText = "";

        Element() {
            super(ModuleIds.KEYSTROKES, KeystrokesModule.this, KeystrokesModule.this.style, PLACE);
            for (int i = 0; i < fade.length; i++) {
                fade[i] = Anim.hud(0f, 240f);
                labels[i] = "";
            }
        }

        private KeyBinding binding(GameOptions o, int i) {
            return switch (i) {
                case 0 -> o.forwardKey;
                case 1 -> o.leftKey;
                case 2 -> o.backKey;
                case 3 -> o.rightKey;
                case 4 -> o.attackKey;
                case 5 -> o.useKey;
                default -> o.jumpKey;
            };
        }

        @Override
        public void update(MinecraftClient client, boolean preview) {
            GameOptions o = client.options;
            long now = System.currentTimeMillis();
            if (now - labelsAt > 1000 || labels[0].isEmpty()) {
                labelsAt = now;
                for (int i = 0; i < 4; i++) {
                    labels[i] = KeyLabels.keystroke(binding(o, i));
                }
                labels[4] = Txt.tr("phase-core.hud.lmb");
                labels[5] = Txt.tr("phase-core.hud.rmb");
                labels[6] = "";
            }
            for (int i = 0; i < 7; i++) {
                boolean pressed = !preview && binding(o, i).isPressed();
                if (pressed && !down[i]) {
                    fade[i].snap(1f);
                } else if (!pressed && down[i]) {
                    fade[i].set(0f);
                }
                down[i] = pressed;
            }
            if (showCps.on()) {
                int l = hud.leftClicks().cps(now);
                int r = hud.rightClicks().cps(now);
                if (l != lcps || r != rcps) {
                    lcps = l;
                    rcps = r;
                    lText = l + " CPS";
                    rText = r + " CPS";
                }
            }
        }

        @Override
        public float width() {
            return KEY * 3 + GAP * 2;
        }

        @Override
        public float height() {
            return KeystrokesModule.height(showMouse.on(), showSpace.on());
        }

        /** One key in the look of the HUD; a press fills it with the accent. Key names are set in mono. */
        private void key(Gfx g, int i, float x, float y, float w, float h, String text, float size) {
            float t = fade[i].get();
            HudLook look = HudLook.active();
            boolean plate = style.background.on();
            int base = plate ? look.fill(style.opacity.value()) : 0x66000000;
            int lit = Colors.withAlpha(style.accent(), 0.92f);
            float r = Math.max(1.5f, look.radius(false));
            g.round(x, y, w, h, r, Colors.lerp(base, lit, t));
            int edge = plate && look == HudLook.LINE ? Colors.LINE_STRONG : Colors.LINE;
            g.stroke(x, y, w, h, r, g.px(), Colors.lerp(edge, Colors.withAlpha(Colors.BONE, 0.2f), t));
            if (plate && look.rim() && t < 0.99f) {
                g.pushAlpha(1f - t);
                g.rim(x, y, w, h, r, style.accent());
                g.popAlpha();
            }
            if (!text.isEmpty()) {
                float tw = Txt.measureMono(text, size, Weight.MEDIUM);
                Txt.mono(g, text, x + (w - tw) / 2f, y + (h - 7f * size) / 2f, size, Colors.lerp(Colors.BONE, Colors.ON_SUN, t),
                        Weight.MEDIUM, style.textShadow() && t < 0.5f);
            }
        }

        @Override
        public void render(Gfx g, MinecraftClient client, boolean preview) {
            float y = 0;
            key(g, 0, KEY + GAP, y, KEY, KEY, labels[0], 1f);
            y += KEY + GAP;
            key(g, 1, 0, y, KEY, KEY, labels[1], 1f);
            key(g, 2, KEY + GAP, y, KEY, KEY, labels[2], 1f);
            key(g, 3, (KEY + GAP) * 2, y, KEY, KEY, labels[3], 1f);
            y += KEY + GAP;
            float full = width();
            if (showMouse.on()) {
                float half = (full - GAP) / 2f;
                key(g, 4, 0, y, half, MOUSE_H, showCps.on() ? lText : labels[4], 0.75f);
                key(g, 5, half + GAP, y, half, MOUSE_H, showCps.on() ? rText : labels[5], 0.75f);
                y += MOUSE_H + GAP;
            }
            if (showSpace.on()) {
                key(g, 6, 0, y, full, SPACE_H, "", 1f);
                float t = fade[6].get();
                g.round(full / 2f - 9f, y + SPACE_H / 2f - 0.75f, 18f, 1.5f, 0.75f, Colors.lerp(Colors.DUST, Colors.ON_SUN, t));
            }
        }
    }
}
