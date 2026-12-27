package dev.phasecore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import dev.phasecore.ui.render.FontRaster;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_Vector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Glyph metrics of Phase faces: light auto-hinting (the same flags as the bitmap render, so the sizes
 * match) and whole-pixel advances.
 */
@Mixin(TrueTypeGlyphProvider.class)
public abstract class TrueTypeFontMixin {
    //? if >=1.21.11 {
    /*private static final String LOAD = "loadGlyph";
    *///?} else {
    private static final String LOAD = "getGlyph";
    //?}

    @Shadow
    private FT_Face face;

    @WrapOperation(method = LOAD, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"))
    private int phasecore$hinting(FT_Face face, int glyphIndex, int flags, Operation<Integer> original) {
        return original.call(face, glyphIndex, FontRaster.isPhase(face.address()) ? FontRaster.loadFlags(flags) : flags);
    }

    @WrapOperation(method = LOAD, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/font/providers/FreeTypeUtil;x(Lorg/lwjgl/util/freetype/FT_Vector;)F"))
    private float phasecore$wholeAdvance(FT_Vector vector, Operation<Float> original) {
        float advance = original.call(vector);
        return face != null && FontRaster.isPhase(face.address()) ? FontRaster.advance(advance) : advance;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void phasecore$forgetFace(CallbackInfo ci) {
        if (face != null) {
            FontRaster.unregister(face.address());
        }
    }
}
