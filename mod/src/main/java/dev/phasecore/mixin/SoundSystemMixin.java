package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.phasecore.Features;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Quieter sounds: the start of every sound, and the ones that keep changing while they play. */
@Mixin(SoundSystem.class)
public abstract class SoundSystemMixin {
    @Unique
    private static float phasecore$quieter(float volume, SoundInstance sound) {
        return Features.on(Features.sounds) && sound.getId() != null ? volume * Features.sounds.factor(sound.getId()) : volume;
    }

    @ModifyExpressionValue(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/sound/SoundSystem;getAdjustedVolume(FLnet/minecraft/sound/SoundCategory;)F"))
    private float phasecore$start(float volume, @Local(argsOnly = true) SoundInstance sound) {
        return phasecore$quieter(volume, sound);
    }

    @ModifyReturnValue(method = "getAdjustedVolume(Lnet/minecraft/client/sound/SoundInstance;)F", at = @At("RETURN"))
    private float phasecore$running(float volume, SoundInstance sound) {
        return phasecore$quieter(volume, sound);
    }
}
