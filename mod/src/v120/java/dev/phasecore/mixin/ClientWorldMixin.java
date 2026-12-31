package dev.phasecore.mixin;

//? if <1.21.4 {
import dev.phasecore.Features;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Mixin;

import java.util.function.Supplier;

/**
 * The sky and its light turn by this angle, which the game does not take from {@link Level#getDayTime()}; both
 * have to agree, or shader packs and the sky would show different hours. The moon phase stays the server's own.
 * The weather is split the same way: the gradients are what is drawn, while whether it rains is the server's word,
 * because the trident asks that.
 */
@Mixin(ClientLevel.class)
public abstract class ClientWorldMixin extends Level {
    private ClientWorldMixin(WritableLevelData properties, ResourceKey<Level> registryRef, RegistryAccess registryManager,
                             Holder<DimensionType> dimension, Supplier<ProfilerFiller> profiler, boolean isClient,
                             boolean debugWorld, long biomeAccess, int maxChainedNeighborUpdates) {
        super(properties, registryRef, registryManager, dimension, profiler, isClient, debugWorld, biomeAccess, maxChainedNeighborUpdates);
    }

    @Override
    public float getTimeOfDay(float tickDelta) {
        return Features.on(Features.atmosphere) ? dimensionType().timeOfDay(getDayTime()) : super.getTimeOfDay(tickDelta);
    }

    @Override
    public float getRainLevel(float delta) {
        float server = super.getRainLevel(delta);
        return Features.on(Features.atmosphere) ? Features.atmosphere.rain(server) : server;
    }

    @Override
    public float getThunderLevel(float delta) {
        float server = Mth.lerp(delta, oThunderLevel, thunderLevel) * super.getRainLevel(delta);
        return Features.on(Features.atmosphere) ? Features.atmosphere.thunder(server) : server;
    }

    @Override
    public boolean isRaining() {
        return rainLevel > 0.2f;
    }

    @Override
    public boolean isThundering() {
        return dimensionType().hasSkyLight() && !dimensionType().hasCeiling() && thunderLevel * rainLevel > 0.9f;
    }
}
//?}
