package dev.phasecore.visual;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;

//? if >=1.21.9 && <26.1
/*import it.unimi.dsi.fastutil.objects.Object2ObjectSortedMaps;*/

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Tint and transparency of the first-person hand and held item: the buffers the hand is drawn into pass every colour
 * through the tint, and solid layers of blocks in hand become their see-through twin. One provider and one wrapper per
 * layer, made once and reused, so drawing the hand allocates nothing. Used only on the render thread.
 */
//? if >=26.1 {
/*public final class HandTint {
*///?} else if >=1.21.9 {
/*public final class HandTint extends MultiBufferSource.BufferSource {
*///?} else {
public final class HandTint implements MultiBufferSource {
//?}
    private static final HandTint INSTANCE = new HandTint();
    private static boolean seeThrough;

    private final Map<RenderType, Tinted> wrappers = new IdentityHashMap<>();
    //? if >=26.1 {
    /*private boolean tinting;
    *///?} else if >=1.21.9 {
    /*private MultiBufferSource.BufferSource base;
    private Object collected;
    private boolean tinting;
    *///?} else {
    private MultiBufferSource base;
    //?}
    private int tintR;
    private int tintG;
    private int tintB;
    private float strength;
    private float alpha = 1f;

    private HandTint() {
        //? if >=1.21.9 && <26.1
        /*super(null, Object2ObjectSortedMaps.emptyMap());*/
    }

    //? if >=26.1 {
    /*/^* The game collects both hands and makes their vertices at once; from here to {@link #end} they are tinted. ^/
    public static void start() {
        INSTANCE.tinting = prepare();
    }

    /^* The layer to draw with in place of {@code layer}. ^/
    public static RenderType layer(RenderType layer) {
        if (!INSTANCE.tinting || !seeThrough) {
            return layer;
        }
        if (layer == Sheets.cutoutItemSheet()) {
            return Sheets.translucentItemSheet();
        }
        //? if >=26.3 {
        if (layer == Sheets.cutoutItemGlintSheet()) {
            return Sheets.translucentItemGlintSheet();
        }
        if (layer == Sheets.cutoutItemGlintSpecialSheet()) {
            return Sheets.translucentItemGlintSpecialSheet();
        }
        //?}
        if (layer == Sheets.cutoutBlockItemSheet()) {
            return Sheets.translucentBlockItemSheet();
        }
        //? if >=26.3 {
        if (layer == Sheets.cutoutBlockItemGlintSheet()) {
            return Sheets.translucentBlockItemGlintSheet();
        }
        return layer == Sheets.cutoutBlockItemGlintSpecialSheet() ? Sheets.translucentBlockItemGlintSpecialSheet() : layer;
        //?} else {
        /^return layer;
        ^///?}
    }

    /^* The vertices of a layer through the tint: the game's own when nothing is tinted. ^/
    public static VertexConsumer through(RenderType layer, VertexConsumer vertices) {
        return INSTANCE.tinting ? INSTANCE.wrap(layer, vertices) : vertices;
    }
    *///?} else if >=1.21.9 {
    /*/^*
     * Both hands are collected into {@code nodes} and drawn from there: by the game at once, by a shader mod with nodes
     * of its own sometimes only later. So the tint belongs to the nodes and ends when they are drawn.
     ^/
    public static void start(Object nodes) {
        INSTANCE.tinting = prepare();
        INSTANCE.collected = nodes;
    }

    /^* The provider to draw {@code nodes} with: the game's own when these are not the tinted hands. ^/
    public static MultiBufferSource.BufferSource through(MultiBufferSource.BufferSource consumers, Object nodes) {
        if (!INSTANCE.tinting || INSTANCE.collected != nodes || consumers == INSTANCE) {
            return consumers;
        }
        INSTANCE.base = consumers;
        return INSTANCE;
    }

    /^* The nodes are drawn. ^/
    public static void drawn(Object nodes) {
        if (INSTANCE.collected == nodes) {
            end();
        }
    }

    /^* The hands are collected; without a shader pack the game has drawn them by now too. ^/
    public static void collected() {
        if (!ShadowPass.shaderPackInUse()) {
            end();
        }
    }
    *///?} else {
    /** The provider to draw one hand with: the game's own when nothing is tinted. */
    public static MultiBufferSource wrap(MultiBufferSource consumers) {
        if (!prepare() || consumers == null) {
            return consumers;
        }
        INSTANCE.base = consumers;
        return INSTANCE;
    }
    //?}

    /** Reads the settings for the hands to come; false when they stay as they are. */
    private static boolean prepare() {
        seeThrough = false;
        if (!Features.on(Features.viewModel)) {
            return false;
        }
        ViewModel vm = Features.viewModel;
        HandLook.Mode mode = HandLook.mode(vm.tintStrength(), vm.alpha(), ShadowPass.shaderPackInUse());
        if (mode == HandLook.Mode.OFF) {
            return false;
        }
        int c = vm.tint();
        INSTANCE.tintR = (c >> 16) & 0xFF;
        INSTANCE.tintG = (c >> 8) & 0xFF;
        INSTANCE.tintB = c & 0xFF;
        INSTANCE.strength = vm.tintStrength();
        INSTANCE.alpha = mode == HandLook.Mode.TINT_ALPHA ? vm.alpha() : 1f;
        seeThrough = mode == HandLook.Mode.TINT_ALPHA;
        return true;
    }

    /** After a hand: the next one decides again. */
    public static void end() {
        seeThrough = false;
        //? if <26.1
        INSTANCE.base = null;
        //? if >=1.21.9 && <26.1
        /*INSTANCE.collected = null;*/
        //? if >=1.21.9
        /*INSTANCE.tinting = false;*/
    }

    /** True while a see-through hand is drawn, so the arm takes the see-through layer of its skin. */
    public static boolean seeThrough() {
        return seeThrough;
    }

    //? if <26.1 {
    @Override
    public VertexConsumer getBuffer(RenderType layer) {
        RenderType use = layer;
        if (seeThrough && (layer == Sheets.solidBlockSheet() || layer == Sheets.cutoutBlockSheet())) {
            use = Sheets.translucentItemSheet();
        }
        return wrap(use, base.getBuffer(use));
    }
    //?}

    private Tinted wrap(RenderType layer, VertexConsumer vertices) {
        Tinted t = wrappers.get(layer);
        if (t == null) {
            t = new Tinted();
            wrappers.put(layer, t);
        }
        t.delegate = vertices;
        return t;
    }

    //? if >=1.21.9 && <26.1 {
    /*@Override
    public void endLastBatch() {
        base.endLastBatch();
    }

    @Override
    public void endBatch() {
        base.endBatch();
    }

    @Override
    public void endBatch(RenderType layer) {
        base.endBatch(layer);
    }
    *///?}

    private int r(int v) {
        return HandLook.channel(v, tintR, strength);
    }

    private int g(int v) {
        return HandLook.channel(v, tintG, strength);
    }

    private int b(int v) {
        return HandLook.channel(v, tintB, strength);
    }

    private int a(int v) {
        return Math.max(0, Math.min(255, Math.round(v * alpha)));
    }

    private int tinted(int argb) {
        return (a(argb >>> 24) << 24) | (r((argb >> 16) & 0xFF) << 16) | (g((argb >> 8) & 0xFF) << 8) | b(argb & 0xFF);
    }

    /** Passes every vertex on with the colour tinted. */
    private final class Tinted implements VertexConsumer {
        VertexConsumer delegate;

        //? if >=1.21 {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            delegate.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alphaValue) {
            delegate.setColor(r(red), g(green), b(blue), a(alphaValue));
            return this;
        }

        //? if >=1.21.9 {
        /*@Override
        public VertexConsumer setColor(int argb) {
            delegate.setColor(tinted(argb));
            return this;
        }
        *///?}

        //? if >=1.21.11 {
        /*@Override
        public VertexConsumer setLineWidth(float width) {
            delegate.setLineWidth(width);
            return this;
        }
        *///?}

        //? if >=26.3 {
        /*@Override
        public VertexConsumer setUv3(float u, float v) {
            delegate.setUv3(u, v);
            return this;
        }
        *///?}

        @Override
        public VertexConsumer setUv(float u, float v) {
            delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            delegate.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            delegate.setNormal(x, y, z);
            return this;
        }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            delegate.addVertex(x, y, z, tinted(color), u, v, overlay, light, nx, ny, nz);
        }
        //?} else {
        /*@Override
        public VertexConsumer vertex(double x, double y, double z) {
            delegate.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alphaValue) {
            delegate.color(r(red), g(green), b(blue), a(alphaValue));
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            delegate.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            delegate.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            delegate.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            delegate.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            delegate.endVertex();
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alphaValue) {
            delegate.defaultColor(r(red), g(green), b(blue), a(alphaValue));
        }

        @Override
        public void unsetDefaultColor() {
            delegate.unsetDefaultColor();
        }
        *///?}
    }
}
