package dev.phasecore.visual;

import dev.phasecore.Features;
import dev.phasecore.combat.ShadowPass;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Tint and transparency of the first-person hand and held item: the buffers the hand is drawn into pass every colour
 * through the tint, and solid layers of blocks in hand become their see-through twin. One provider and one wrapper per
 * layer, made once and reused, so drawing the hand allocates nothing. Used only on the render thread.
 */
public final class HandTint implements VertexConsumerProvider {
    private static final HandTint INSTANCE = new HandTint();
    private static boolean seeThrough;

    private final Map<RenderLayer, Tinted> wrappers = new IdentityHashMap<>();
    private VertexConsumerProvider base;
    private int tintR;
    private int tintG;
    private int tintB;
    private float strength;
    private float alpha = 1f;

    private HandTint() {
    }

    /** The provider to draw one hand with: the game's own when nothing is tinted. */
    public static VertexConsumerProvider wrap(VertexConsumerProvider consumers) {
        seeThrough = false;
        if (!Features.on(Features.viewModel) || consumers == null) {
            return consumers;
        }
        ViewModel vm = Features.viewModel;
        HandLook.Mode mode = HandLook.mode(vm.tintStrength(), vm.alpha(), ShadowPass.shaderPackInUse());
        if (mode == HandLook.Mode.OFF) {
            return consumers;
        }
        int c = vm.tint();
        INSTANCE.base = consumers;
        INSTANCE.tintR = (c >> 16) & 0xFF;
        INSTANCE.tintG = (c >> 8) & 0xFF;
        INSTANCE.tintB = c & 0xFF;
        INSTANCE.strength = vm.tintStrength();
        INSTANCE.alpha = mode == HandLook.Mode.TINT_ALPHA ? vm.alpha() : 1f;
        seeThrough = mode == HandLook.Mode.TINT_ALPHA;
        return INSTANCE;
    }

    /** After a hand: the next one decides again. */
    public static void end() {
        seeThrough = false;
        INSTANCE.base = null;
    }

    /** True while a see-through hand is drawn, so the arm takes the see-through layer of its skin. */
    public static boolean seeThrough() {
        return seeThrough;
    }

    @Override
    public VertexConsumer getBuffer(RenderLayer layer) {
        RenderLayer use = layer;
        if (seeThrough && (layer == TexturedRenderLayers.getEntitySolid() || layer == TexturedRenderLayers.getEntityCutout())) {
            use = TexturedRenderLayers.getItemEntityTranslucentCull();
        }
        Tinted t = wrappers.get(use);
        if (t == null) {
            t = new Tinted();
            wrappers.put(use, t);
        }
        t.delegate = base.getBuffer(use);
        return t;
    }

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

    /** Passes every vertex on with the colour tinted. */
    private final class Tinted implements VertexConsumer {
        VertexConsumer delegate;

        @Override
        public VertexConsumer vertex(float x, float y, float z) {
            delegate.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alphaValue) {
            delegate.color(r(red), g(green), b(blue), a(alphaValue));
            return this;
        }

        @Override
        public VertexConsumer texture(float u, float v) {
            delegate.texture(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlay(int u, int v) {
            delegate.overlay(u, v);
            return this;
        }

        @Override
        public VertexConsumer light(int u, int v) {
            delegate.light(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            delegate.normal(x, y, z);
            return this;
        }

        @Override
        public void vertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            int c = (a(color >>> 24) << 24) | (r((color >> 16) & 0xFF) << 16) | (g((color >> 8) & 0xFF) << 8) | b(color & 0xFF);
            delegate.vertex(x, y, z, c, u, v, overlay, light, nx, ny, nz);
        }
    }
}
