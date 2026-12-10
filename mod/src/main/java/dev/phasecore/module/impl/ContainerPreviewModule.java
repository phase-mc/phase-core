package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.ui.ContainerTooltip;
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipData;
import net.minecraft.util.collection.DefaultedList;

import java.util.Optional;

/** Shows what the game already knows about a shulker box in hand: its slots, right in the tooltip. */
public final class ContainerPreviewModule extends Module {
    private static final int COLUMNS = 9;
    private static final int MAX_ROWS = 6;
    private static final int SHULKER_ROWS = 3;

    /** The slots of a container item. */
    public record Contents(DefaultedList<ItemStack> slots, int rows) implements TooltipData {
    }

    private final ChoiceSetting when = add(new ChoiceSetting("preview_when", "always", "always", "shift"));
    /** Contents of the last container under the cursor: components never change, a new one replaces them. */
    private ContainerComponent last;
    private Optional<TooltipData> lastData = Optional.empty();
    private static ContainerTooltip grid;

    public ContainerPreviewModule() {
        super(ModuleIds.CONTAINER_PREVIEW, ModuleCategory.UTILITIES, true);
    }

    public static void register() {
        TooltipComponentCallback.EVENT.register(data -> data instanceof Contents contents ? grid(contents) : null);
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
        return isActive() && (when.is("always") || Screen.hasShiftDown());
    }

    /** Whether the grid stands in for the game's list of the first few items. */
    public static boolean replacesList(ItemStack stack) {
        // also asked by the search index on its own thread, so it keeps away from the cache below
        ContainerComponent contents = Features.containers.now() ? stack.get(DataComponentTypes.CONTAINER) : null;
        return contents != null && contents.iterateNonEmpty().iterator().hasNext();
    }

    public Optional<TooltipData> data(ItemStack stack) {
        ContainerComponent contents = now() ? stack.get(DataComponentTypes.CONTAINER) : null;
        if (contents == null) {
            return Optional.empty();
        }
        if (contents != last) {
            last = contents;
            boolean shulker = stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
            boolean empty = !contents.iterateNonEmpty().iterator().hasNext();
            int rows = rows((int) contents.stream().count(), shulker);
            DefaultedList<ItemStack> slots = DefaultedList.ofSize(rows * COLUMNS, ItemStack.EMPTY);
            contents.copyTo(slots);
            lastData = empty ? Optional.empty() : Optional.of(new Contents(slots, rows));
        }
        return lastData;
    }
}
