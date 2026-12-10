package dev.phasecore.visual;

import dev.phasecore.module.Editable;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.ColorSetting;
import dev.phasecore.module.setting.FloatSetting;
import dev.phasecore.ui.screen.HandEditorScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;
import org.joml.Quaternionf;

/**
 * Where the hands and items sit in the first person, and their tint and transparency. Only the picture: reach, speed
 * and the swing itself are the game's. Offsets grow outwards, so a change of the main hand keeps the look mirrored.
 */
public final class ViewModel extends Module implements Editable {
    /** Place of an item before any offset, in the game's own units (see HeldItemRenderer). */
    public static final float PIVOT_X = 0.56f;
    public static final float PIVOT_Y = -0.52f;
    public static final float PIVOT_Z = -0.72f;

    /** Turns are written into one object: hands are drawn every frame, always on the render thread. */
    private static final Quaternionf TURN = new Quaternionf();

    /** The sliders of one hand. */
    public static final class Placement {
        public final FloatSetting x;
        public final FloatSetting y;
        public final FloatSetting z;
        public final FloatSetting scale;
        public final FloatSetting yaw;
        public final FloatSetting pitch;
        public final FloatSetting roll;

        private Placement(FloatSetting x, FloatSetting y, FloatSetting z, FloatSetting scale, FloatSetting yaw, FloatSetting pitch,
                          FloatSetting roll) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.scale = scale;
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
        }

        private FloatSetting[] all() {
            return new FloatSetting[]{x, y, z, scale, yaw, pitch, roll};
        }

        public void reset() {
            for (FloatSetting s : all()) {
                s.reset();
            }
        }

        public void copy(Placement from) {
            FloatSetting[] mine = all();
            FloatSetting[] other = from.all();
            for (int i = 0; i < mine.length; i++) {
                mine[i].set(other[i].value());
            }
        }
    }

    public final Placement main = new Placement(
            add(new FloatSetting("hand_x", 0f, -1f, 1f, 0.002f, FloatSetting.Format.SIGNED)),
            add(new FloatSetting("hand_y", 0f, -1f, 1f, 0.002f, FloatSetting.Format.SIGNED)),
            add(new FloatSetting("hand_z", 0f, -1f, 1f, 0.002f, FloatSetting.Format.SIGNED)),
            add(new FloatSetting("hand_scale", 1f, 0.4f, 1.6f, 0.05f, FloatSetting.Format.PERCENT)),
            add(new FloatSetting("hand_yaw", 0f, -90f, 90f, 1f, FloatSetting.Format.DEGREES)),
            add(new FloatSetting("hand_pitch", 0f, -90f, 90f, 1f, FloatSetting.Format.DEGREES)),
            add(new FloatSetting("hand_roll", 0f, -90f, 90f, 1f, FloatSetting.Format.DEGREES)));
    /** The off hand mirrors the main one until it gets its own place. */
    public final BoolSetting mirror = add(new BoolSetting("off_same", true));
    public final Placement off = new Placement(
            add(new FloatSetting("off_x", 0f, -1f, 1f, 0.002f, FloatSetting.Format.SIGNED)),
            add(new FloatSetting("off_y", 0f, -1f, 1f, 0.002f, FloatSetting.Format.SIGNED)),
            add(new FloatSetting("off_z", 0f, -1f, 1f, 0.002f, FloatSetting.Format.SIGNED)),
            add(new FloatSetting("off_scale", 1f, 0.4f, 1.6f, 0.05f, FloatSetting.Format.PERCENT)),
            add(new FloatSetting("off_yaw", 0f, -90f, 90f, 1f, FloatSetting.Format.DEGREES)),
            add(new FloatSetting("off_pitch", 0f, -90f, 90f, 1f, FloatSetting.Format.DEGREES)),
            add(new FloatSetting("off_roll", 0f, -90f, 90f, 1f, FloatSetting.Format.DEGREES)));
    private final FloatSetting swing = add(new FloatSetting("swing_size", 1f, 0.2f, 1f, 0.05f, FloatSetting.Format.PERCENT));
    private final BoolSetting steady = add(new BoolSetting("steady_item", false));
    /** A colour laid over the hand and the held item; with a shader pack only this stays (see {@link HandLook}). */
    private final ColorSetting tint = add(ColorSetting.themed("hand_tint", ColorSetting.THEME));
    private final FloatSetting tintStrength = add(new FloatSetting("hand_tint_strength", 0f, 0f, 1f, 0.05f, FloatSetting.Format.PERCENT));
    private final FloatSetting alpha = add(new FloatSetting("hand_alpha", 1f, 0.2f, 1f, 0.05f, FloatSetting.Format.PERCENT));

    public ViewModel() {
        super(ModuleIds.VIEW_MODEL, ModuleCategory.CHARACTER, false);
        for (FloatSetting s : off.all()) {
            s.visibleWhen(() -> !mirror.on());
        }
    }

    @Override
    public String editorKey() {
        return "phase-core.hand.title";
    }

    @Override
    public boolean editorReady() {
        return MinecraftClient.getInstance().player != null;
    }

    @Override
    public Screen editor(Screen parent) {
        return new HandEditorScreen(parent);
    }

    public Placement placement(boolean mainHand) {
        return mainHand || mirror.on() ? main : off;
    }

    /** Moves the hand; called once per hand and frame, inside the hand's own matrix. Maps stay readable where they are. */
    public void apply(MatrixStack m, Arm arm, boolean mainHand, ItemStack item) {
        if (item.isOf(Items.FILLED_MAP)) {
            return;
        }
        Placement p = placement(mainHand);
        float side = arm == Arm.RIGHT ? 1f : -1f;
        m.translate(side * p.x.value(), p.y.value(), p.z.value());
        float s = p.scale.value();
        boolean turned = p.yaw.value() != 0f || p.pitch.value() != 0f || p.roll.value() != 0f;
        if (s == 1f && !turned) {
            return;
        }
        m.translate(side * PIVOT_X, PIVOT_Y, PIVOT_Z);
        if (turned) {
            m.multiply(TURN.rotationY(side * p.yaw.value() * MathHelper.RADIANS_PER_DEGREE));
            m.multiply(TURN.rotationX(p.pitch.value() * MathHelper.RADIANS_PER_DEGREE));
            m.multiply(TURN.rotationZ(side * p.roll.value() * MathHelper.RADIANS_PER_DEGREE));
        }
        m.scale(s, s, s);
        m.translate(-side * PIVOT_X, -PIVOT_Y, -PIVOT_Z);
    }

    /** Share of the swing that is shown; its timing is untouched. */
    public float swing() {
        return swing.value();
    }

    public int tint() {
        return tint.argb();
    }

    public float tintStrength() {
        return tintStrength.value();
    }

    /** Opacity of the hand and the held item, 0.2..1. */
    public float alpha() {
        return alpha.value();
    }

    /** Whether the item keeps its height after a hit and while it is swapped. */
    public boolean steady() {
        return steady.on();
    }

    /** The game's swing (HeldItemRenderer.applySwingOffset) with every turn made smaller. */
    public static void smallSwing(MatrixStack m, Arm arm, float progress, float size) {
        float side = arm == Arm.RIGHT ? 1f : -1f;
        float f = MathHelper.sin(progress * progress * MathHelper.PI) * size;
        float root = MathHelper.sqrt(progress) * MathHelper.PI;
        float g = MathHelper.sin(root) * size;
        // the game has already pushed the item along the full swing; take the spare part back
        float spare = size - 1f;
        m.translate(side * -0.4f * MathHelper.sin(root) * spare, 0.2f * MathHelper.sin(root * 2f) * spare,
                -0.2f * MathHelper.sin(progress * MathHelper.PI) * spare);
        m.multiply(TURN.rotationY(side * (45f - f * 20f) * MathHelper.RADIANS_PER_DEGREE));
        m.multiply(TURN.rotationZ(side * g * -20f * MathHelper.RADIANS_PER_DEGREE));
        m.multiply(TURN.rotationX(g * -80f * MathHelper.RADIANS_PER_DEGREE));
        m.multiply(TURN.rotationY(side * -45f * MathHelper.RADIANS_PER_DEGREE));
    }
}
