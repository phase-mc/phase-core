package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.phasecore.ui.render.FontRaster;
import net.minecraft.client.texture.NativeImage;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Glyph bitmaps of Phase faces: rendered with light auto-hinting, then their coverage is shaped. */
@Mixin(NativeImage.class)
public abstract class NativeImageMixin {
    @Shadow
    private long pointer;

    @Shadow
    public abstract int getWidth();

    @Shadow
    public abstract int getHeight();

    @WrapOperation(method = "makeGlyphBitmapSubpixel", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"))
    private int phasecore$hinting(FT_Face face, int glyphIndex, int flags, Operation<Integer> original) {
        return original.call(face, glyphIndex, FontRaster.isPhase(face.address()) ? FontRaster.loadFlags(flags) : flags);
    }

    @Inject(method = "makeGlyphBitmapSubpixel", at = @At("RETURN"))
    private void phasecore$shapeCoverage(FT_Face face, int glyphIndex, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && FontRaster.isPhase(face.address())) {
            FontRaster.shapeCoverage(pointer, getWidth() * getHeight());
        }
    }
}
