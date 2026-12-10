package dev.phasecore.ui.screen;

import dev.phasecore.ui.render.Gfx;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** In-game wardrobe: changes apply to the player at once and are saved to skin.json. */
public final class WardrobeScreen extends FramedScreen {
    private final WardrobePanel panel = new WardrobePanel(this);

    public WardrobeScreen(Screen parent) {
        super(Text.translatable("phase-core.wardrobe.title"), parent);
    }

    @Override
    protected void body(Gfx g, float x, float y, float w, float h) {
        panel.render(g, ui, x, y, w, h, scale.toGui);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void removed() {
        super.removed();
        panel.close();
    }
}
