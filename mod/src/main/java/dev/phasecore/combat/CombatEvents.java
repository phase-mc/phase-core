package dev.phasecore.combat;

import dev.phasecore.Features;
import dev.phasecore.ui.core.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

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
    public static final HitStreak STREAK = new HitStreak();

    private static LivingEntity pending;
    private static int pendingTicks;
    private static int hurtBefore;
    private static Vec3 pendingAt = Vec3.ZERO;
    private static boolean pendingCrit;
    private static double pendingReach;
    private static ClientLevel streakWorld;

    private static LivingEntity lastHit;
    private static int lastHitTicks;

    private static int damagedId = -1;
    private static double damagedAt = Double.NEGATIVE_INFINITY;
    private static boolean killHeard;

    private CombatEvents() {
    }

    /** The player swings at a creature; the hit counts once the damage is confirmed. */
    public static void attacked(Minecraft client, Entity target) {
        LocalPlayer player = client.player;
        if (player == null || !(target instanceof LivingEntity living) || !living.isAlive()) {
            return;
        }
        pending = living;
        pendingTicks = CONFIRM_TICKS;
        hurtBefore = living.hurtTime;
        pendingAt = client.hitResult instanceof EntityHitResult hit && hit.getEntity() == target
                ? hit.getLocation() : target.getBoundingBox().getCenter();
        pendingReach = client.hitResult instanceof EntityHitResult hit && hit.getEntity() == target
                ? player.getEyePosition().distanceTo(pendingAt) : -1;
        pendingCrit = critical(player);
        lastHit = living;
        lastHitTicks = TargetRules.KEEP_AFTER_HIT;
    }

    /** The rule of the game for a critical hit, read before the swing resets the cooldown. */
    private static boolean critical(LocalPlayer p) {
        return p.getAttackStrengthScale(0.5f) > 0.9f && p.fallDistance > 0f && !p.onGround() && !p.onClimbable()
                && !p.isInWater() && !p.hasEffect(MobEffects.BLINDNESS) && !p.isPassenger() && !p.isSprinting();
    }

    public static void tick(Minecraft client) {
        ClientLevel world = client.level;
        TOTEMS.world(world);
        if (world != streakWorld) {
            streakWorld = world;
            STREAK.clear();
        }
        if (world == null || client.player == null) {
            pending = null;
            lastHit = null;
            damagedId = -1;
            FRIEND_HITS.clear();
            return;
        }
        if (pending != null) {
            if (pending.hurtTime > hurtBefore || pending.isDeadOrDying()) {
                confirm(client);
            } else if (--pendingTicks <= 0 || pending.isRemoved()) {
                pending = null;
            } else {
                hurtBefore = pending.hurtTime;
            }
        }
        if (lastHit != null && (--lastHitTicks <= 0 || lastHit.isRemoved() || lastHit.level() != world)) {
            lastHit = null;
        }
        if (damagedId >= 0 && !killHeard) {
            if (Motion.millis() - damagedAt > KILL_MS) {
                damagedId = -1;
            } else if (world.getEntity(damagedId) instanceof LivingEntity living && living.isDeadOrDying()) {
                killed();
            }
        }
        if (TOTEMS.players() > 0) {
            for (Player p : world.players()) {
                if (p.isDeadOrDying()) {
                    TOTEMS.died(p.getUUID());
                }
            }
        }
    }

    private static void confirm(Minecraft client) {
        LivingEntity target = pending;
        pending = null;
        boolean seen = client.player != null && !target.isInvisibleTo(client.player);
        damaged(target.getId());
        STREAK.hit(pendingReach, Motion.millis());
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
    public static void damage(Minecraft client, ClientboundDamageEventPacket packet) {
        LocalPlayer player = client.player;
        ClientLevel world = client.level;
        if (player == null || world == null) {
            return;
        }
        int me = player.getId();
        // falls and fire do not end a row, someone's hit does
        if (packet.entityId() == me && packet.sourceCauseId() >= 0 && packet.sourceCauseId() != me) {
            STREAK.taken();
        }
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
                    id -> id != me && Features.friends.isFriend(world.getEntity(id)));
        }
    }

    /** An entity status from the server: deaths and totems. Runs on the game thread. */
    public static void status(Minecraft client, Entity entity, byte status) {
        if (status == TOTEM && entity instanceof LivingEntity living) {
            int count = entity instanceof Player p ? TOTEMS.pop(p.getUUID()) : 0;
            if (Features.on(Features.totem)) {
                Features.totem.popped(client, living, count);
            }
        } else if (status == DEATH && entity instanceof LivingEntity) {
            if (entity instanceof Player p) {
                TOTEMS.died(p.getUUID());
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
    public static boolean isTarget(Minecraft client, Entity entity) {
        return entity != null && (entity == lastHit || entity == client.crosshairPickEntity);
    }

    /** Totems this player used since their last death in this world; 0 for others. */
    public static int totems(Entity entity) {
        return entity instanceof Player p ? TOTEMS.count(p.getUUID()) : 0;
    }

    /** The kind of creature for colours and filters. */
    public static TargetRules.Kind kind(Entity entity) {
        if (entity instanceof Player) {
            return TargetRules.Kind.PLAYER;
        }
        if (entity instanceof Enemy) {
            return TargetRules.Kind.HOSTILE;
        }
        if (entity instanceof LivingEntity && !(entity instanceof ArmorStand)) {
            return TargetRules.Kind.PASSIVE;
        }
        return TargetRules.Kind.OTHER;
    }
}
