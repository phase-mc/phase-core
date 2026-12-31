package dev.phasecore.compat;

//? if <1.21.5 {
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.nio.ByteBuffer;

/** Copies the frame of the game, scaled to a size, into memory the processor can read. Render thread only. */
public final class FrameCopier {
    /** Blue comes first in the pixels. */
    public static final boolean BGRA = true;

    private final int width;
    private final int height;
    private final int framebuffer;
    private final int picture;

    public FrameCopier(int width, int height) {
        this.width = width;
        this.height = height;
        framebuffer = GlStateManager.glGenFramebuffers();
        picture = GL30.glGenRenderbuffers();
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, picture);
        GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, width, height);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, picture);
        boolean complete = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        if (!complete) {
            close();
            throw new IllegalStateException("No framebuffer for clips");
        }
    }

    public Copy copy() {
        return new Copy(width * height * 4);
    }

    /** Called where the game has just let go of its own framebuffer, and leaves it so. */
    public void start(RenderTarget target, Copy copy) {
        GlStateManager._disableScissorTest();
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GlStateManager._glBlitFrameBuffer(0, 0, target.width, target.height, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        GlStateManager._pixelStore(GL11.GL_PACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_PACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_PACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_PACK_ALIGNMENT, 4);
        GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, copy.buffer);
        GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, 0L);
        GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        copy.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
    }

    public void close() {
        GlStateManager._glDeleteFramebuffers(framebuffer);
        GL30.glDeleteRenderbuffers(picture);
    }

    public static final class Copy {
        private final int size;
        private final int buffer;
        private long fence;

        private Copy(int size) {
            this.size = size;
            buffer = GlStateManager._glGenBuffers();
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
            GlStateManager._glBufferData(GL21.GL_PIXEL_PACK_BUFFER, size, GL15.GL_STREAM_READ);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        }

        public boolean arrived() {
            if (fence == 0) {
                return true;
            }
            int state = GL32.glClientWaitSync(fence, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 0);
            if (state == GL32.GL_TIMEOUT_EXPIRED) {
                return false;
            }
            GL32.glDeleteSync(fence);
            fence = 0;
            return true;
        }

        public ByteBuffer map() {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
            ByteBuffer pixels = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0, size, GL30.GL_MAP_READ_BIT);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            if (pixels == null) {
                throw new IllegalStateException("The frame cannot be read");
            }
            return pixels;
        }

        public void unmap() {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
            GlStateManager._glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        }

        public void close() {
            if (fence != 0) {
                GL32.glDeleteSync(fence);
                fence = 0;
            }
            GlStateManager._glDeleteBuffers(buffer);
        }
    }
}
//?}
