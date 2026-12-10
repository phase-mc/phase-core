package dev.phasecore.mixin;

import dev.phasecore.ui.render.FontRaster;
import net.minecraft.client.font.Font;
import net.minecraft.client.font.TrueTypeFont;
import net.minecraft.client.font.TrueTypeFontLoader;
import net.minecraft.resource.ResourceManager;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the faces loaded from phase-core: font files, so only Phase text gets the Phase rasterization. */
@Mixin(TrueTypeFontLoader.class)
public abstract class TrueTypeFontLoaderMixin {
    @Inject(method = "load", at = @At("RETURN"))
    private void phasecore$markFace(ResourceManager resourceManager, CallbackInfoReturnable<Font> cir) {
        if (!(cir.getReturnValue() instanceof TrueTypeFont font)) {
            return;
        }
        FT_Face face = ((TrueTypeFontAccessor) font).phasecore$face();
        if (face == null) {
            return;
        }
        if ("phase-core".equals(((TrueTypeFontLoader) (Object) this).location().getNamespace())) {
            FontRaster.register(face.address());
        } else {
            FontRaster.unregister(face.address());
        }
    }
}
