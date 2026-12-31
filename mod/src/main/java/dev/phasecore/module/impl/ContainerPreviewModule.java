package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
//? if <1.21
/*import dev.phasecore.compat.ItemTags;*/
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.ui.ContainerTooltip;
//? if >=26.1 {
/*import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
*///?} else {
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback;
//?}
import net.minecraft.core.NonNullList;
//? if >=1.21
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
//? if >=1.21
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

//? if <1.21
/*import java.util.List;*/
import java.util.Optional;

/** Shows what the game already knows about a shulker box in hand: its slots, right in the tooltip. */
public final class ContainerPreviewModule extends Module {
    private static final int COLUMNS = 9;
    private static final int MAX_ROWS = 6;
    private static final int SHULKER_ROWS = 3;

    /** The slots of a container item. */
    public record Contents(NonNullList<ItemStack> slots, int rows) implements TooltipComponent {
    }

    private final ChoiceSetting when = add(new ChoiceSetting("preview_when", "always", "always", "shift"));
    /** Contents of the last container under the cursor: components never change, a new one replaces them. */
    //? if >=1.21 {
    private ItemContainerContents last;
    //?} else {
    /*private Object last;
    *///?}
    private Optional<TooltipComponent> lastData = Optional.empty();
    private static ContainerTooltip grid;

    public ContainerPreviewModule() {
        super(ModuleIds.CONTAINER_PREVIEW, ModuleCategory.UTILITIES, true);
    }

    public static void register() {
        //? if >=26.1 {
        /*ClientTooltipComponentCallback.EVENT.register(data -> data instanceof Contents contents ? grid(contents) : null);
        *///?} else {
        TooltipComponentCallback.EVENT.register(data -> data instanceof Contents contents ? grid(contents) : null);
        //?}
    }

    private static ContainerTooltip grid(Contents contents) {
        if (grid == null || grid.contents() != contents) {
            grid = new ContainerTooltip(contents);
        }
        return grid;
    }

    static int rows(int slots, boolean shulker) {
        return shulker ? SHULKER_ROWS : Math.max(1, Math.min(MAX_ROWS, (slots + COLUMNS - 1) / COLUMNS));
    }

    private boolean now() {
        return isActive() && (when.is("always") || GameCompat.shiftDown());
    }

    /** Whether the grid stands in for the game's list of the first few items. */
    public static boolean replacesList(ItemStack stack) {
        // also asked by the search index on its own thread, so it keeps away from the cache below
        //? if >=1.21 {
        ItemContainerContents contents = Features.containers.now() ? stack.get(DataComponents.CONTAINER) : null;
        return contents != null && contents.nonEmptyItems().iterator().hasNext();
        //?} else {
        /*List<ItemStack> slots = Features.containers.now() ? ItemTags.container(stack) : null;
        return slots != null && slots.stream().anyMatch(inner -> !inner.isEmpty());
        *///?}
    }

    public Optional<TooltipComponent> data(ItemStack stack) {
        //? if >=1.21 {
        ItemContainerContents contents = now() ? stack.get(DataComponents.CONTAINER) : null;
        if (contents == null) {
            return Optional.empty();
        }
        if (contents != last) {
            last = contents;
            boolean shulker = stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
            boolean empty = !contents.nonEmptyItems().iterator().hasNext();
            //? if >=26.1 && <26.3 {
            /*int rows = rows((int) contents.allItemsCopyStream().count(), shulker);
            *///?} else {
            int rows = rows((int) contents.stream().count(), shulker);
            //?}
            NonNullList<ItemStack> slots = NonNullList.withSize(rows * COLUMNS, ItemStack.EMPTY);
            contents.copyInto(slots);
            lastData = empty ? Optional.empty() : Optional.of(new Contents(slots, rows));
        }
        //?} else {
        /*Object tag = stack.getTag();
        if (tag == null || !now()) {
            return Optional.empty();
        }
        if (tag != last) {
            last = tag;
            List<ItemStack> inner = ItemTags.container(stack);
            if (inner == null || inner.stream().allMatch(ItemStack::isEmpty)) {
                lastData = Optional.empty();
            } else {
                boolean shulker = stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
                int rows = rows(inner.size(), shulker);
                NonNullList<ItemStack> slots = NonNullList.withSize(rows * COLUMNS, ItemStack.EMPTY);
                for (int i = 0; i < Math.min(inner.size(), slots.size()); i++) {
                    slots.set(i, inner.get(i));
                }
                lastData = Optional.of(new Contents(slots, rows));
            }
        }
        *///?}
        return lastData;
    }
}
