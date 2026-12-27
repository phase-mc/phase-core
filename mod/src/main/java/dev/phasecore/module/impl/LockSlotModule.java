package dev.phasecore.module.impl;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.GuiPose;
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
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Keeps the items of chosen hotbar slots from being thrown or shift-clicked away by accident. It only holds back
 * the player's own clicks; it never moves anything by itself.
 */
public final class LockSlotModule extends ActionKeyModule {
    public static final int SLOTS = Inventory.getSelectionSize();

    /** One bit per hotbar slot; changed with the key, never with a slider. */
    private final FloatSetting locked = add(new FloatSetting("locked_slots", 0f, 0f, (1 << SLOTS) - 1, 1f, FloatSetting.Format.INTEGER));
    private final BoolSetting marks = add(new BoolSetting("lock_marks", true));

    public LockSlotModule(KeyMapping key) {
        super(ModuleIds.LOCK_SLOT, ModuleCategory.UTILITIES, false, key);
        locked.visibleWhen(() -> false);
    }

    private int mask() {
        return Math.round(locked.value());
    }

    static boolean has(int mask, int slot) {
        return slot >= 0 && slot < SLOTS && (mask >> slot & 1) == 1;
    }

    public void tick(Minecraft client) {
        while (key().consumeClick()) {
            if (isActive() && client.player != null && client.screen == null) {
                toggle(GameCompat.selectedSlot(client.player.getInventory()));
            }
        }
    }

    public void toggle(int slot) {
        locked.set((float) (mask() ^ 1 << slot));
        boolean on = has(mask(), slot);
        Notices.show(on ? Notices.Kind.ON : Notices.Kind.OFF, Txt.tr(on ? "phase-core.lock.on" : "phase-core.lock.off", slot + 1), 1600);
    }

    /** The lock key over a hotbar slot of an open container. */
    public boolean toggle(Player player, Slot slot) {
        if (!isActive() || slot == null || slot.container != player.getInventory() || slot.getContainerSlot() >= SLOTS) {
            return false;
        }
        toggle(slot.getContainerSlot());
        return true;
    }

    private boolean held(Player player, int slot) {
        return has(mask(), slot) && !player.getInventory().getItem(slot).isEmpty();
    }

    private boolean held(Player player, Slot slot) {
        return slot.container == player.getInventory() && held(player, slot.getContainerSlot());
    }

    private boolean refuse() {
        Notices.show(Notices.Kind.BLOCKED, Txt.tr("phase-core.lock.held"), 1400);
        return false;
    }

    /** The drop key in the world. */
    public boolean allowsDrop(Player player) {
        return !isActive() || !held(player, GameCompat.selectedSlot(player.getInventory())) || refuse();
    }

    /** A click in a container; taking the item with the cursor on purpose stays possible. */
    public boolean allowsClick(Player player, AbstractContainerMenu handler, int slotId, int button, ClickType action) {
        if (!isActive() || mask() == 0) {
            return true;
        }
        boolean over = slotId >= 0 && slotId < handler.slots.size() && held(player, handler.getSlot(slotId));
        boolean stop = switch (action) {
            case THROW, QUICK_MOVE -> over;
            case SWAP -> over || held(player, button);
            case PICKUP_ALL -> gathers(player, handler.getCarried());
            default -> false;
        };
        return !stop || refuse();
    }

    /** A double click collects equal items from every slot, locked ones too. */
    private boolean gathers(Player player, ItemStack cursor) {
        for (int i = 0; i < SLOTS && !cursor.isEmpty(); i++) {
            if (held(player, i) && ItemStack.isSameItemSameComponents(cursor, player.getInventory().getItem(i))) {
                return true;
            }
        }
        return false;
    }

    /** Small locks over the hotbar, called in its layer. */
    public void hud(GuiGraphics context, Minecraft client) {
        if (!isActive() || !marks.on() || mask() == 0 || client.player == null || client.player.isSpectator()) {
            return;
        }
        int x = context.guiWidth() / 2 - 88;
        int y = context.guiHeight() - 19;
        Gfx g = begin(context, client, 260f);
        for (int i = 0; i < SLOTS; i++) {
            if (has(mask(), i)) {
                mark(g, x + i * 20, y);
            }
        }
        end(g);
    }

    /** The same lock over a slot of an open container. */
    public void slot(GuiGraphics context, Minecraft client, Slot slot) {
        if (isActive() && marks.on() && client.player != null && slot.container == client.player.getInventory()
                && has(mask(), slot.getContainerSlot())) {
            Gfx g = begin(context, client, 330f);
            mark(g, slot.x, slot.y);
            end(g);
        }
    }

    private static Gfx begin(GuiGraphics context, Minecraft client, float z) {
        GuiPose.push(context);
        GuiPose.raise(context, z);
        return Gfx.begin(context, (float) client.getWindow().getGuiScale());
    }

    private static void end(Gfx g) {
        g.flush();
        GuiPose.pop(g.ctx());
    }

    private static void mark(Gfx g, float x, float y) {
        g.circle(x + 1.5f, y + 1.5f, 3.6f, Colors.withAlpha(Colors.NIGHT, 0.85f));
        Icons.draw(g, Icon.LOCK, x + 1.5f, y + 1.5f, 5.5f, Colors.BONE);
    }
}
