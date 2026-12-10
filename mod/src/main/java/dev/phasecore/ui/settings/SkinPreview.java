package dev.phasecore.ui.settings;

import dev.phasecore.skin.LocalSkin;
import dev.phasecore.ui.Ui;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import dev.phasecore.ui.player.PlayerPreview;
import dev.phasecore.ui.player.PreviewDrag;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;

/** The live player of the skin page: same light and smooth turning as the lobby, layers from the options. */
final class SkinPreview implements Form.Block {
    private final PlayerPreview preview = new PlayerPreview(-18f);
    private final PreviewDrag drag = new PreviewDrag(preview);

    @Override
    public float height(Gfx g, float w) {
        return Math.max(250f, Math.min(330f, w * 1.05f));
    }

    @Override
    public void render(Gfx g, Ui ui, float x, float y, float w) {
        float h = height(g, w);
        g.panel(x, y, w, h, Form.CARD_R, Colors.withAlpha(Colors.SURFACE_1, 0.6f), Colors.LINE);
        float cx = x + w / 2f;
        float feet = y + h - 36f;
        float ph = Math.min(h - 70f, w * 1.25f);
        g.glow(cx, y + h * 0.42f, w * 0.42f, h * 0.36f, Colors.withAlpha(ThemeAccent.current(), 0.10f));
        g.glow(cx, feet + 2f, w * 0.28f, 7f, Colors.withAlpha(Colors.BONE, 0.18f));
        GameOptions o = MinecraftClient.getInstance().options;
        preview.parts(o::isPlayerModelPartEnabled, o.getMainArm().getValue());
        LocalSkin skin = LocalSkin.get();
        preview.render(g, cx, feet, ph, ui.mx, ui.my, skin.skinTexture(), skin.slim(), skin.capeTexture());
        ui.drag("skin#doll", x, y, w, h - 24f, drag);
        Txt.drawCenter(g, Txt.tr("phase-core.lobby.drag_hint"), cx, y + h - 18f, Txt.SMALL, Colors.ASH);
    }
}
