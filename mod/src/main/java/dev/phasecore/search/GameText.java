package dev.phasecore.search;

//? if <1.21
/*import dev.phasecore.compat.ItemTags;*/
//? if >=1.21
import net.minecraft.core.component.DataComponentType;
//? if >=1.21
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
//? if >=1.21
import net.minecraft.world.item.component.BundleContents;
//? if >=1.21
import net.minecraft.world.item.component.ItemContainerContents;
//? if >=1.21.5
/*import net.minecraft.world.item.component.TooltipDisplay;*/

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The game's texts as the search reads them: only what the player can see. */
public final class GameText {
    /** A container inside a container is read, deeper ones are not. */
    private static final int DEPTH = 2;

    private GameText() {
    }

    /** Visible characters of a text, each with its style; formatting codes are already applied. */
    private record Flat(String text, List<Style> styles) {
        static Flat of(FormattedText source) {
            StringBuilder text = new StringBuilder();
            List<Style> styles = new ArrayList<>();
            StringDecomposer.iterateFormatted(source, Style.EMPTY, (index, style, codePoint) -> {
                text.appendCodePoint(codePoint);
                while (styles.size() < text.length()) {
                    styles.add(style);
                }
                return true;
            });
            return new Flat(text.toString(), styles);
        }

        /** Scrambled characters cannot be read on screen, so they cannot be found either. */
        String readable() {
            char[] chars = text.toCharArray();
            for (int i = 0; i < chars.length; i++) {
                if (styles.get(i).isObfuscated()) {
                    chars[i] = '\n';
                }
            }
            return new String(chars);
        }
    }

    public static String searchable(FormattedText text) {
        return SearchText.normalize(Flat.of(text).readable());
    }

    /** The same text with the found words in the accent colour; styles, links and hovers stay. */
    public static Component highlight(Component source, SearchText query, int color) {
        Flat flat = Flat.of(source);
        int[] ranges = query.ranges(SearchText.normalize(flat.readable()));
        if (ranges.length == 0) {
            return source;
        }
        MutableComponent out = Component.empty();
        int range = 0;
        int from = 0;
        boolean hit = false;
        for (int i = 0; i <= flat.text().length(); i++) {
            boolean turn = range < ranges.length && ranges[range] == i;
            if (i > from && (turn || i == flat.text().length() || !flat.styles().get(i).equals(flat.styles().get(from)))) {
                Style style = flat.styles().get(from);
                if (hit) {
                    style = style.withColor(color & 0xFFFFFF).withUnderlined(true);
                }
                out.append(Component.literal(flat.text().substring(from, i)).withStyle(style));
                from = i;
            }
            if (turn) {
                hit = !hit;
                range++;
            }
        }
        return out;
    }

    /** Everything about an item the search looks through: its tooltip, plain name, id and what is stored in it. */
    public static String item(ItemStack stack, Player player) {
        StringBuilder out = new StringBuilder();
        item(stack, player, DEPTH, out);
        return SearchText.normalize(out.toString());
    }

    private static void item(ItemStack stack, Player player, int depth, StringBuilder out) {
        if (stack.isEmpty()) {
            return;
        }
        List<Component> lines;
        try {
            //? if >=1.21 {
            lines = stack.getTooltipLines(Item.TooltipContext.of(player.level()), player, TooltipFlag.NORMAL);
            //?} else {
            /*lines = stack.getTooltipLines(player, TooltipFlag.NORMAL);
            *///?}
        } catch (RuntimeException e) {
            // a tooltip of another mod failed: the name is still on screen
            lines = List.of(stack.getHoverName());
        }
        // no lines at all means the tooltip is hidden, and the search does not look behind it
        if (lines.isEmpty()) {
            return;
        }
        for (Component line : lines) {
            out.append(SearchText.withDigits(Flat.of(line).readable())).append('\n');
        }
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        out.append(Flat.of(stack.getItem().getName(stack)).readable()).append('\n')
                .append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append('\n')
                .append(path.replace('_', ' ')).append('\n');
        if (depth > 0) {
            inside(stack, inner -> item(inner, player, depth - 1, out));
        }
    }

    /** The same about the item alone, without what is stored in it, every line once. */
    public static String itself(ItemStack stack, Player player) {
        StringBuilder out = new StringBuilder();
        item(stack, player, 0, out);
        return SearchText.normalize(out.toString()).lines().distinct().collect(Collectors.joining("\n"));
    }

    /** The stacks a shulker box or a bundle holds, as far as its tooltip may show them. */
    public static void inside(ItemStack stack, Consumer<ItemStack> each) {
        //? if >=1.21 {
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null && shows(stack, DataComponents.CONTAINER)) {
            //? if >=26.1 {
            /*container.nonEmptyItemCopyStream().forEach(each);
            *///?} else {
            for (ItemStack inner : container.nonEmptyItems()) {
                each.accept(inner);
            }
            //?}
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null && shows(stack, DataComponents.BUNDLE_CONTENTS)) {
            //? if >=26.3 {
            /*bundle.itemCopies().forEach(each);
            *///?} else if >=26.1 {
            /*bundle.itemCopyStream().forEach(each);
            *///?} else {
            for (ItemStack inner : bundle.items()) {
                each.accept(inner);
            }
            //?}
        }
        //?} else {
        /*if (ItemTags.hidesContents(stack)) {
            return;
        }
        List<ItemStack> container = ItemTags.container(stack);
        if (container != null) {
            for (ItemStack inner : container) {
                each.accept(inner);
            }
        }
        for (ItemStack inner : ItemTags.bundle(stack)) {
            each.accept(inner);
        }
        *///?}
    }

    //? if >=1.21 {
    private static boolean shows(ItemStack stack, DataComponentType<?> part) {
        //? if >=1.21.5 {
        /*return stack.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT).shows(part);
        *///?} else {
        return !stack.has(DataComponents.HIDE_ADDITIONAL_TOOLTIP);
        //?}
    }
    //?}
}
