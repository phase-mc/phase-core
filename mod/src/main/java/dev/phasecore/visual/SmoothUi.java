package dev.phasecore.visual;

import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.core.Anim;
import net.minecraft.client.MinecraftClient;

/** Short movements for the game's own interface: hotbar frame, player list, chat and the third-person camera. */
public final class SmoothUi extends Module {
    private final BoolSetting hotbar = add(new BoolSetting("smooth_hotbar", true));
    private final BoolSetting tab = add(new BoolSetting("smooth_tab", true));
    private final BoolSetting chat = add(new BoolSetting("smooth_chat", true));
    private final BoolSetting camera = add(new BoolSetting("smooth_camera", true));

    private final Anim slot = Anim.move(0f, 140f);
    private final Anim list = Anim.move(0f, 200f);
    private final Anim message = Anim.move(0f, 180f);
    private final Anim distance = Anim.move(1f, 280f);
    private boolean third;

    public SmoothUi() {
        super(ModuleIds.SMOOTH_UI, ModuleCategory.INTERFACE, true);
    }

    /** Horizontal shift of the hotbar frame in GUI pixels, relative to the selected slot. */
    public float slotShift(int selected) {
        if (!isActive() || !hotbar.on()) {
            slot.snap(selected);
            return 0f;
        }
        // the wheel wraps 9 → 1; flying across the whole bar would only distract
        if (Math.abs(selected - slot.target()) > 5f) {
            slot.snap(selected);
        }
        slot.set(selected);
        return (slot.get() - selected) * 20f;
    }

    /** Whether the player list is drawn, including the moment it slides away. */
    public boolean listShown(boolean pressed) {
        if (!isActive() || !tab.on()) {
            list.snap(pressed ? 1f : 0f);
            return pressed;
        }
        list.set(pressed);
        return pressed || list.get() > 0.01f;
    }

    /** Vertical shift of the player list. */
    public float listShift(MinecraftClient client) {
        float t = list.get();
        if (t >= 1f) {
            return 0f;
        }
        int rows = Math.min(20, client.getNetworkHandler() == null ? 1 : client.getNetworkHandler().getListedPlayerListEntries().size());
        return -(1f - t) * (rows * 9 + 40);
    }

    public void messageAdded(int lines) {
        if (isActive() && chat.on()) {
            message.snap(Math.min(3f, message.get() + lines));
            message.set(0f);
        }
    }

    /** Chat lines that still have to slide in. */
    public float chatShift() {
        return isActive() && chat.on() ? message.get() : 0f;
    }

    /** Called with every camera update; leaving the first person starts the pull back. */
    public void perspective(boolean thirdPerson) {
        if (thirdPerson != third) {
            third = thirdPerson;
            if (thirdPerson) {
                distance.snap(0.2f);
                distance.set(1f);
            }
        }
    }

    /** Share of the third-person distance. */
    public float cameraDistance() {
        return isActive() && camera.on() ? distance.get() : 1f;
    }
}
