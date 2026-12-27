package dev.phasecore.ui.screen;

import dev.phasecore.ui.W;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A Phase screen with a slim header: back button and title. Used for wardrobe and network in game. */
public abstract class FramedScreen extends PhaseScreen {
    protected static final float HEADER_H = 36f;

    protected FramedScreen(Component title, Screen parent) {
        super(title, parent);
    }

    @Override
    protected final void renderUi(Gfx g, float mx, float my, float delta) {
        g.gradientV(0, 0, uw, HEADER_H + 10, Colors.withAlpha(Colors.NIGHT, 0.55f), Colors.NIGHT & 0x00FFFFFF);
        String back = Txt.tr("phase-core.common.back");
        float bw = W.labelWidth(g, back, Icon.BACK, Txt.BODY) + 18;
        W.ghost(ui, g, "frame#back", 14, (HEADER_H - 22) / 2f, bw, 22, back, Icon.BACK, false, this::onClose);
        Txt.drawCenter(g, Txt.bold(title.getString()), uw / 2f, (HEADER_H - Txt.height(g, Txt.BODY)) / 2f, Txt.BODY, Colors.BONE);
        body(g, 0, HEADER_H, uw, uh - HEADER_H);
    }

    protected abstract void body(Gfx g, float x, float y, float w, float h);
}
