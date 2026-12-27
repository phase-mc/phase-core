package dev.phasecore.hud;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Inventory slots for widgets that read all of them every frame: the getter of 1.21.1 makes an iterator per call. */
public final class Slots {
    private Slots() {
    }

    public static ItemStack at(Inventory inventory, int slot) {
        //? if >=1.21.11 {
        /*return inventory.getItem(slot);
        *///?} else {
        return pick(inventory.items, inventory.armor, inventory.offhand, slot);
        //?}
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
