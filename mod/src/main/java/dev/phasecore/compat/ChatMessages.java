package dev.phasecore.compat;

import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;

/** Chat messages in the shape of each game version. */
public final class ChatMessages {
    private ChatMessages() {
    }

    /** The same message with another text. */
    public static GuiMessage with(GuiMessage message, Component content) {
        //? if >=26.1 {
        /*return new GuiMessage(message.addedTime(), content, message.signature(), message.source(), message.tag());
        *///?} else {
        return new GuiMessage(message.addedTime(), content, message.signature(), message.tag());
        //?}
    }
}
