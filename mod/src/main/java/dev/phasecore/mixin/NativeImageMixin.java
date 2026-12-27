package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.NativeImage;
import dev.phasecore.ui.render.FontRaster;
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
    private long pixels;

    @Shadow
    public abstract int getWidth();

    @Shadow
    public abstract int getHeight();

    @WrapOperation(method = "copyFromFont", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"))
    private int phasecore$hinting(FT_Face face, int glyphIndex, int flags, Operation<Integer> original) {
        return original.call(face, glyphIndex, FontRaster.isPhase(face.address()) ? FontRaster.loadFlags(flags) : flags);
    }

    @Inject(method = "copyFromFont", at = @At("RETURN"))
    private void phasecore$shapeCoverage(FT_Face face, int glyphIndex, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && FontRaster.isPhase(face.address())) {
            FontRaster.shapeCoverage(pixels, getWidth() * getHeight());
        }
    }
}
