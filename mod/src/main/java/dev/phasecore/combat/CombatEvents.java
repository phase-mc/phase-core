package dev.phasecore.combat;

import dev.phasecore.Features;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Vec3d;

/**
 * What happened in a fight, as the game and the server tell it: the player's own hits once the damage is real, the
 * creature hit last, wins, totems and the hits of friends. The modules of the Combat category read it from here.
 */
public final class CombatEvents {
    /** Entity statuses of the game: a creature died, a totem saved someone. */
    public static final byte DEATH = 3;
    public static final byte TOTEM = 35;
    private static final int CONFIRM_TICKS = 12;
    /** A creature that dies this long after the player's last damage counts as the player's win. */
    private static final double KILL_MS = 10_000;

    public static final FriendHits FRIEND_HITS = new FriendHits();
    public static final TotemCounter TOTEMS = new TotemCounter();

    private static LivingEntity pending;
    private static int pendingTicks;
    private static int hurtBefore;
    private static Vec3d pendingAt = Vec3d.ZERO;
    private static boolean pendingCrit;

    private static LivingEntity lastHit;
    private static int lastHitTicks;

    private static int damagedId = -1;
    private static double damagedAt = Double.NEGATIVE_INFINITY;
    private static boolean killHeard;

    private CombatEvents() {
    }

    /** The player swings at a creature; the hit counts once the damage is confirmed. */
    public static void attacked(MinecraftClient client, Entity target) {
        ClientPlayerEntity player = client.player;
        if (player == null || !(target instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        pending = living;
        pendingTicks = CONFIRM_TICKS;
        hurtBefore = living.hurtTime;
        pendingAt = client.crosshairTarget instanceof EntityHitResult hit && hit.getEntity() == target
                ? hit.getPos() : target.getBoundingBox().getCenter();
        pendingCrit = critical(player);
        lastHit = living;
        lastHitTicks = TargetRules.KEEP_AFTER_HIT;
    }

    /** The rule of the game for a critical hit, read before the swing resets the cooldown. */
    private static boolean critical(ClientPlayerEntity p) {
        return p.getAttackCooldownProgress(0.5f) > 0.9f && p.fallDistance > 0f && !p.isOnGround() && !p.isClimbing()
                && !p.isTouchingWater() && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasVehicle() && !p.isSprinting();
    }

    public static void tick(MinecraftClient client) {
        ClientWorld world = client.world;
        TOTEMS.world(world);
        if (world == null || client.player == null) {
            pending = null;
            lastHit = null;
            damagedId = -1;
            FRIEND_HITS.clear();
            return;
        }
        if (pending != null) {
            if (pending.hurtTime > hurtBefore || pending.isDead()) {
                confirm(client);
            } else if (--pendingTicks <= 0 || pending.isRemoved()) {
                pending = null;
            } else {
                hurtBefore = pending.hurtTime;
            }
        }
        if (lastHit != null && (--lastHitTicks <= 0 || lastHit.isRemoved() || lastHit.getWorld() != world)) {
            lastHit = null;
        }
        if (damagedId >= 0 && !killHeard) {
            if (Motion.millis() - damagedAt > KILL_MS) {
                damagedId = -1;
            } else if (world.getEntityById(damagedId) instanceof LivingEntity living && living.isDead()) {
                killed();
            }
        }
        if (TOTEMS.players() > 0) {
            for (PlayerEntity p : world.getPlayers()) {
                if (p.isDead()) {
                    TOTEMS.died(p.getUuid());
                }
            }
        }
    }

    private static void confirm(MinecraftClient client) {
        LivingEntity target = pending;
        pending = null;
        boolean seen = client.player != null && !target.isInvisibleTo(client.player);
        damaged(target.getId());
        if (Features.on(Features.hitParticles) && seen) {
            Features.hitParticles.hit(pendingAt, pendingCrit);
        }
        if (Features.on(Features.hitSounds)) {
            Features.hitSounds.hit(pendingCrit);
        }
    }

    private static void damaged(int id) {
        if (id != damagedId) {
            killHeard = false;
        }
        damagedId = id;
        damagedAt = Motion.millis();
    }

    private static void killed() {
        killHeard = true;
        damagedId = -1;
        if (Features.on(Features.hitSounds)) {
            Features.hitSounds.kill();
        }
    }

    /** The server says an entity took damage, and from whom. Runs on the game thread. */
    public static void damage(MinecraftClient client, EntityDamageS2CPacket packet) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null) {
            return;
        }
        int me = player.getId();
        if (packet.sourceCauseId() == me && packet.entityId() != me) {
            if (pending != null && pending.getId() == packet.entityId()) {
                confirm(client);
            } else {
                // an arrow or another shot of the player
                damaged(packet.entityId());
            }
        }
        if (Features.on(Features.friends) && Features.friends.marks.active() && Features.friends.list().size() > 0) {
            FRIEND_HITS.damaged(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId(), Motion.millis(),
                    id -> id != me && Features.friends.isFriend(world.getEntityById(id)));
        }
    }

    /** An entity status from the server: deaths and totems. Runs on the game thread. */
    public static void status(MinecraftClient client, Entity entity, byte status) {
        if (status == TOTEM && entity instanceof LivingEntity living) {
            int count = entity instanceof PlayerEntity p ? TOTEMS.pop(p.getUuid()) : 0;
            if (Features.on(Features.totem)) {
                Features.totem.popped(client, living, count);
            }
        } else if (status == DEATH && entity instanceof LivingEntity) {
            if (entity instanceof PlayerEntity p) {
                TOTEMS.died(p.getUuid());
            }
            if (entity.getId() == damagedId && !killHeard) {
                killed();
            }
        }
    }

    /** The creature hit last while it is fresh, or null. */
    public static LivingEntity lastHit() {
        return lastHit;
    }

    /** Whether the creature is the target the player fights now: under the crosshair or hit a moment ago. */
    public static boolean isTarget(MinecraftClient client, Entity entity) {
        return entity != null && (entity == lastHit || entity == client.targetedEntity);
    }

    /** Totems this player used since their last death in this world; 0 for others. */
    public static int totems(Entity entity) {
        return entity instanceof PlayerEntity p ? TOTEMS.count(p.getUuid()) : 0;
    }

    /** The kind of creature for colours and filters. */
    public static TargetRules.Kind kind(Entity entity) {
        if (entity instanceof PlayerEntity) {
            return TargetRules.Kind.PLAYER;
        }
        if (entity instanceof Monster) {
            return TargetRules.Kind.HOSTILE;
        }
        if (entity instanceof LivingEntity && !(entity instanceof ArmorStandEntity)) {
            return TargetRules.Kind.PASSIVE;
        }
        return TargetRules.Kind.OTHER;
    }
}
