package dev.phasecore.compat;

//? if <1.21 {
/*import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/^* What an item carries inside, in the versions that keep it in the tag of the item. ^/
public final class ItemTags {
    private static final String ITEMS = "Items";
    /^* The bit of the game's "HideFlags" that hides everything beyond enchantments and attributes. ^/
    private static final int HIDE_ADDITIONAL = 32;

    private ItemTags() {
    }

    /^* The items of a container by their slots, empty slots included; null when the item has none of its own. ^/
    public static List<ItemStack> container(ItemStack stack) {
        CompoundTag data = BlockItem.getBlockEntityData(stack);
        if (data == null || !data.contains(ITEMS, Tag.TAG_LIST)) {
            return null;
        }
        List<ItemStack> slots = new ArrayList<>();
        for (Tag entry : data.getList(ITEMS, Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) entry;
            int slot = item.getByte("Slot") & 255;
            while (slots.size() <= slot) {
                slots.add(ItemStack.EMPTY);
            }
            slots.set(slot, ItemStack.of(item));
        }
        return slots;
    }

    /^* The items of a bundle; empty for anything else. ^/
    public static List<ItemStack> bundle(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (!(stack.getItem() instanceof BundleItem) || tag == null) {
            return List.of();
        }
        List<ItemStack> items = new ArrayList<>();
        ListTag list = tag.getList(ITEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            items.add(ItemStack.of(list.getCompound(i)));
        }
        return items;
    }

    public static boolean hidesContents(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && (tag.getInt("HideFlags") & HIDE_ADDITIONAL) != 0;
    }
}
*///?}
