package dev.phasecore.mixin;

import dev.phasecore.combat.CombatEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Damage and status packets for the Combat category: who hit whom, deaths and totems. The handlers move themselves to
 * the game thread first, so the end of each runs only there, once, after the game has applied the packet.
 */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
    @Shadow
    private ClientWorld world;

    @Inject(method = "onEntityDamage", at = @At("TAIL"))
    private void phasecore$damage(EntityDamageS2CPacket packet, CallbackInfo ci) {
        CombatEvents.damage(MinecraftClient.getInstance(), packet);
    }

    @Inject(method = "onEntityStatus", at = @At("TAIL"))
    private void phasecore$status(EntityStatusS2CPacket packet, CallbackInfo ci) {
        Entity entity = world == null ? null : packet.getEntity(world);
        if (entity != null) {
            CombatEvents.status(MinecraftClient.getInstance(), entity, packet.getStatus());
        }
    }
}
