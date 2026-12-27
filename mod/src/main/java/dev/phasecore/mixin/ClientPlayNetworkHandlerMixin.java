package dev.phasecore.mixin;

import dev.phasecore.combat.CombatEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Damage and status packets for the Combat category: who hit whom, deaths and totems. The handlers move themselves to
 * the game thread first, so the end of each runs only there, once, after the game has applied the packet.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPlayNetworkHandlerMixin {
    @Shadow
    private ClientLevel level;

    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void phasecore$damage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        CombatEvents.damage(Minecraft.getInstance(), packet);
    }

    @Inject(method = "handleEntityEvent", at = @At("TAIL"))
    private void phasecore$status(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        Entity entity = level == null ? null : packet.getEntity(level);
        if (entity != null) {
            CombatEvents.status(Minecraft.getInstance(), entity, packet.getEventId());
        }
    }
}
