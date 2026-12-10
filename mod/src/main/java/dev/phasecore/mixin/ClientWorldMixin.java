package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.profiler.Profiler;
import net.minecraft.world.MutableWorldProperties;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;

import java.util.function.Supplier;

/**
 * The sky and its light turn by this angle, which the game does not take from {@link World#getTimeOfDay()}; both
 * have to agree, or shader packs and the sky would show different hours. The moon phase stays the server's own.
 * The weather is split the same way: the gradients are what is drawn, while whether it rains is the server's word,
 * because the trident asks that.
 */
@Mixin(ClientWorld.class)
public abstract class ClientWorldMixin extends World {
    private ClientWorldMixin(MutableWorldProperties properties, RegistryKey<World> registryRef, DynamicRegistryManager registryManager,
                             RegistryEntry<DimensionType> dimension, Supplier<Profiler> profiler, boolean isClient,
                             boolean debugWorld, long biomeAccess, int maxChainedNeighborUpdates) {
        super(properties, registryRef, registryManager, dimension, profiler, isClient, debugWorld, biomeAccess, maxChainedNeighborUpdates);
    }

    @Override
    public float getSkyAngle(float tickDelta) {
        return Features.on(Features.atmosphere) ? getDimension().getSkyAngle(getTimeOfDay()) : super.getSkyAngle(tickDelta);
    }

    @Override
    public float getRainGradient(float delta) {
        float server = super.getRainGradient(delta);
        return Features.on(Features.atmosphere) ? Features.atmosphere.rain(server) : server;
    }

    @Override
    public float getThunderGradient(float delta) {
        float server = MathHelper.lerp(delta, thunderGradientPrev, thunderGradient) * super.getRainGradient(delta);
        return Features.on(Features.atmosphere) ? Features.atmosphere.thunder(server) : server;
    }

    @Override
    public boolean isRaining() {
        return rainGradient > 0.2f;
    }

    @Override
    public boolean isThundering() {
        return getDimension().hasSkyLight() && !getDimension().hasCeiling() && thunderGradient * rainGradient > 0.9f;
    }
}
