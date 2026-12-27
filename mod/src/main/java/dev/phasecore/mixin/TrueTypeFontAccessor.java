package dev.phasecore.mixin;

import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The FreeType face of a TTF font, to recognise the Phase faces (see FontRaster). */
@Mixin(TrueTypeGlyphProvider.class)
public interface TrueTypeFontAccessor {
    @Accessor("face")
    FT_Face phasecore$face();
}
