package dev.phasecore.hud;

import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;

import java.util.List;

/** Inventory slots for widgets that read all of them every frame: the game's own getter makes an iterator per call. */
public final class Slots {
    private Slots() {
    }

    public static ItemStack at(PlayerInventory inventory, int slot) {
        return pick(inventory.main, inventory.armor, inventory.offHand, slot);
    }

    /** The order of the game: the inventory with the hotbar, armor, second hand. */
    static <T> T pick(List<T> main, List<T> armor, List<T> offHand, int slot) {
        if (slot < main.size()) {
            return main.get(slot);
        }
        int rest = slot - main.size();
        return rest < armor.size() ? armor.get(rest) : offHand.get(rest - armor.size());
    }
}
