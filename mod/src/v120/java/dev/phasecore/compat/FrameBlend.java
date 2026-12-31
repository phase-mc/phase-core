package dev.phasecore.compat;

//? if <1.21.5 {
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Mixes the frame of the game with the frames before it, on the graphics card. Render thread only. */
public final class FrameBlend {
    private static final String SHADER = "/assets/phase-core/shaders/core/motion_blur.fsh";
    /** One triangle over the whole picture. */
    private static final String VERTEX = """
            #version 150
            void main() {
                gl_Position = vec4(vec2((gl_VertexID << 1) & 2, gl_VertexID & 2) * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    private final int program;
    private final int keepUniform;
    private final int vertexArray;
    private Picture history;
    private Picture result;
    private int width;
    private int height;

    public FrameBlend() {
        program = program();
        keepUniform = GL20.glGetUniformLocation(program, "Keep");
        vertexArray = GlStateManager._glGenVertexArrays();
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GlStateManager._glUseProgram(program);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "InSampler"), 0);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "HistorySampler"), 1);
        GlStateManager._glUseProgram(before);
    }

    /**
     * Leaves the mixed frame in the target and remembers it for the next one.
     *
     * @param keep share of the frames before in the new one
     * @param fresh the frames before do not belong to this picture: only remember it
     */
    public void blend(RenderTarget target, float keep, boolean fresh) {
        try {
            mix(target, keep, fresh);
        } finally {
            // the game goes on drawing into its own frame, whatever happened here
            target.bindWrite(true);
        }
    }

    private void mix(RenderTarget target, float keep, boolean fresh) {
        GlStateManager._disableScissorTest();
        if (result == null || width != target.width || height != target.height) {
            free();
            width = target.width;
            height = target.height;
            history = new Picture(width, height);
            result = new Picture(width, height);
            fresh = true;
        }
        if (fresh) {
            copy(target.frameBufferId, history.framebuffer);
        } else {
            draw(target, keep);
            copy(result.framebuffer, target.frameBufferId);
            Picture old = history;
            history = result;
            result = old;
        }
    }

    private void draw(RenderTarget target, float keep) {
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        int programBefore = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int arrayBefore = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int unitBefore = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, result.framebuffer);
        GlStateManager._viewport(0, 0, width, height);
        GlStateManager._disableBlend();
        GlStateManager._colorMask(true, true, true, true);
        RenderSystem.activeTexture(GL13.GL_TEXTURE1);
        int secondBefore = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._bindTexture(history.texture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int firstBefore = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._bindTexture(target.getColorTextureId());
        GlStateManager._glUseProgram(program);
        GL20.glUniform1f(keepUniform, keep);
        GlStateManager._glBindVertexArray(vertexArray);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

        // the game remembers what it chose last, so everything goes back as it was
        GlStateManager._glBindVertexArray(arrayBefore);
        GlStateManager._glUseProgram(programBefore);
        GlStateManager._bindTexture(firstBefore);
        RenderSystem.activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._bindTexture(secondBefore);
        RenderSystem.activeTexture(unitBefore);
        if (blend) {
            GlStateManager._enableBlend();
        }
    }

    private void copy(int from, int to) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to);
        GlStateManager._glBlitFrameBuffer(0, 0, width, height, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
    }

    private void free() {
        if (history != null) {
            history.close();
            history = null;
        }
        // may be missing when the graphics card had no memory for the second picture
        if (result != null) {
            result.close();
            result = null;
        }
    }

    public void close() {
        free();
        GL20.glDeleteProgram(program);
        GlStateManager._glDeleteVertexArrays(vertexArray);
    }

    private static int program() {
        String fragment;
        try (InputStream in = FrameBlend.class.getResourceAsStream(SHADER)) {
            if (in == null) {
                throw new IllegalStateException("No " + SHADER);
            }
            fragment = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        int vertex = shader(GL20.GL_VERTEX_SHADER, VERTEX);
        int pixels;
        try {
            pixels = shader(GL20.GL_FRAGMENT_SHADER, fragment.replaceFirst("(#version \\d+)", "$1\n#define PLAIN_UNIFORM"));
        } catch (IllegalStateException e) {
            GL20.glDeleteShader(vertex);
            throw e;
        }
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertex);
        GL20.glAttachShader(program, pixels);
        GL20.glLinkProgram(program);
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(pixels);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            String why = GL20.glGetProgramInfoLog(program);
            GL20.glDeleteProgram(program);
            throw new IllegalStateException("Motion blur shader: " + why);
        }
        return program;
    }

    private static int shader(int kind, String source) {
        int shader = GL20.glCreateShader(kind);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String why = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException("Motion blur shader: " + why);
        }
        return shader;
    }

    private static final class Picture {
        private final int texture;
        private final int framebuffer;

        private Picture(int width, int height) {
            texture = GlStateManager._genTexture();
            framebuffer = GlStateManager.glGenFramebuffers();
            int before = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._bindTexture(texture);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            GlStateManager._bindTexture(before);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
            if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                close();
                throw new IllegalStateException("No framebuffer for motion blur");
            }
        }

        private void close() {
            GlStateManager._glDeleteFramebuffers(framebuffer);
            GlStateManager._deleteTexture(texture);
        }
    }
}
//?}
