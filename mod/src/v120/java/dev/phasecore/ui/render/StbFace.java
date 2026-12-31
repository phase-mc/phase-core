package dev.phasecore.ui.render;

//? if <1.21 {
/*import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/^*
 * A font file as the game reads it before 1.20.5: with stb_truetype, which measures a font by its line height and knows no
 * hinting. A Phase face is measured by its em size, as in newer versions, so the same text takes the same room.
 ^/
public interface StbFace {
    /^* The game puts the top of a line ten texels above the baseline of a font file, and three of them are its own padding. ^/
    float BASELINE = 10f;
    /^* Vertical scale of the glyphs by the address of the font. ^/
    Map<Long, Float> SCALES = new ConcurrentHashMap<>();

    void phasecore$use(float size);

    /^* The horizontal scale keeps the shapes; the vertical one rounds the height of small letters to whole pixels. ^/
    record Scale(float x, float y) {
        public static Scale of(STBTTFontinfo font, float size) {
            float scale = STBTruetype.stbtt_ScaleForMappingEmToPixels(font, size);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer box = stack.mallocInt(4);
                IntBuffer top = box.slice(3, 1);
                if (!STBTruetype.stbtt_GetCodepointBox(font, 'x', box.slice(0, 1), box.slice(1, 1), box.slice(2, 1), top) || top.get(0) <= 0) {
                    return new Scale(scale, scale);
                }
                return new Scale(scale, whole(top.get(0), scale));
            }
        }

        static float whole(int height, float scale) {
            return Math.max(1, Math.round(height * scale)) / (float) height;
        }
    }
}
*///?}
