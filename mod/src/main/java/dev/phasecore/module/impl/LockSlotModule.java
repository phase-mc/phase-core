package dev.phasecore.module.impl;

import dev.phasecore.hud.Notices;
import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

/**
 * Keeps the items of chosen hotbar slots from being thrown or shift-clicked away by accident. It only holds back
 * the player's own clicks; it never moves anything by itself.
 */
public final class LockSlotModule extends ActionKeyModule {
    public static final int SLOTS = PlayerInventory.getHotbarSize();

    /** One bit per hotbar slot; changed with the key, never with a slider. */
    private final FloatSetting locked = add(new FloatSetting("locked_slots", 0f, 0f, (1 << SLOTS) - 1, 1f, FloatSetting.Format.INTEGER));
    private final BoolSetting marks = add(new BoolSetting("lock_marks", true));

    public LockSlotModule(KeyBinding key) {
        super(ModuleIds.LOCK_SLOT, ModuleCategory.UTILITIES, false, key);
        locked.visibleWhen(() -> false);
    }

    private int mask() {
        return Math.round(locked.value());
    }

    static boolean has(int mask, int slot) {
        return slot >= 0 && slot < SLOTS && (mask >> slot & 1) == 1;
    }

    public void tick(MinecraftClient client) {
        while (key().wasPressed()) {
            if (isActive() && client.player != null && client.currentScreen == null) {
                toggle(client.player.getInventory().selectedSlot);
            }
        }
    }

    public void toggle(int slot) {
        locked.set((float) (mask() ^ 1 << slot));
        boolean on = has(mask(), slot);
        Notices.show(on ? Notices.Kind.ON : Notices.Kind.OFF, Txt.tr(on ? "phase-core.lock.on" : "phase-core.lock.off", slot + 1), 1600);
    }

    /** The lock key over a hotbar slot of an open container. */
    public boolean toggle(PlayerEntity player, Slot slot) {
        if (!isActive() || slot == null || slot.inventory != player.getInventory() || slot.getIndex() >= SLOTS) {
            return false;
        }
        toggle(slot.getIndex());
        return true;
    }

    private boolean held(PlayerEntity player, int slot) {
        return has(mask(), slot) && !player.getInventory().getStack(slot).isEmpty();
    }

    private boolean held(PlayerEntity player, Slot slot) {
        return slot.inventory == player.getInventory() && held(player, slot.getIndex());
    }

    private boolean refuse() {
        Notices.show(Notices.Kind.BLOCKED, Txt.tr("phase-core.lock.held"), 1400);
        return false;
    }

    /** The drop key in the world. */
    public boolean allowsDrop(PlayerEntity player) {
        return !isActive() || !held(player, player.getInventory().selectedSlot) || refuse();
    }

    /** A click in a container; taking the item with the cursor on purpose stays possible. */
    public boolean allowsClick(PlayerEntity player, ScreenHandler handler, int slotId, int button, SlotActionType action) {
        if (!isActive() || mask() == 0) {
            return true;
        }
        boolean over = slotId >= 0 && slotId < handler.slots.size() && held(player, handler.getSlot(slotId));
        boolean stop = switch (action) {
            case THROW, QUICK_MOVE -> over;
            case SWAP -> over || held(player, button);
            case PICKUP_ALL -> gathers(player, handler.getCursorStack());
            default -> false;
        };
        return !stop || refuse();
    }

    /** A double click collects equal items from every slot, locked ones too. */
    private boolean gathers(PlayerEntity player, ItemStack cursor) {
        for (int i = 0; i < SLOTS && !cursor.isEmpty(); i++) {
            if (held(player, i) && ItemStack.areItemsAndComponentsEqual(cursor, player.getInventory().getStack(i))) {
                return true;
            }
        }
        return false;
    }

    /** Small locks over the hotbar, called in its layer. */
    public void hud(DrawContext context, MinecraftClient client) {
        if (!isActive() || !marks.on() || mask() == 0 || client.player == null || client.player.isSpectator()) {
            return;
        }
        int x = context.getScaledWindowWidth() / 2 - 88;
        int y = context.getScaledWindowHeight() - 19;
        Gfx g = begin(context, client, 260f);
        for (int i = 0; i < SLOTS; i++) {
            if (has(mask(), i)) {
                mark(g, x + i * 20, y);
            }
        }
        end(g);
    }

    /** The same lock over a slot of an open container. */
    public void slot(DrawContext context, MinecraftClient client, Slot slot) {
        if (isActive() && marks.on() && client.player != null && slot.inventory == client.player.getInventory()
                && has(mask(), slot.getIndex())) {
            Gfx g = begin(context, client, 330f);
            mark(g, slot.x, slot.y);
            end(g);
        }
    }

    private static Gfx begin(DrawContext context, MinecraftClient client, float z) {
        context.getMatrices().push();
        context.getMatrices().translate(0f, 0f, z);
        return Gfx.begin(context, (float) client.getWindow().getScaleFactor());
    }

    private static void end(Gfx g) {
        g.flush();
        g.ctx().getMatrices().pop();
    }

    private static void mark(Gfx g, float x, float y) {
        g.circle(x + 1.5f, y + 1.5f, 3.6f, Colors.withAlpha(Colors.NIGHT, 0.85f));
        Icons.draw(g, Icon.LOCK, x + 1.5f, y + 1.5f, 5.5f, Colors.BONE);
    }
}
