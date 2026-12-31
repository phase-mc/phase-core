package dev.phasecore.module.impl;

import dev.phasecore.chat.ChatStamp;
import dev.phasecore.chat.Repeats;
import dev.phasecore.compat.ChatMessages;
import dev.phasecore.module.Module;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.module.setting.Setting;
import dev.phasecore.ui.core.Colors;
import dev.phasecore.ui.core.ThemeAccent;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * The chat with the time of every message, repeats in one line and a longer history. Only what this player sees
 * changes: the messages themselves, the log and what is sent to the server stay as they are.
 */
public final class ChatModule extends Module {
    private static final DateTimeFormatter MINUTES = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final BoolSetting time = add(new BoolSetting("chat_time", true));
    private final BoolSetting seconds = add(new BoolSetting("chat_seconds", false));
    private final BoolSetting stack = add(new BoolSetting("chat_stack", true));
    private final BoolSetting history = add(new BoolSetting("chat_history", true));

    public ChatModule() {
        super(ModuleIds.CHAT, ModuleCategory.INTERFACE, true);
        seconds.visibleWhen(time::on);
    }

    public boolean stacks() {
        return isActive() && stack.on();
    }

    /** How many messages and lines the chat keeps; {@code vanilla} is the game's own number. */
    public int limit(int vanilla) {
        return isActive() && history.on() ? Math.max(vanilla, Repeats.LONG) : vanilla;
    }

    /** {@code shown} as it is laid out, with the time and the count of {@code message}. */
    public GuiMessage decorated(GuiMessage message, GuiMessage shown) {
        if (!isActive()) {
            return shown;
        }
        ChatStamp stamp = (ChatStamp) (Object) message;
        int repeats = stamp.phasecore$repeats();
        // a blank line is the server's way to leave space
        boolean stamped = time.on() && !message.content().getString().isBlank();
        if (!stamped && repeats < 2) {
            return shown;
        }
        MutableComponent line = Component.empty();
        if (stamped) {
            line.append(Component.literal(clock(stamp.phasecore$time(), seconds.on(), ZoneId.systemDefault()) + " ").withStyle(plain(Colors.ASH)));
        }
        line.append(shown.content());
        if (repeats > 1) {
            line.append(Component.literal(" ×" + repeats).withStyle(plain(ThemeAccent.current())));
        }
        return ChatMessages.with(shown, line);
    }

    private static Style plain(int argb) {
        return Style.EMPTY.withColor(argb & 0xFFFFFF);
    }

    public static String clock(long millis, boolean withSeconds, ZoneId zone) {
        return (withSeconds ? SECONDS : MINUTES).format(Instant.ofEpochMilli(millis).atZone(zone));
    }

    /** The lines on screen follow a changed switch at once. */
    private static void rebuild() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.level != null) {
            client.gui.getChat().rescaleChat();
        }
    }

    @Override
    protected void onSettingChanged(Setting<?> setting) {
        rebuild();
    }

    @Override
    protected void onEnable() {
        rebuild();
    }

    @Override
    protected void onDisable() {
        rebuild();
    }
}
