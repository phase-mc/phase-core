package dev.phasecore.mixin;

import dev.phasecore.chat.ChatStamp;
import net.minecraft.client.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** A message remembers when it came: the game itself counts ticks only, and those stand still with the game. */
@Mixin(GuiMessage.class)
public abstract class GuiMessageMixin implements ChatStamp {
    @Unique
    private final long phasecore$time = System.currentTimeMillis();
    @Unique
    private int phasecore$repeats = 1;

    @Override
    public long phasecore$time() {
        return phasecore$time;
    }

    @Override
    public int phasecore$repeats() {
        return phasecore$repeats;
    }

    @Override
    public void phasecore$setRepeats(int repeats) {
        phasecore$repeats = repeats;
    }
}
