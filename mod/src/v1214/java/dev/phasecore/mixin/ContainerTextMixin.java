package dev.phasecore.mixin;

//? if >=1.21.5 {
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.module.impl.ContainerPreviewModule;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With the grid in the tooltip the list of the first five items would only repeat it. */
@Mixin(ItemStack.class)
public abstract class ContainerTextMixin {
    @Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true)
    private void phasecore$noList(CallbackInfo ci, @Local(argsOnly = true) DataComponentType<?> type) {
        if (type == DataComponents.CONTAINER && ContainerPreviewModule.replacesList((ItemStack) (Object) this)) {
            ci.cancel();
        }
    }
}
//?}
