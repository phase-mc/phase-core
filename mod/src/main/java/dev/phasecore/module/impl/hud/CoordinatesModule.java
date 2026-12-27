package dev.phasecore.module.impl.hud;

import dev.phasecore.compat.GameCompat;
import dev.phasecore.config.HudPosition;
import dev.phasecore.hud.HudElement;
import dev.phasecore.hud.HudModule;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.impl.StreamerModule;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.render.FontTiers.Weight;
import dev.phasecore.ui.render.Gfx;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

import java.util.Objects;

/** Block coordinates, facing, biome and the way back to the last death. Strings are rebuilt only when one of them changes. */
public final class CoordinatesModule extends HudModule {
    /** Under the sprint status; with its own row gaps it would run into the effects at 720p further down. */
    static final HudPosition PLACE = new HudPosition(0f, 0f, 4, 58);

    private final BoolSetting showDirection = add(new BoolSetting("show_direction", true));
    private final BoolSetting showBiome = add(new BoolSetting("show_biome", true));
    private final BoolSetting showDeath = add(new BoolSetting("show_death", true));

    public CoordinatesModule() {
        super(ModuleIds.COORDINATES, true);
        addStyle();
        hud(new Element());
    }

    /** Whole blocks between two points, without the height: the way on the map. */
    static int distance(int x1, int z1, int x2, int z2) {
        return (int) Math.round(Math.hypot((double) x2 - x1, (double) z2 - z1));
    }

    /** Top of the {@code i}-th line under the numbers (caps top, local units). */
    static float lineY(int i) {
        return Element.PAD + Element.CAP + Element.FIRST_GAP + i * (Element.SUB_CAP + Element.GAP);
    }

    /** Height of the widget with {@code lines} lines under the numbers. */
    static float height(int lines) {
        return lines == 0 ? Element.PAD * 2 + Element.CAP : lineY(lines - 1) + Element.SUB_CAP + Element.PAD;
    }

    private final class Element extends HudElement {
        /** Close enough to stop showing the way to the last death. */
        private static final int REACHED = 3;
        /** Size of the lines under the numbers: direction, biome, the last death. */
        private static final float SUB = 0.8f;
        /** Cap height of the numbers and of a line under them, in GUI pixels. */
        private static final float CAP = 7f;
        private static final float SUB_CAP = CAP * SUB;
        /** Padding around the text. */
        private static final float PAD = 4.5f;
        /** Space between the numbers and the first line under them. */
        private static final float FIRST_GAP = 6f;
        /** Space between two lines under the numbers, so the direction and the biome never touch. */
        private static final float GAP = 5.5f;

        private int bx = Integer.MIN_VALUE, by, bz;
        private Direction facing;
        private ResourceLocation biome;
        private Holder<Biome> biomeEntry;
        private ResourceLocation biomeId;
        private int biomeAge = Integer.MIN_VALUE;
        private String xs = "", ys = "", zs = "";
        private float xw, yw, zw, labelW;
        private String dir = "";
        private String biomeName = "";
        private float dirW, biomeW;
        private int epoch = -1;
        private boolean hidden;
        private ClientPacketListener session;
        private GlobalPos lastDeath;
        private GlobalPos death;
        private boolean died;
        private int deathKey;
        private String deathLabel = "";
        private String deathPos = "";
        private String deathTail = "";
        private float deathLabelW;
        private float deathPosW;
        private float deathW;

        Element() {
            super(ModuleIds.COORDINATES, CoordinatesModule.this, CoordinatesModule.this.style, PLACE);
        }

        @Override
        public void update(Minecraft client, boolean preview) {
            LocalPlayer player = client.player;
            int x, y, z;
            Direction f;
            ResourceLocation b;
            if (player == null || preview && client.level == null) {
                x = 128;
                y = 64;
                z = -256;
                f = Direction.NORTH;
                b = ResourceLocation.withDefaultNamespace("plains");
            } else {
                BlockPos pos = player.blockPosition();
                x = pos.getX();
                y = pos.getY();
                z = pos.getZ();
                f = Direction.fromYRot(player.getYRot());
                if (x != bx || y != by || z != bz || Math.abs(player.tickCount - biomeAge) >= 20) {
                    biomeAge = player.tickCount;
                    Holder<Biome> entry = client.level.getBiome(pos);
                    if (entry != biomeEntry) {
                        biomeEntry = entry;
                        biomeId = entry.unwrapKey().map(GameCompat::id).orElse(null);
                    }
                }
                b = biomeId;
            }
            boolean hide = StreamerModule.hidesCoords();
            boolean langChanged = epoch != Txt.epoch() || hide != hidden;
            hidden = hide;
            epoch = Txt.epoch();
            if (x != bx || y != by || z != bz || langChanged) {
                bx = x;
                by = y;
                bz = z;
                xs = hide ? "—" : Integer.toString(x);
                ys = hide ? "—" : Integer.toString(y);
                zs = hide ? "—" : Integer.toString(z);
                xw = Txt.measureMono(xs, 1f, Weight.SEMIBOLD);
                yw = Txt.measureMono(ys, 1f, Weight.SEMIBOLD);
                zw = Txt.measureMono(zs, 1f, Weight.SEMIBOLD);
                labelW = Txt.measure("X", 1f);
            }
            if (f != facing || langChanged) {
                facing = f;
                String axis = switch (f) {
                    case NORTH -> "−Z";
                    case SOUTH -> "+Z";
                    case EAST -> "+X";
                    default -> "−X";
                };
                dir = Txt.tr("phase-core.dir." + f.getSerializedName()) + "  " + axis;
                dirW = Txt.measure(dir, SUB);
            }
            if (b == null ? biome != null : !b.equals(biome) || langChanged) {
                biome = b;
                biomeName = b == null ? "" : Txt.tr("biome." + b.getNamespace() + "." + b.getPath());
                biomeW = Txt.measure(biomeName, SUB);
            }
            updateDeath(client, player, langChanged);
        }

        /** Only a death of this session counts: an old one would stay on the screen for good. */
        private void updateDeath(Minecraft client, LocalPlayer player, boolean langChanged) {
            if (player == null) {
                death = null;
                session = null;
                return;
            }
            GlobalPos last = player.getLastDeathLocation().orElse(null);
            if (session != client.getConnection()) {
                session = client.getConnection();
                lastDeath = last;
                death = null;
                died = false;
            } else if (!player.isAlive()) {
                died = true;
            } else if (died || !Objects.equals(last, lastDeath)) {
                // the second death on the same block is told only by having been dead
                died = false;
                lastDeath = last;
                death = last;
                deathKey = Integer.MIN_VALUE;
            }
            if (death == null) {
                return;
            }
            boolean here = death.dimension() == client.level.dimension();
            int away = here ? distance(bx, bz, death.pos().getX(), death.pos().getZ()) : -1;
            if (here && player.isAlive() && away <= REACHED && Math.abs(death.pos().getY() - by) <= REACHED) {
                death = null;
            } else if (away != deathKey || langChanged) {
                deathKey = away;
                // the word in the interface face, the numbers in mono
                deathLabel = Txt.tr("phase-core.hud.death");
                deathPos = death.pos().getX() + " " + death.pos().getY() + " " + death.pos().getZ()
                        + (here ? " · " + Txt.tr("phase-core.hud.meters", away) : "");
                deathTail = here ? "" : " · " + Txt.tr("phase-core.hud.other_dimension");
                deathLabelW = Txt.measure(deathLabel, SUB);
                deathPosW = Txt.measureMono(deathPos, SUB, Weight.MEDIUM);
                deathW = deathLabelW + 3 + deathPosW + (deathTail.isEmpty() ? 0 : Txt.measure(deathTail, SUB));
            }
        }

        private boolean deathShown() {
            return death != null && showDeath.on() && !hidden;
        }

        private float lineWidth() {
            return labelW * 3 + xw + yw + zw + 3 * 3 + 6 * 2;
        }

        @Override
        public float width() {
            float w = lineWidth();
            if (showDirection.on()) {
                w = Math.max(w, dirW);
            }
            if (showBiome.on()) {
                w = Math.max(w, biomeW);
            }
            if (deathShown()) {
                w = Math.max(w, deathW);
            }
            return 10 + w;
        }

        /** Lines shown under the numbers. */
        private int lines() {
            int n = 0;
            if (showDirection.on()) {
                n++;
            }
            if (showBiome.on() && !biomeName.isEmpty()) {
                n++;
            }
            if (deathShown()) {
                n++;
            }
            return n;
        }

        @Override
        public float height() {
            return CoordinatesModule.height(lines());
        }

        @Override
        public void render(Gfx g, Minecraft client, boolean preview) {
            style.card(g, width(), height());
            boolean sh = style.textShadow();
            float cx = 5;
            float y = 4.5f;
            int accent = style.accent();
            Txt.draw(g, "X", cx, y, 1f, accent, sh);
            cx += labelW + 3;
            Txt.mono(g, xs, cx, y, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
            cx += xw + 6;
            Txt.draw(g, "Y", cx, y, 1f, accent, sh);
            cx += labelW + 3;
            Txt.mono(g, ys, cx, y, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
            cx += yw + 6;
            Txt.draw(g, "Z", cx, y, 1f, accent, sh);
            cx += labelW + 3;
            Txt.mono(g, zs, cx, y, 1f, Colors.BONE, Weight.SEMIBOLD, sh);
            int line = 0;
            if (showDirection.on()) {
                Txt.draw(g, dir, 5, lineY(line++), SUB, Colors.DUST, sh);
            }
            if (showBiome.on() && !biomeName.isEmpty()) {
                Txt.draw(g, biomeName, 5, lineY(line++), SUB, Colors.DUST, sh);
            }
            if (deathShown()) {
                float ly = lineY(line);
                Txt.draw(g, deathLabel, 5, ly, SUB, Colors.WARN, sh);
                Txt.mono(g, deathPos, 5 + deathLabelW + 3, ly, SUB, Colors.WARN, Weight.MEDIUM, sh);
                if (!deathTail.isEmpty()) {
                    Txt.draw(g, deathTail, 5 + deathLabelW + 3 + deathPosW, ly, SUB, Colors.WARN, sh);
                }
            }
        }
    }
}
