package dev.phasecore.ui.screen;

import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.text.Text;

/** In-game "Network / Phase LAN" screen, opened from the pause menu. */
public final class NetworkScreen extends FramedScreen {
    private final NetworkPanel panel;

    public NetworkScreen(Screen parent) {
        super(Text.translatable("phase-core.network.title"), parent);
        this.panel = new NetworkPanel(this, () -> client.setScreen(new SelectWorldScreen(this)));
    }

    @Override
    protected void body(Gfx g, float x, float y, float w, float h) {
        panel.render(g, ui, x, y - 8, w, h);
    }
}
