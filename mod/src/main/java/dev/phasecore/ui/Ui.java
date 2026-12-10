package dev.phasecore.ui;

import dev.phasecore.ui.core.Anim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Immediate-mode input for Phase screens: widgets register hit areas while drawing; the next input
 * event is matched against the areas of the last frame, topmost first. Layers let popovers block
 * everything below them.
 */
public final class Ui {
    public interface Drag {
        void drag(float x, float y);

        default void release(float x, float y) {
        }
    }

    public interface Scroll {
        boolean scroll(float amount);
    }

    private record Hit(String id, float x, float y, float w, float h, int layer, Runnable click, Runnable rightClick,
                       Drag drag, Scroll scroll) {
        boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private final Map<String, Anim> anims = new HashMap<>();
    private List<Hit> current = new ArrayList<>();
    private List<Hit> previous = new ArrayList<>();
    private int layer;
    private int inputLayer;
    private String hot;
    private String pressed;
    private Drag dragging;
    public float mx = -1;
    public float my = -1;

    public void beginFrame(float mouseX, float mouseY) {
        List<Hit> swap = previous;
        previous = current;
        current = swap;
        current.clear();
        mx = mouseX;
        my = mouseY;
        layer = 0;
        hot = null;
        for (int i = previous.size() - 1; i >= 0; i--) {
            Hit h = previous.get(i);
            if (h.layer >= inputLayer && (h.click != null || h.drag != null) && h.contains(mx, my)) {
                hot = h.id;
                break;
            }
        }
    }

    /** New hits go to this layer; layer 1+ is for popovers. */
    public void layer(int value) {
        layer = value;
    }

    /** Only hits on this layer or above receive input (set while a popover is open). */
    public void inputLayer(int value) {
        inputLayer = value;
    }

    public int inputLayerValue() {
        return inputLayer;
    }

    public Anim anim(String id, Supplier<Anim> factory) {
        Anim a = anims.get(id);
        if (a == null) {
            a = factory.get();
            anims.put(id, a);
        }
        return a;
    }

    /** Hover progress 0..1 for a widget, eased over 200 ms. */
    public float hover(String id) {
        Anim a = anim(id + "#h", () -> Anim.fade(0f));
        a.set(isHot(id));
        return a.get();
    }

    public float press(String id) {
        Anim a = anim(id + "#p", () -> Anim.fade(0f, 120f));
        a.set(id.equals(pressed) && isHot(id));
        return a.get();
    }

    public boolean isHot(String id) {
        return id.equals(hot);
    }

    public boolean hoverAny(float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public void click(String id, float x, float y, float w, float h, Runnable onClick) {
        current.add(new Hit(id, x, y, w, h, layer, onClick, null, null, null));
    }

    public void click(String id, float x, float y, float w, float h, Runnable onClick, Runnable onRightClick) {
        current.add(new Hit(id, x, y, w, h, layer, onClick, onRightClick, null, null));
    }

    public void drag(String id, float x, float y, float w, float h, Drag drag) {
        current.add(new Hit(id, x, y, w, h, layer, null, null, drag, null));
    }

    /** Blocks input to anything below inside this rect (panels, popovers). */
    public void block(String id, float x, float y, float w, float h) {
        current.add(new Hit(id, x, y, w, h, layer, () -> {
        }, null, null, null));
    }

    public void scroll(String id, float x, float y, float w, float h, Scroll scroll) {
        current.add(new Hit(id, x, y, w, h, layer, null, null, null, scroll));
    }

    /** Returns true when a widget took the click. */
    public boolean mouseDown(float x, float y, int button) {
        for (int i = current.size() - 1; i >= 0; i--) {
            Hit h = current.get(i);
            if (h.layer < inputLayer || !h.contains(x, y) || h.scroll != null && h.click == null && h.drag == null) {
                continue;
            }
            if (button == 0 && h.drag != null) {
                dragging = h.drag;
                pressed = h.id;
                h.drag.drag(x, y);
                return true;
            }
            if (button == 0 && h.click != null) {
                pressed = h.id;
                return true;
            }
            if (button == 1 && h.rightClick != null) {
                h.rightClick.run();
                return true;
            }
            if (h.click != null) {
                return true;
            }
        }
        return false;
    }

    /** Fires the click if the button is released over the same widget. */
    public boolean mouseUp(float x, float y, int button) {
        if (dragging != null) {
            Drag d = dragging;
            dragging = null;
            pressed = null;
            d.release(x, y);
            return true;
        }
        String id = pressed;
        pressed = null;
        if (button != 0 || id == null) {
            return false;
        }
        for (int i = current.size() - 1; i >= 0; i--) {
            Hit h = current.get(i);
            if (h.layer >= inputLayer && h.id.equals(id) && h.contains(x, y) && h.click != null) {
                h.click.run();
                return true;
            }
        }
        return false;
    }

    public boolean mouseDrag(float x, float y) {
        if (dragging != null) {
            dragging.drag(x, y);
            return true;
        }
        return false;
    }

    public boolean mouseScroll(float x, float y, float amount) {
        for (int i = current.size() - 1; i >= 0; i--) {
            Hit h = current.get(i);
            if (h.layer >= inputLayer && h.scroll != null && h.contains(x, y) && h.scroll.scroll(amount)) {
                return true;
            }
        }
        return false;
    }

    /** True when the point is over any hit on the input layer (used to close popovers on outside clicks). */
    public boolean overLayer(float x, float y, int onLayer) {
        for (Hit h : current) {
            if (h.layer == onLayer && h.contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    public boolean dragging() {
        return dragging != null;
    }
}
