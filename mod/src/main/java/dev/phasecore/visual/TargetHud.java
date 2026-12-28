package dev.phasecore.visual;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.phasecore.Features;
import dev.phasecore.combat.CombatEvents;
import dev.phasecore.combat.ShadowPass;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.compat.WorldDraw;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.joml.Quaternionf;

/**
 * A card about the creature under the crosshair or just hit: name, health the server sends and armour. Only what
 * the player sees right now: no walls, no invisible targets, eight blocks at most.
 */
public final class TargetHud extends HudModule {
    private static final int KEEP_AFTER_HIT = 60;
    private static final int KEEP_AFTER_AIM = 12;
    private static final double MAX_DISTANCE_SQ = 64;
    private static final float MIN_TEXT = 58f;
    private static final float MAX_TEXT = 112f;
    public static final float H = 31f;
    /** Size of the health and armour line. */
    private static final float INFO = 0.8f;
    /** Widest card: the head, the longest name and the dial. */
    public static final float MAX_W = 5 + 21 + 5 + MAX_TEXT + 7 + 20 + 6;
    /**
     * Default offsets from the centre: the right edge of the widest card 14 px left of the crosshair, low enough to
     * clear two effects on a 720p screen and still above the armour row.
     */
    public static final int DEFAULT_OX = -Math.round(MAX_W / 2f) - 14;
    public static final int DEFAULT_OY = 52;

    private final ChoiceSetting when = add(new ChoiceSetting("target_when", "aim", "aim", "hit"));
    private final BoolSetting armor = add(new BoolSetting("target_armor", true));
    /** The server rules know this setting as {@code target_hud.ring}. */
    private final BoolSetting ring = add(new BoolSetting("ring", false));

    private final Quaternionf turn = new Quaternionf();
    private LivingEntity target;
    private int keep;
    private int nameAge;
    private boolean present;
    private String name = "";
    private boolean ownFace = true;
    private String info = "";
    private ResourceLocation skin;
    private int shownHealth = -1;
    private int shownMax = -1;
    private int shownArmor = -1;
    private int shownTotems = -1;
    private boolean friend;
    private int epoch = -1;
    private final Anim health = Anim.move(1f, 260f);
    private final Anim flash = Anim.hud(0f, 420f);
    private final Anim shown = Anim.fade(0f, 160f);

    public TargetHud() {
        super(ModuleIds.TARGET_HUD, ModuleCategory.COMBAT, false);
        addStyle();
        hud(new Element());
    }

    public static void register() {
        WorldDraw.afterEntities(context -> {
            if (Features.on(Features.targetHud) && !ShadowPass.active()) {
                Features.targetHud.world(context);
            }
        });
    }

    @Override
    protected void onDisable() {
        forget();
    }

    private void forget() {
        target = null;
        present = false;
        skin = null;
        shown.snap(0f);
    }

    public void attacked(Entity entity) {
        if (isActive() && entity instanceof LivingEntity living) {
            take(living, KEEP_AFTER_HIT);
        }
    }

    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (!isActive() || player == null) {
            if (target != null) {
                forget();
            }
            return;
        }
        if (when.is("aim") && client.crosshairPickEntity instanceof LivingEntity living && allowed(player, living)) {
            take(living, KEEP_AFTER_AIM);
        }
        if (target == null) {
            return;
        }
        present = keep > 0 && allowed(player, target);
        if (present) {
            keep--;
            refresh(player);
        } else if (!shown.running() && shown.get() <= 0.01f) {
            forget();
        }
    }

    private void take(LivingEntity living, int ticks) {
        if (living instanceof ArmorStand || Features.on(Features.friends) && Features.friends.skipped(living)) {
            return;
        }
        if (target != living) {
            target = living;
            keep = 0;
            nameAge = 0;
            shownHealth = -1;
            skin = living instanceof AbstractClientPlayer p ? GameCompat.skin(p) : null;
            health.snap(fraction(living));
            flash.snap(0f);
        }
        keep = Math.max(keep, ticks);
    }

    private static boolean allowed(LocalPlayer player, LivingEntity living) {
        return living != player && !living.isRemoved() && living.level() == player.level()
                && mayShow(player.distanceToSqr(living), living.isInvisibleTo(player), living.isSpectator())
                && player.hasLineOfSight(living);
    }

    static boolean mayShow(double distanceSq, boolean invisible, boolean spectator) {
        return distanceSq <= MAX_DISTANCE_SQ && !invisible && !spectator;
    }

    private static float fraction(LivingEntity e) {
        return e.getMaxHealth() <= 0f ? 0f : Math.clamp(e.getHealth() / e.getMaxHealth(), 0f, 1f);
    }

    private void refresh(LocalPlayer player) {
        if (nameAge-- <= 0 || epoch != Txt.epoch()) {
            nameAge = 20;
            // a mob gets here only after it was under the crosshair, where the game itself shows its name
            name = nameHidden(target.getTeam(), player.getTeam())
                    ? target.getType().getDescription().getString() : target.getName().getString();
            ownFace = ownFace(name);
        }
        int hp = halves(target.getHealth() + target.getAbsorptionAmount());
        int max = halves(target.getMaxHealth());
        int points = armor.on() ? target.getArmorValue() : 0;
        int totems = Features.on(Features.totem) && Features.totem.counts() ? CombatEvents.totems(target) : 0;
        friend = Features.on(Features.friends) && Features.friends.isFriend(target);
        if (shownHealth > hp) {
            flash.snap(1f);
            flash.set(0f);
        }
        health.set(fraction(target));
        if (hp != shownHealth || max != shownMax || points != shownArmor || totems != shownTotems || epoch != Txt.epoch()) {
            shownHealth = hp;
            shownMax = max;
            shownArmor = points;
            shownTotems = totems;
            epoch = Txt.epoch();
            info = number(hp) + " / " + number(max) + (points > 0 ? " · " + Txt.tr("phase-core.target.armor", points) : "")
                    + (totems > 0 ? " · " + Txt.tr("phase-core.target.totems", totems) : "");
        }
    }

    /** Health in half points, rounded up so that a living target never shows zero. */
    static int halves(float value) {
        return value <= 0f ? 0 : (int) Math.ceil(value * 2f - 1e-3f);
    }

    static String number(int halves) {
        return (halves & 1) == 0 ? Integer.toString(halves / 2) : halves / 2 + ".5";
    }

    /** The server may hide names with team rules; the card follows them. */
    static boolean nameHidden(Team theirs, Team mine) {
        if (theirs == null) {
            return false;
        }
        return switch (theirs.getNameTagVisibility()) {
            case ALWAYS -> false;
            case NEVER -> true;
            case HIDE_FOR_OTHER_TEAMS -> mine != null && !theirs.isAlliedTo(mine);
            case HIDE_FOR_OWN_TEAM -> mine != null && theirs.isAlliedTo(mine);
        };
    }

    /** Letters the interface font surely has; anything else is drawn with the game's own font. */
    static boolean ownFace(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x20 || c > 0x7E && c < 0xA1 || c > 0x17F && c < 0x400 || c > 0x45F) {
                return false;
            }
        }
        return true;
    }

    private void world(WorldDraw.Frame context) {
        if (!ring.active() || target == null || !present || !target.isAlive()
               ) {
            return;
        }
        float delta = context.delta();
        Vec3 camera = GameCompat.position(context.camera());
        PoseStack m = context.matrices();
        m.pushPose();
        m.translate(Mth.lerp(delta, target.xOld, target.getX()) - camera.x,
                Mth.lerp(delta, target.yOld, target.getY()) - camera.y + 0.02,
                Mth.lerp(delta, target.zOld, target.getZ()) - camera.z);
        m.mulPose(turn.rotationX(Mth.HALF_PI));
        if (!Motion.reduced()) {
            m.mulPose(turn.rotationZ(Motion.seconds() * 40f % 360f * Mth.DEG_TO_RAD));
        }
        float r = target.getBbWidth() * 0.5f + 0.28f;
        int c = Colors.lerp(Colors.withAlpha(style.accent(), 0.75f), Colors.withAlpha(Colors.DANGER, 0.9f), flash.get());
        WorldLayers.ring(context.consumers().getBuffer(WorldLayers.QUADS), m.last(), r, 0.05f, true, c);
        m.popPose();
        context.consumers().endBatch(WorldLayers.QUADS);
    }

    private final class Element extends HudElement {
        private float textW = MIN_TEXT;
        private String fitted = "";
        private String fittedFrom;
        private float fittedAt;

        /**
         * Below the crosshair and left of it, so the hand and the held sword never cover the card; its right edge stays
         * left of the cooldowns under the crosshair even for the widest card.
         */
        Element() {
            super(ModuleIds.TARGET_HUD, TargetHud.this, TargetHud.this.style, new HudPosition(0.5f, 0.5f, DEFAULT_OX, DEFAULT_OY));
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return shown.get() > 0.01f;
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            if (preview && target == null) {
                sample(client);
            } else if (!preview) {
                shown.set(present);
            }
            float nameW = ownFace ? Txt.measureBold(name, 1f) : Txt.font().width(name);
            textW = Math.clamp(Math.max(nameW, Txt.measureMono(info, INFO, Weight.MEDIUM)), MIN_TEXT, MAX_TEXT);
        }

        /** The editor shows the player's own card. */
        private void sample(Minecraft client) {
            name = client.getUser().getName();
            ownFace = ownFace(name);
            info = "17.5 / 20" + (armor.on() ? " · " + Txt.tr("phase-core.target.armor", 15) : "");
            skin = client.player == null ? null : GameCompat.skin(client.player);
            health.snap(0.875f);
            shownHealth = -1;
        }

        private boolean head() {
            return skin != null;
        }

        @Override
        public float width() {
            return (head() ? 5 + 21 : 2) + 5 + textW + 7 + 20 + 6;
        }

        @Override
        public float height() {
            return H;
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            g.pushAlpha(preview ? 1f : shown.get());
            float w = width();
            style.card(g, w, H);
            float hurt = flash.get();
            float x = 7;
            if (head()) {
                g.texture(skin, 5, 5, 21, 21, 8, 8, 8, 8, 64, 64);
                g.texture(skin, 5, 5, 21, 21, 40, 8, 8, 8, 64, 64);
                if (hurt > 0.01f) {
                    g.rect(5, 5, 21, 21, Colors.withAlpha(Colors.DANGER, 0.45f * hurt));
                }
                x = 31;
            }
            boolean sh = style.textShadow();
            if (ownFace) {
                if (!name.equals(fittedFrom) || fittedAt != g.pxPerUnit()) {
                    fittedFrom = name;
                    fittedAt = g.pxPerUnit();
                    fitted = Txt.fit(g, name, 1f, textW + 1f, Weight.SEMIBOLD);
                }
                Txt.drawBold(g, fitted, x, 7f, 1f, Colors.BONE, sh);
            } else {
                g.beforeOther();
                g.ctx().drawString(Txt.font(), name, (int) x, 7, g.tint(Colors.BONE), sh);
                g.flush();
            }
            Txt.mono(g, info, x, 18.5f, INFO, Colors.DUST, Weight.MEDIUM, sh);
            float f = health.get();
            int c = f > 0.5f ? (friend && !preview ? Features.friends.color() : style.accent()) : f > 0.25f ? Colors.WARN : Colors.DANGER;
            MoonDial.draw(g, w - 16, H / 2f, 9.5f, f, Colors.lerp(c, Colors.BONE, hurt * 0.7f));
            g.popAlpha();
        }
    }
}
