package dev.phasecore.mixin;

import dev.phasecore.Features;
import dev.phasecore.combat.SoundFiles;
import dev.phasecore.module.impl.HitSounds;
import net.minecraft.client.sound.OggAudioStream;
import net.minecraft.client.sound.SoundLoader;
import net.minecraft.client.sound.StaticSound;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The player's own hit and win sounds come straight from their folder: only paths the Hit sounds module handed out
 * are read, each checked again (a plain .ogg inside the folder, not over the size limit). They are cached like the
 * game's own sounds and closed with them.
 */
@Mixin(SoundLoader.class)
public abstract class SoundLoaderMixin {
    @Shadow
    @Final
    private Map<Identifier, CompletableFuture<StaticSound>> loadedSounds;

    @Inject(method = "loadStatic(Lnet/minecraft/util/Identifier;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"),
            cancellable = true)
    private void phasecore$ownSound(Identifier id, CallbackInfoReturnable<CompletableFuture<StaticSound>> cir) {
        if (!HitSounds.NAMESPACE.equals(id.getNamespace()) || Features.hitSounds == null) {
            return;
        }
        Path file = Features.hitSounds.file(id);
        if (file == null) {
            return;
        }
        cir.setReturnValue(loadedSounds.computeIfAbsent(id, key -> CompletableFuture.supplyAsync(() -> {
            if (file.getParent() == null || !SoundFiles.usable(file.getParent(), file.getFileName().toString())) {
                throw new CompletionException(new IOException("Not a usable sound file: " + file.getFileName()));
            }
            try (InputStream in = Files.newInputStream(file); OggAudioStream ogg = new OggAudioStream(in)) {
                return new StaticSound(ogg.readAll(), ogg.getFormat());
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, Util.getDownloadWorkerExecutor())));
    }
}
