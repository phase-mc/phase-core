package dev.phasecore.compat;

//? if <1.21 {
/*import com.google.gson.JsonSyntaxException;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.phasecore.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/^* The blur behind menus. Versions before 1.20.5 ship its shader but never use it. ^/
final class MenuBlur {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final ResourceLocation SHADER = ResourceLocation.withDefaultNamespace("shaders/post/blur.json");

    private static PostChain chain;
    private static int width;
    private static int height;
    private static boolean broken;

    private MenuBlur() {
    }

    static void draw(GuiGraphics context, float delta) {
        if (broken || Features.on(Features.fastScreens) && Features.fastScreens.noBlur.on()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        context.flush();
        if (chain == null) {
            try {
                chain = new PostChain(client.getTextureManager(), client.getResourceManager(), client.getMainRenderTarget(), SHADER);
            } catch (IOException | JsonSyntaxException e) {
                broken = true;
                LOGGER.warn("Phase Core: menus stay without blur: {}", e.toString());
                return;
            }
        }
        if (width != client.getMainRenderTarget().width || height != client.getMainRenderTarget().height) {
            width = client.getMainRenderTarget().width;
            height = client.getMainRenderTarget().height;
            chain.resize(width, height);
        }
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();
        chain.process(delta);
        client.getMainRenderTarget().bindWrite(false);
        RenderSystem.enableDepthTest();
    }
}
*///?}
