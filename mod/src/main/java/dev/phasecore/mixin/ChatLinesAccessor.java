package dev.phasecore.mixin;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The lines the chat shows, for the count of found messages. */
@Mixin(ChatComponent.class)
public interface ChatLinesAccessor {
    @Accessor("trimmedMessages")
    List<GuiMessage.Line> phasecore$lines();
}
