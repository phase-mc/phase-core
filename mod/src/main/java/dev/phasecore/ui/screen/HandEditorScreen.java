package dev.phasecore.ui.screen;

import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.visual.ViewModel;
import dev.phasecore.visual.ViewModel.Placement;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.HumanoidArm;

/** The hands over the live world: drag to move, right button to turn, wheel for size, Shift and wheel for depth. */
public final class HandEditorScreen extends PhaseScreen {
    /** Half of the fixed field of view the game draws hands with. */
    private static final float TAN = (float) Math.tan(Math.toRadians(35));

    private final ViewModel hands = Features.viewModel;
    private boolean main = true;
    private int dragging = -1;
    private float grabX;
    private float grabY;
    private float startA;
    private float startB;
    private String tag;
    private boolean tagRight;
    private boolean tagEmpty;
    private float tagScale;
    private int tagEpoch;

    public HandEditorScreen(Screen parent) {
        super(Component.translatable("phase-core.hand.title"), parent);
        hands.setEnabled(true);
    }

    @Override
    protected void renderBackdrop(GuiGraphics context, Gfx g, float delta) {
        if (!inWorld()) {
            super.renderBackdrop(context, g, delta);
        }
    }

    private HumanoidArm arm(boolean mainHand) {
        HumanoidArm arm = minecraft.player == null ? HumanoidArm.RIGHT : minecraft.player.getMainArm();
        return mainHand ? arm : arm.getOpposite();
    }

    private static float depth(Placement p) {
        return Math.max(0.1f, -ViewModel.PIVOT_Z - p.z.value());
    }

    /** World units at the hand's depth for one screen unit. */
    private float unit(Placement p) {
        return depth(p) * TAN / (uh / 2f);
    }

    @Override
    protected void renderUi(Gfx g, float mx, float my, float delta) {
        Placement p = hands.placement(main);
        float side = arm(main) == HumanoidArm.RIGHT ? 1f : -1f;
        float cx = uw / 2f + side * (ViewModel.PIVOT_X + p.x.value()) / unit(p);
        float cy = uh / 2f - (ViewModel.PIVOT_Y + p.y.value()) / unit(p);
        float barY = uh - W.BUTTON_H - 14 - 24;
        cx = Math.max(14f, Math.min(uw - 14f, cx));
        cy = Math.max(14f, Math.min(barY - 14f, cy));
        boolean empty = !main && minecraft.player != null && minecraft.player.getOffhandItem().isEmpty();
        g.circle(cx, cy, 8f, Colors.withAlpha(Colors.NIGHT, 0.45f));
        g.ring(cx, cy, 8f, dragging >= 0 ? 1.5f : 1f, ThemeAccent.current());
        g.circle(cx, cy, 2f, Colors.BONE);
        String tag = tag(arm(main) == HumanoidArm.RIGHT, empty, p.scale);
        float tw = Txt.width(g, tag, Txt.SMALL) + 12;
        float tx = Math.max(6f, Math.min(uw - tw - 6f, cx - tw / 2f));
        g.round(tx, cy - 26, tw, 14, 4f, Colors.withAlpha(Colors.SURFACE_1, 0.9f));
        Txt.draw(g, tag, tx + 6, cy - 26 + (14 - Txt.height(g, Txt.SMALL)) / 2f, Txt.SMALL, Colors.BONE);
        toolbar(g);
    }

    private String tag(boolean right, boolean empty, FloatSetting scale) {
        if (tag == null || right != tagRight || empty != tagEmpty || scale.value() != tagScale || tagEpoch != Txt.epoch()) {
            tagRight = right;
            tagEmpty = empty;
            tagScale = scale.value();
            tagEpoch = Txt.epoch();
            tag = Txt.tr(right ? "phase-core.hand.right" : "phase-core.hand.left") + " · "
                    + (empty ? Txt.tr("phase-core.hand.empty") : scale.display());
        }
        return tag;
    }

    @Override
    public boolean hidesGameHud() {
        return true;
    }

    private void toolbar(Gfx g) {
        float bw = 112;
        float gap = 8;
        float total = bw * 2 + gap;
        float x = (uw - total) / 2f;
        float y = uh - W.BUTTON_H - 14;
        String hint = Txt.tr("phase-core.hand.hint");
        float barW = Math.min(uw - 16, Math.max(total + 24, Txt.width(g, hint, Txt.SMALL) + 32));
        float barX = (uw - barW) / 2f;
        g.panel(barX, y - 24, barW, W.BUTTON_H + 36, W.CARD_R, Colors.withAlpha(Colors.SURFACE_1, 0.88f), Colors.LINE_STRONG);
        ui.block("hand#bar", barX, y - 24, barW, W.BUTTON_H + 36);
        Txt.drawCenter(g, Txt.fit(g, hint, Txt.SMALL, barW - 24), uw / 2f, y - 15, Txt.SMALL, Colors.DUST);
        W.secondary(ui, g, "hand#reset", x, y, bw, W.BUTTON_H, Txt.tr("phase-core.editor.reset"), Icon.REFRESH, true, this::reset);
        W.primary(ui, g, "hand#done", x + bw + gap, y, bw, W.BUTTON_H, Txt.tr("phase-core.editor.done"), Icon.CHECK, true, this::onClose);
    }

    private void reset() {
        hands.main.reset();
        hands.off.reset();
        hands.mirror.reset();
    }

    /** The second hand gets its own place the first time it is moved by itself. */
    private Placement own() {
        if (!main && hands.mirror.on()) {
            hands.off.copy(hands.main);
            hands.mirror.set(false);
        }
        return hands.placement(main);
    }

    @Override
    protected boolean onMouseDown(float x, float y, int button) {
        if (button > 1) {
            return false;
        }
        main = (x > uw / 2f ? HumanoidArm.RIGHT : HumanoidArm.LEFT) == arm(true);
        Placement p = hands.placement(main);
        dragging = button;
        grabX = x;
        grabY = y;
        startA = button == 0 ? p.x.value() : p.yaw.value();
        startB = button == 0 ? p.y.value() : p.pitch.value();
        return true;
    }

    @Override
    protected boolean onMouseDrag(float x, float y, int button, float dx, float dy) {
        if (dragging != button) {
            return false;
        }
        Placement p = own();
        float side = arm(main) == HumanoidArm.RIGHT ? 1f : -1f;
        if (button == 0) {
            p.x.set(startA + side * (x - grabX) * unit(p));
            p.y.set(startB - (y - grabY) * unit(p));
        } else {
            p.yaw.set(startA + side * (x - grabX) * 0.5f);
            p.pitch.set(startB + (y - grabY) * 0.5f);
        }
        return true;
    }

    @Override
    protected boolean onMouseUp(float x, float y, int button) {
        dragging = -1;
        return true;
    }

    @Override
    protected boolean onScroll(float x, float y, float amount) {
        if (amount == 0f) {
            return false;
        }
        Placement p = own();
        if (GameCompat.shiftDown()) {
            p.z.set(p.z.value() - Math.signum(amount) * 0.03f);
        } else {
            p.scale.set(p.scale.value() + Math.signum(amount) * 0.05f);
        }
        return true;
    }
}
