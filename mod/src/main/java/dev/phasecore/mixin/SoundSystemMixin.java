package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Quieter sounds: the start of every sound, and the ones that keep changing while they play. */
@Mixin(SoundEngine.class)
public abstract class SoundSystemMixin {
    @Unique
    private static float phasecore$quieter(float volume, SoundInstance sound) {
        ResourceLocation id = GameCompat.id(sound);
        return Features.on(Features.sounds) && id != null ? volume * Features.sounds.factor(id) : volume;
    }

    //? if >=1.21.11 {
    /*@ModifyExpressionValue(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;", at = @At(value = "INVOKE",
    *///?} else {
    @ModifyExpressionValue(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V", at = @At(value = "INVOKE",
    //?}
            target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"))
    private float phasecore$start(float volume, @Local(argsOnly = true) SoundInstance sound) {
        return phasecore$quieter(volume, sound);
    }

    @ModifyReturnValue(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("RETURN"))
    private float phasecore$running(float volume, SoundInstance sound) {
        return phasecore$quieter(volume, sound);
    }
}
