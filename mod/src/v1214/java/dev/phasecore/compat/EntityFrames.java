package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.Features;
import dev.phasecore.module.impl.HitboxModule;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.visual.WorldLayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
*///?} else
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Frames of the Hitboxes module. This Minecraft draws its own frames (F3+B) apart from the entities and with a line of one
 * width, so the module draws the same set itself: the box, the seat, the parts of the dragon, the eyes and the look.
 */
public final class EntityFrames {
    private static final int EYES = 0xFFFF0000;
    private static final int SEAT = 0xFFFFFF00;
    private static final int PART = 0xFF40FF00;
    private static final float LOOK_LENGTH = 2f;

    private EntityFrames() {
    }

    public static void register() {
        WorldDraw.afterEntities(EntityFrames::draw);
    }

    private static void draw(WorldDraw.Frame frame) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (!Features.on(Features.hitboxes) || client.level == null || player == null || client.showOnlyReducedInfo()) {
            return;
        }
        HitboxModule hitboxes = Features.hitboxes;
        Vec3 eye = GameCompat.position(frame.camera());
        boolean firstPerson = client.options.getCameraType().isFirstPerson();
        float pixels = hitboxes.width() * Math.max(1f, client.getWindow().getHeight() / 1080f);
        PoseStack m = frame.matrices();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity.isInvisible() || firstPerson && entity == client.getCameraEntity() || !hitboxes.shows(entity)
                    || !entity.shouldRender(eye.x, eye.y, eye.z)) {
                continue;
            }
            Vec3 at = entity.getPosition(frame.delta());
            m.pushPose();
            m.translate(at.x - eye.x, at.y - eye.y, at.z - eye.z);
            frame(frame, m, entity, at, hitboxes, pixels);
            m.popPose();
        }
    }

    /** One entity; the stack stands at its feet. */
    private static void frame(WorldDraw.Frame frame, PoseStack m, Entity entity, Vec3 at, HitboxModule hitboxes, float pixels) {
        AABB box = entity.getBoundingBox().move(entity.position().reverse());
        VertexConsumer lines = frame.consumers().getBuffer(WorldLayers.lines(pixels));
        PoseStack.Pose e = m.last();
        box(lines, e, box, pixels, hitboxes.color(entity) | 0xFF000000);
        if (entity instanceof EnderDragon dragon) {
            for (EnderDragonPart part : dragon.getSubEntities()) {
                box(lines, e, part.getBoundingBox().move(part.position().reverse()).move(part.getPosition(frame.delta()).subtract(at)),
                        pixels, PART);
            }
        }
        Entity vehicle = entity.getVehicle();
        if (vehicle != null) {
            float half = Math.min(vehicle.getBbWidth(), entity.getBbWidth()) / 2f;
            Vec3 seat = vehicle.getPassengerRidingPosition(entity).subtract(entity.position());
            box(lines, e, new AABB(seat.x - half, seat.y, seat.z - half, seat.x + half, seat.y + 0.0625, seat.z + half), pixels, SEAT);
        }
        float eyes = entity.getEyeHeight();
        if (entity instanceof LivingEntity && hitboxes.eyes.on()) {
            box(lines, e, new AABB(box.minX, eyes - 0.01, box.minZ, box.maxX, eyes + 0.01, box.maxZ), pixels, EYES);
        }
        if (hitboxes.look.on()) {
            Vec3 look = entity.getViewVector(frame.delta());
            float dx = (float) look.x;
            float dy = (float) look.y;
            float dz = (float) look.z;
            LayerTypes.lineVertex(lines, e, 0f, eyes, 0f, dx, dy, dz, pixels, Colors.ICE);
            LayerTypes.lineVertex(lines, e, dx * LOOK_LENGTH, eyes + dy * LOOK_LENGTH, dz * LOOK_LENGTH, dx, dy, dz, pixels, Colors.ICE);
        }
        if (hitboxes.fill.on()) {
            WorldLayers.fillBox(frame.consumers(), m, box, Colors.withAlpha(hitboxes.color(entity), hitboxes.fillOpacity()));
        }
    }

    private static void box(VertexConsumer v, PoseStack.Pose e, AABB b, float pixels, int color) {
        float x0 = (float) b.minX;
        float y0 = (float) b.minY;
        float z0 = (float) b.minZ;
        float x1 = (float) b.maxX;
        float y1 = (float) b.maxY;
        float z1 = (float) b.maxZ;
        for (int i = 0; i < 4; i++) {
            float x = (i & 1) == 0 ? x0 : x1;
            float y = (i & 1) == 0 ? y0 : y1;
            float z = (i & 2) == 0 ? z0 : z1;
            float yx = (i & 2) == 0 ? y0 : y1;
            edge(v, e, x0, yx, i % 2 == 0 ? z0 : z1, x1 - x0, 0f, 0f, pixels, color);
            edge(v, e, x, y0, z, 0f, y1 - y0, 0f, pixels, color);
            edge(v, e, (i & 2) == 0 ? x0 : x1, y, z0, 0f, 0f, z1 - z0, pixels, color);
        }
    }

    /** An edge along one axis; the lengths along the other two are zero. */
    private static void edge(VertexConsumer v, PoseStack.Pose e, float x, float y, float z, float lx, float ly, float lz, float pixels,
                             int color) {
        float nx = lx > 0f ? 1f : 0f;
        float ny = ly > 0f ? 1f : 0f;
        float nz = lz > 0f ? 1f : 0f;
        LayerTypes.lineVertex(v, e, x, y, z, nx, ny, nz, pixels, color);
        LayerTypes.lineVertex(v, e, x + lx, y + ly, z + lz, nx, ny, nz, pixels, color);
    }
}
