package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.hud.HudToast;
import dev.phasecore.hud.IslandTiming;
import dev.phasecore.hud.Notices;
import dev.phasecore.mixin.BossBarHudAccessor;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.impl.ScreenshotsModule;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ChoiceSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.core.Anim;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.Easing;
import dev.phasecore.ui.core.Motion;
import dev.phasecore.ui.render.FontTiers.Family;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Icons;
import dev.phasecore.ui.render.Icons.Icon;
import dev.phasecore.ui.render.MoonPhase;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The Island: one pill at the top centre for the moments that matter (a totem, a win, a screenshot) and every short
 * notice of the client. An event grows the pill out of its resting size (a small moon with the time, or nothing),
 * tells one thing for about 2.5 s and folds back. Everything it says comes from what the player already sees.
 * Friends joining through Phase LAN are not shown: the desktop app does not tell the game about them.
 */
public final class PhaseIsland extends HudModule {
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
    private static final int CHECK_TICKS = 10;
    private static final int ENDING_TICKS = 20 * 10;
    /** A creature that dies this long after the player's last hit counts as the player's win. */
    private static final int KILL_TICKS = 20 * 5;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ChoiceSetting idle = add(new ChoiceSetting("island_idle", "off", "off", "clock", "world"));
    private final BoolSetting totem = add(new BoolSetting("island_totem", true));
    private final BoolSetting kills = add(new BoolSetting("island_kills", true));
    private final BoolSetting shots = add(new BoolSetting("island_shots", true));
    private final BoolSetting durability = add(new BoolSetting("island_durability", true));
    private final BoolSetting effects = add(new BoolSetting("island_effects", true));

    private final boolean[] worn = new boolean[WORN.length];
    private final Set<Holder<MobEffect>> lasting = new HashSet<>();
    private int ticks;
    private LivingEntity lastHit;
    private int hitAge;
    private int streak;
    private ClientPacketListener session;

    public PhaseIsland() {
        super(ModuleIds.PHASE_ISLAND, ModuleCategory.INTERFACE, true);
        addStyle();
        hud(new Capsule());
    }

    @Override
    protected void onDisable() {
        lasting.clear();
        lastHit = null;
        streak = 0;
    }

    public void tick(Minecraft client) {
        if (!isActive() || client.player == null) {
            lastHit = null;
            return;
        }
        if (session != client.getConnection()) {
            session = client.getConnection();
            streak = 0;
            lastHit = null;
        }
        if (!client.player.isAlive()) {
            streak = 0;
        }
        checkWin(client.player);
        if (++ticks % CHECK_TICKS != 0) {
            return;
        }
        if (durability.on()) {
            checkWear(client.player);
        }
        if (effects.on()) {
            checkEffects(client.player);
        }
    }

    // ---- events ---------------------------------------------------------------------------------

    /** The player hit a creature; if it dies soon, that is a win. */
    public void attacked(Entity entity) {
        if (isActive() && kills.on() && entity instanceof LivingEntity living && !(living instanceof ArmorStand)) {
            lastHit = living;
            hitAge = 0;
        }
    }

    private void checkWin(LocalPlayer player) {
        if (lastHit == null) {
            return;
        }
        if (!kills.on() || ++hitAge > KILL_TICKS || lastHit.level() != player.level()) {
            lastHit = null;
            return;
        }
        if (lastHit.isDeadOrDying()) {
            streak++;
            String name = TargetHud.nameHidden(lastHit.getTeam(), player.getTeam())
                    ? lastHit.getType().getDescription().getString() : lastHit.getName().getString();
            Notices.show(Notices.Kind.KILL, Txt.tr("phase-core.island.kill", name),
                    streak >= 2 ? Txt.tr("phase-core.island.streak", streak) : "", IslandTiming.EVENT_MS);
            lastHit = null;
        } else if (lastHit.isRemoved()) {
            lastHit = null;
        }
    }

    /** The totem saved the player (entity status 35 on the player); called when the game would show its animation. */
    public void totemUsed() {
        if (!isActive() || !totem.on()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        // the status comes before the inventory update, so the used totem is still counted here
        int left = player == null ? 0 : Math.max(0, totems(player.getInventory()) - 1);
        Notices.show(Notices.Kind.TOTEM, Txt.tr("phase-core.island.totem"),
                left > 0 ? Txt.tr("phase-core.island.totem.left", left) : Txt.tr("phase-core.island.totem.last"), IslandTiming.EVENT_MS);
    }

    private static int totems(Inventory inventory) {
        int n = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(Items.TOTEM_OF_UNDYING)) {
                n += stack.getCount();
            }
        }
        return n;
    }

    /** A screenshot was written: the event with the date and time of the shot. */
    public void screenshot(String title) {
        if (isActive() && shots.on()) {
            Notices.show(Notices.Kind.SHOT, title, LocalDateTime.now().format(STAMP), IslandTiming.EVENT_MS);
        } else {
            Notices.show(Notices.Kind.INFO, title, 2200);
        }
    }

    /** Wraps the game's own screenshot message while the Screenshots module is off: the chat line stays. */
    public Consumer<Component> watch(Consumer<Component> receiver) {
        return message -> {
            receiver.accept(message);
            if (ScreenshotsModule.file(message) != null) {
                Minecraft client = Minecraft.getInstance();
                client.execute(() -> {
                    if (isActive() && shots.on()) {
                        screenshot(Txt.tr("phase-core.island.shot"));
                    }
                });
            }
        };
    }

    private void checkWear(LocalPlayer player) {
        for (int i = 0; i < WORN.length; i++) {
            ItemStack stack = player.getItemBySlot(WORN[i]);
            boolean low = stack.isDamageableItem() && (stack.getMaxDamage() - stack.getDamageValue()) * 10 <= stack.getMaxDamage();
            if (low && !worn[i]) {
                Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.island.wear", stack.getHoverName().getString(),
                        stack.getMaxDamage() - stack.getDamageValue()), 2600);
            }
            worn[i] = low;
        }
    }

    private void checkEffects(LocalPlayer player) {
        if (!lasting.isEmpty()) {
            for (Iterator<Holder<MobEffect>> it = lasting.iterator(); it.hasNext(); ) {
                if (!player.hasEffect(it.next())) {
                    it.remove();
                }
            }
        }
        for (MobEffectInstance e : player.getActiveEffects()) {
            if (e.isInfiniteDuration() || !e.showIcon() || !e.getEffect().value().isBeneficial()) {
                continue;
            }
            if (e.getDuration() > ENDING_TICKS) {
                lasting.add(e.getEffect());
            } else if (lasting.remove(e.getEffect())) {
                // only effects that lasted longer than the warning itself are worth one
                Notices.show(Notices.Kind.INFO, Txt.tr("phase-core.island.effect", e.getEffect().value().getDisplayName().getString()), 2400);
            }
        }
    }

    // ---- the pill -------------------------------------------------------------------------------

    private final class Capsule extends HudElement {
        /** The box the pill lives in; it may grow past it for long notices. */
        private static final float BOX = 170f;
        private static final float H = 17f;
        /** Size of the meta line next to the title. */
        private static final float META = 0.85f;
        /** Coloured disc of an event's glyph. */
        private static final float DISC = 5.6f;

        private final Anim below = Anim.hud(0f, 320f);
        private final Anim hidden = Anim.hud(0f, 160f);
        private int serial = -1;
        private String text = "";
        private String meta = "";
        private Notices.Kind kind = Notices.Kind.INFO;
        private float textW;
        private float metaW;
        private float fullW;
        /** How far the pill is open for the notice now, 0..1. */
        private float open;
        private boolean notice;
        private int idleKey = -1;
        private String idleText = "";
        private float idleW;
        private int moonPhase;

        Capsule() {
            super(ModuleIds.PHASE_ISLAND, PhaseIsland.this, PhaseIsland.this.style, new HudPosition(0.5f, 0f, 0, 4));
        }

        @Override
        protected boolean hasContent(Minecraft client) {
            return notice && open > 0.001f || resting();
        }

        private boolean resting() {
            return !idle.is("off");
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            boolean has = Notices.update();
            if (has && Notices.serial() != serial) {
                serial = Notices.serial();
                text = Notices.text();
                meta = Notices.meta();
                kind = Notices.kind();
            }
            if (preview && !has) {
                // the editor shows a sample in the current language
                text = Txt.tr("phase-core.hud.phase_island");
                meta = "";
                kind = Notices.Kind.INFO;
                serial = -1;
            }
            notice = has || preview;
            // widths come from the text cache and follow the HUD scale of this frame
            textW = Txt.measureBold(text, 1f);
            metaW = meta.isEmpty() ? 0f : Txt.measureMono(meta, META, Weight.MEDIUM);
            fullW = lead() + textW + (metaW > 0f ? 6f + metaW : 0f) + 9f;
            if (!has) {
                open = preview ? 1f : 0f;
            } else if (Motion.reduced()) {
                open = Notices.elapsed() < Notices.duration() ? 1f : 0f;
            } else {
                open = IslandTiming.expansion(Notices.elapsed(), Notices.duration());
            }
            if (resting()) {
                updateIdle(client);
            }
            int bars = position().ay == 0f && Math.abs(position().ax - 0.5f) < 0.01f
                    ? ((BossBarHudAccessor) client.gui.getBossOverlay()).phasecore$bars().size() : 0;
            below.set(preview || bars == 0 ? 0f : Math.min(bars * 19f + 2f, client.getWindow().getGuiScaledHeight() / 3f));
            hidden.set(!preview && client.options.keyPlayerList.isDown());
        }

        /** Space before the title: the coloured disc of an event, or the small glyph of a plain notice. */
        private float lead() {
            return event() ? 6f + DISC * 2f + 5f : 18f;
        }

        private boolean event() {
            return kind == Notices.Kind.TOTEM || kind == Notices.Kind.KILL || kind == Notices.Kind.SHOT;
        }

        private void updateIdle(Minecraft client) {
            boolean world = idle.is("world") && client.level != null;
            int key;
            if (world) {
                // the server's own time, also while the atmosphere shows another one
                long server = client.level.getLevelData().getDayTime();
                int t = (int) Math.floorMod(server, 24000L);
                key = t * 60 / 1000 | 1 << 20;
                moonPhase = GameCompat.moonPhase(client.level, server);
                if (key != idleKey) {
                    idleText = FloatSetting.timeOfDay(t);
                }
            } else {
                // a new clock object once per second is cheap, once per frame is not
                long second = System.currentTimeMillis() / 1000L;
                key = (int) (second % (1 << 20));
                if (key != idleKey) {
                    LocalTime now = LocalTime.now();
                    idleText = two(now.getHour()) + ":" + two(now.getMinute());
                }
            }
            idleKey = key;
            idleW = Txt.measureMono(idleText, META, Weight.MEDIUM);
        }

        private static String two(int n) {
            return n < 10 ? "0" + n : Integer.toString(n);
        }

        @Override
        public float width() {
            return BOX;
        }

        @Override
        public float height() {
            return H;
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            boolean rest = resting();
            float e = notice ? open : 0f;
            float restW = rest ? idleW + 24f : H;
            // without a resting pill the event grows out of nothing and fades in on the way
            float shown = (rest ? 1f : Easing.clamp01(e / 0.35f)) * (1f - hidden.get());
            if (shown <= 0.01f) {
                return;
            }
            float w = IslandTiming.width(restW, fullW, e);
            float x = (BOX - w) * position().ax;
            float y = below.get() / scaleValue() - (rest ? 0f : (1f - Easing.clamp01(e / 0.35f)) * 5f);
            g.pushAlpha(shown);
            if (style.background.on()) {
                float k = Math.min(1f, style.opacity.value() / 0.8f);
                g.round(x, y, w, H, H / 2f, Colors.withAlpha(Colors.NIGHT, 0.86f * k));
                g.stroke(x, y, w, H, H / 2f, g.px(), Colors.withAlpha(Colors.BONE, 0.08f * k));
            }
            float cy = y + H / 2f;
            boolean sh = style.textShadow();
            float c = IslandTiming.content(e);
            if (c > 0.01f) {
                g.pushAlpha(c);
                lead(g, x, cy);
                float tx = x + lead();
                Txt.drawBold(g, text, tx, cy - Txt.height(g, 1f) / 2f, 1f, Colors.BONE, sh);
                if (metaW > 0f) {
                    Txt.mono(g, meta, tx + textW + 6f, cy - Txt.height(g, META, Family.MONO) / 2f, META, Colors.DUST,
                            Weight.MEDIUM, sh);
                }
                g.popAlpha();
            }
            float idleAlpha = rest ? Easing.clamp01(1f - e / 0.4f) : 0f;
            if (idleAlpha > 0.01f) {
                g.pushAlpha(idleAlpha);
                moon(g, x + 10f, cy);
                Txt.mono(g, idleText, x + 18f, cy - Txt.height(g, META, Family.MONO) / 2f, META, Colors.BONE, Weight.MEDIUM, sh);
                g.popAlpha();
            }
            g.popAlpha();
        }

        private void lead(Gfx g, float x, float cy) {
            if (event()) {
                float cx = x + 6f + DISC;
                int bg = HudToast.color(kind);
                g.circle(cx, cy, DISC, bg);
                switch (kind) {
                    case TOTEM -> g.moonPhase(cx, cy, DISC * 0.55f, 0.75f, false, Colors.ON_SUN, Colors.withAlpha(Colors.ON_SUN, 0.25f));
                    case KILL -> Icons.draw(g, Icon.SWORDS, cx, cy, DISC * 1.55f, Colors.ON_SUN);
                    default -> Icons.draw(g, Icon.CAMERA, cx, cy, DISC * 1.55f, Colors.ON_SUN);
                }
                return;
            }
            float cx = x + 10f;
            int color = HudToast.color(kind);
            switch (kind) {
                case BLOCKED -> Icons.draw(g, Icon.LOCK, cx, cy, 9f, color);
                case WARN -> g.ring(cx, cy, 3.2f, 1.2f, color);
                default -> g.circle(cx, cy, 2.4f, kind == Notices.Kind.INFO ? style.accent() : color);
            }
        }

        /** The mark: the moon as it is in the world (phase 0 is full), or the mark's own phase next to the clock. */
        private void moon(Gfx g, float cx, float cy) {
            boolean world = idle.is("world");
            float full = world ? MoonPhase.fullness(moonPhase) : MoonPhase.MARK;
            g.moonPhase(cx, cy, 4f, full, world && MoonPhase.waning(moonPhase), Colors.BONE, Colors.MARK_DARK);
        }
    }

    /** While the island is on it shows the notices; otherwise the plain line does. */
    public static boolean on() {
        return Features.on(Features.island);
    }
}
