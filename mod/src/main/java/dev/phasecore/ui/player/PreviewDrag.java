package dev.phasecore.ui.player;

import dev.phasecore.ui.Ui;

/** Turns a mouse drag into preview rotation. */
public final class PreviewDrag implements Ui.Drag {
    private final PlayerPreview preview;
    private float last = Float.NaN;

    public PreviewDrag(PlayerPreview preview) {
        this.preview = preview;
    }

    @Override
    public void drag(float x, float y) {
        if (Float.isNaN(last)) {
            last = x;
            preview.beginDrag();
            return;
        }
        preview.drag(x - last);
        last = x;
    }

    @Override
    public void release(float x, float y) {
        last = Float.NaN;
        preview.endDrag();
    }
}
