package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.hud.Notices;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.os.ClipboardImage;
import dev.phasecore.policy.BlockReason;
import dev.phasecore.ui.render.Txt;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import org.lwjgl.glfw.GLFWNativeWin32;

import java.nio.file.Path;
import java.util.function.Consumer;

/** After F2: the picture goes to the clipboard, and a short notice stands in for the chat line. */
public final class ScreenshotsModule extends Module {
    private static final String SAVED = "screenshot.success";

    private final BoolSetting copy = add(new BoolSetting("shot_copy", true));
    private final BoolSetting chat = add(new BoolSetting("shot_chat", false));

    public ScreenshotsModule() {
        super(ModuleIds.SCREENSHOTS, ModuleCategory.UTILITIES, false);
        copy.setBlocked(ClipboardImage.supported() ? null : BlockReason.WINDOWS_ONLY);
    }

    /** Wraps the receiver of the game's own message, which comes from a worker thread once the file is written. */
    public Consumer<Text> watch(Consumer<Text> receiver) {
        return message -> {
            Path file = file(message);
            if (file == null) {
                receiver.accept(message);
                return;
            }
            MinecraftClient client = MinecraftClient.getInstance();
            boolean copied = copy.active() && ClipboardImage.copy(file, GLFWNativeWin32.glfwGetWin32Window(client.getWindow().getHandle()));
            if (chat.on()) {
                receiver.accept(message);
            }
            boolean failed = copy.active() && !copied;
            client.execute(() -> {
                if (failed) {
                    Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.shot.not_copied"), 2200);
                } else {
                    Features.island.screenshot(Txt.tr(copied ? "phase-core.shot.copied" : "phase-core.shot.saved"));
                }
            });
        };
    }

    /** The written file of a success message; null for a failure, which keeps its place in the chat. */
    public static Path file(Text message) {
        if (message.getContent() instanceof TranslatableTextContent content && content.getKey().equals(SAVED)
                && content.getArgs().length > 0 && content.getArgs()[0] instanceof Text name) {
            ClickEvent click = name.getStyle().getClickEvent();
            if (click != null && click.getAction() == ClickEvent.Action.OPEN_FILE) {
                return Path.of(click.getValue());
            }
        }
        return null;
    }
}
