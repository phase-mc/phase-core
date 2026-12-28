package dev.phasecore.mixin;

//? if <26.1 {
import dev.phasecore.Features;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Atmosphere: the client world reports the chosen time of day; the stored server time is untouched. */
@Mixin(Level.class)
public abstract class WorldMixin {
    @Shadow
    @Final
    protected WritableLevelData levelData;

    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void phasecore$timeOfDay(CallbackInfoReturnable<Long> cir) {
        if ((Object) this instanceof ClientLevel && Features.on(Features.atmosphere)) {
            cir.setReturnValue(Features.atmosphere.timeOfDay(levelData.getDayTime()));
        }
    }
}
//?}
