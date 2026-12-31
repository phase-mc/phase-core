package dev.phasecore.chat;

/** What the client remembers about a chat message besides its text: when it came and how many times in a row. */
public interface ChatStamp {
    /** Milliseconds since 1970 on this computer's clock. */
    long phasecore$time();

    int phasecore$repeats();

    void phasecore$setRepeats(int repeats);
}
