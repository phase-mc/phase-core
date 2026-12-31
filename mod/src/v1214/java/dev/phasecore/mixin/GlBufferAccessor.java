package dev.phasecore.mixin;

//? if >=1.21.5 && <1.21.6 {
/*import com.mojang.blaze3d.opengl.GlBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/^* The number of a buffer: this Minecraft lets go of a buffer it has read without choosing it first. ^/
@Mixin(GlBuffer.class)
public interface GlBufferAccessor {
    @Accessor("handle")
    int phasecore$handle();
}
*///?}
