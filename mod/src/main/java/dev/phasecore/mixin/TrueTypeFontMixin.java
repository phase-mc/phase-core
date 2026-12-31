package dev.phasecore.mixin;

//? if >=1.21 {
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
    //? if >=1.21.4 {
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
//?} else {
/*import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import dev.phasecore.ui.render.FontRaster;
import dev.phasecore.ui.render.StbFace;
import org.lwjgl.stb.STBTTFontinfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/^* Phase faces get the size, the baseline and the whole-pixel advances that newer versions of the game give them. ^/
@Mixin(TrueTypeGlyphProvider.class)
public abstract class TrueTypeFontMixin implements StbFace {
    @Shadow
    private STBTTFontinfo font;
    @Shadow
    @Final
    @Mutable
    float pointScale;
    @Shadow
    @Final
    @Mutable
    float ascent;
    @Shadow
    @Final
    float oversample;

    @Unique
    private float phasecore$scaleY;

    @Override
    public void phasecore$use(float size) {
        Scale scale = Scale.of(font, size * oversample);
        pointScale = scale.x();
        phasecore$scaleY = scale.y();
        ascent = BASELINE * oversample;
        FontRaster.register(font.address());
        SCALES.put(font.address(), scale.y());
    }

    @ModifyVariable(method = "getGlyph", at = @At("STORE"), ordinal = 0)
    private float phasecore$wholeAdvance(float advance) {
        return phasecore$scaleY > 0f ? FontRaster.advance(advance) : advance;
    }

    @ModifyArg(method = "getGlyph", index = 3, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/stb/STBTruetype;stbtt_GetGlyphBitmapBoxSubpixel(Lorg/lwjgl/stb/STBTTFontinfo;IFFFFLjava/nio/IntBuffer;Ljava/nio/IntBuffer;Ljava/nio/IntBuffer;Ljava/nio/IntBuffer;)V"))
    private float phasecore$height(float scale) {
        return phasecore$scaleY > 0f ? phasecore$scaleY : scale;
    }

    /^* The game adds the space left of a glyph to a box that already has it, so narrow signs in a wide cell drift right. ^/
    @ModifyArg(method = "getGlyph", index = 6, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/font/TrueTypeGlyphProvider$Glyph;<init>(Lcom/mojang/blaze3d/font/TrueTypeGlyphProvider;IIIIFFI)V"))
    private float phasecore$bearing(float left) {
        return phasecore$scaleY > 0f ? 0f : left;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void phasecore$forgetFace(CallbackInfo ci) {
        if (font != null) {
            FontRaster.unregister(font.address());
            SCALES.remove(font.address());
        }
    }
}
*///?}
