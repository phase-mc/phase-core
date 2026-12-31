package dev.phasecore.compat;

//? if >=1.21.5 {
import com.mojang.blaze3d.pipeline.RenderPipeline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells the shader mod which program of a shader pack draws a pipeline of our own; without it the shapes are missing under
 * a pack. Asked through the public API of that mod by reflection, nothing happens when it is not installed.
 */
final class ShaderPrograms {
    private static final Logger LOGGER = LoggerFactory.getLogger("phase-core");
    private static final String API = "net.irisshaders.iris.api.v0.";

    private ShaderPrograms() {
    }

    /** Flat colours, as the game's own debug shapes. */
    static RenderPipeline basic(RenderPipeline pipeline) {
        return assign(pipeline, "BASIC");
    }

    private static RenderPipeline assign(RenderPipeline pipeline, String program) {
        try {
            ClassLoader loader = ShaderPrograms.class.getClassLoader();
            Class<?> api = Class.forName(API + "IrisApi", false, loader);
            Class<?> programs = Class.forName(API + "IrisProgram", true, loader);
            api.getMethod("assignPipeline", RenderPipeline.class, programs)
                    .invoke(api.getMethod("getInstance").invoke(null), pipeline, programs.getField(program).get(null));
        } catch (ClassNotFoundException e) {
            // no shader mod
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            LOGGER.warn("Phase Core: marks in the world may be missing under a shader pack: {}", e.toString());
        }
        return pipeline;
    }
}
//?}
