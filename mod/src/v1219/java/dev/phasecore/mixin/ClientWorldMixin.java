package dev.phasecore.mixin;

import dev.phasecore.Features;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * The weather of the sky: the gradients are what is drawn, while whether it rains is the server's word, because the
 * trident asks that. The hour of the sky follows {@link Level#getDayTime()} by itself since 1.21.11; before it the sky
 * turns by an angle of its own, and both have to agree, or shader packs and the sky would show different hours.
 */
@Mixin(ClientLevel.class)
public abstract class ClientWorldMixin extends Level {
    private ClientWorldMixin(WritableLevelData properties, ResourceKey<Level> registryRef, RegistryAccess registryManager,
                             Holder<DimensionType> dimension, boolean isClient, boolean debugWorld, long biomeAccess,
                             int maxChainedNeighborUpdates) {
        super(properties, registryRef, registryManager, dimension, isClient, debugWorld, biomeAccess, maxChainedNeighborUpdates);
    }

    //? if <1.21.11 {
    /*@Override
    public float getTimeOfDay(float tickDelta) {
        return Features.on(Features.atmosphere) ? dimensionType().timeOfDay(getDayTime()) : super.getTimeOfDay(tickDelta);
    }
    *///?}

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

    @Unique
    private boolean phasecore$weatherHere() {
        //? if >=1.21.11 {
        /*return canHaveWeather();
        *///?} else
        return dimensionType().hasSkyLight() && !dimensionType().hasCeiling();
    }

    @Override
    public boolean isRaining() {
        return phasecore$weatherHere() && rainLevel > 0.2f;
    }

    @Override
    public boolean isThundering() {
        return phasecore$weatherHere() && thunderLevel * rainLevel > 0.9f;
    }
}
