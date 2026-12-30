package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Atmosphere: the clocks of the client world tell the chosen time of day; the time from the server is untouched. */
//? if >=26.3 {
/*@Mixin(ClientClockManager.ClientClockInstance.class)
*///?} else {
@Mixin(ClientClockManager.class)
//?}
public abstract class ClockMixin {
    //? if >=26.3 {
    /*@ModifyReturnValue(method = "totalTicks", at = @At("RETURN"))
    *///?} else {
    @ModifyReturnValue(method = "getTotalTicks", at = @At("RETURN"))
    //?}
    private long phasecore$timeOfDay(long server) {
        return Features.on(Features.atmosphere) && !GameCompat.serverClock() ? Features.atmosphere.timeOfDay(server) : server;
    }
}
