package dev.phasecore.mixin;

//? if <1.21.5 {
import dev.phasecore.module.impl.ContainerPreviewModule;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
//? if <1.21
/*import net.minecraft.world.level.BlockGetter;*/
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** With the grid in the tooltip the list of the first five items would only repeat it. */
@Mixin(ShulkerBoxBlock.class)
public abstract class ShulkerBoxBlockMixin {
    //? if >=1.21 {
    @Inject(method = "appendHoverText", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getOrDefault(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;"))
    private void phasecore$noList(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag options, CallbackInfo ci) {
    //?} else {
    /*@Inject(method = "appendHoverText", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/BlockItem;getBlockEntityData(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/nbt/CompoundTag;"))
    private void phasecore$noList(ItemStack stack, BlockGetter world, List<Component> tooltip, TooltipFlag options, CallbackInfo ci) {
    *///?}
        if (ContainerPreviewModule.replacesList(stack)) {
            ci.cancel();
        }
    }
}
//?}
