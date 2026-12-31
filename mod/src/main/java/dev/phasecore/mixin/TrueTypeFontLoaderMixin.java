package dev.phasecore.mixin;

//? if >=1.21 {
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import dev.phasecore.ui.render.FontRaster;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the faces loaded from phase-core: font files, so only Phase text gets the Phase rasterization. */
@Mixin(TrueTypeGlyphProviderDefinition.class)
public abstract class TrueTypeFontLoaderMixin {
    @Inject(method = "load", at = @At("RETURN"))
    private void phasecore$markFace(ResourceManager resourceManager, CallbackInfoReturnable<GlyphProvider> cir) {
        if (!(cir.getReturnValue() instanceof TrueTypeGlyphProvider font)) {
            return;
        }
        FT_Face face = ((TrueTypeFontAccessor) font).phasecore$face();
        if (face == null) {
            return;
        }
        if ("phase-core".equals(((TrueTypeGlyphProviderDefinition) (Object) this).location().getNamespace())) {
            FontRaster.register(face.address());
        } else {
            FontRaster.unregister(face.address());
        }
    }
}
//?} else {
/*import com.mojang.blaze3d.font.GlyphProvider;
import dev.phasecore.ui.render.StbFace;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/^* Marks the faces that come from Phase font files. ^/
@Mixin(TrueTypeGlyphProviderDefinition.class)
public abstract class TrueTypeFontLoaderMixin {
    @Inject(method = "load", at = @At("RETURN"))
    private void phasecore$markFace(ResourceManager resourceManager, CallbackInfoReturnable<GlyphProvider> cir) {
        TrueTypeGlyphProviderDefinition self = (TrueTypeGlyphProviderDefinition) (Object) this;
        if (cir.getReturnValue() instanceof StbFace face && "phase-core".equals(self.location().getNamespace())) {
            face.phasecore$use(self.size());
        }
    }
}
*///?}
