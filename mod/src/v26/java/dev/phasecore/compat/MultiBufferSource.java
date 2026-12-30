package dev.phasecore.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Vertices of our own shapes in the world, by layer. The game had such a thing itself; now it takes whole shapes and asks
 * for their vertices later, so they are kept here until then.
 */
public interface MultiBufferSource {
    VertexConsumer getBuffer(RenderType layer);

    /** One place of the frame where shapes are drawn. The memory is reused from frame to frame. Render thread only. */
    final class BufferSource implements MultiBufferSource {
        private final Map<RenderType, Batch> batches = new IdentityHashMap<>();
        private SubmitNodeCollector collector;

        /** A new frame: the shapes of the one before have been drawn. */
        void begin(SubmitNodeCollector collector) {
            this.collector = collector;
            for (Batch batch : batches.values()) {
                batch.count = 0;
                batch.sent = 0;
            }
        }

        @Override
        public VertexConsumer getBuffer(RenderType layer) {
            Batch batch = batches.get(layer);
            if (batch == null) {
                batch = new Batch();
                batches.put(layer, batch);
            }
            return batch;
        }

        /** Hands the shapes of one layer over to the game. */
        public void endBatch(RenderType layer) {
            Batch batch = batches.get(layer);
            if (batch != null) {
                send(layer, batch);
            }
        }

        /** Hands over everything that still waits. */
        public void endBatch() {
            batches.forEach(this::send);
        }

        private void send(RenderType layer, Batch batch) {
            int from = batch.sent;
            int to = batch.count;
            batch.sent = to;
            if (from == to || LayerTypes.skipped(layer, Minecraft.getInstance())) {
                return;
            }
            boolean lines = LayerTypes.isLines(layer);
            // the vertices have been through the stack already
            collector.submitCustomGeometry(new PoseStack(), layer, (pose, out) -> batch.replay(out, from, to, lines));
        }
    }

    /** The vertices of one layer: place, normal and line width, and the colour apart. */
    final class Batch implements VertexConsumer {
        private static final int STRIDE = 7;

        private float[] data = new float[STRIDE * 256];
        private int[] colors = new int[256];
        private int count;
        private int sent;

        private void replay(VertexConsumer out, int from, int to, boolean lines) {
            for (int i = from; i < to; i++) {
                int p = i * STRIDE;
                out.addVertex(data[p], data[p + 1], data[p + 2]).setColor(colors[i]);
                if (lines) {
                    out.setNormal(data[p + 3], data[p + 4], data[p + 5]).setLineWidth(data[p + 6]);
                }
            }
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (count == colors.length) {
                colors = Arrays.copyOf(colors, count * 2);
                data = Arrays.copyOf(data, count * 2 * STRIDE);
            }
            int p = count++ * STRIDE;
            data[p] = x;
            data[p + 1] = y;
            data[p + 2] = z;
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            colors[count - 1] = argb;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return setColor(a << 24 | r << 16 | g << 8 | b);
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            int p = (count - 1) * STRIDE;
            data[p + 3] = x;
            data[p + 4] = y;
            data[p + 5] = z;
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            data[(count - 1) * STRIDE + 6] = width;
            return this;
        }

        // our shapes have neither a texture nor light

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        //? if >=26.3 {
        /*@Override
        public VertexConsumer setUv3(float u, float v) {
            return this;
        }
        *///?}
    }
}
