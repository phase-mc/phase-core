package dev.phasecore.search;

/** Where the search field stands, in GUI pixels. It never leaves the screen. */
public record SearchPlace(int x, int y, int width) {
    public static final int HEIGHT = 16;
    private static final int GAP = 4;
    private static final int EDGE = 2;
    private static final int MIN_WIDTH = 140;
    private static final int CHAT_WIDTH = 220;

    /** Above the window of a container; below it when there is no room above. */
    public static SearchPlace container(int left, int top, int width, int height, int screenWidth, int screenHeight) {
        int w = Math.min(Math.max(width, MIN_WIDTH), screenWidth - 2 * EDGE);
        int x = clamp(left + (width - w) / 2, screenWidth - w - EDGE);
        int y = top - HEIGHT - GAP;
        if (y < EDGE) {
            y = top + height + GAP;
        }
        return new SearchPlace(x, clamp(y, screenHeight - HEIGHT - EDGE), w);
    }

    /** Right above the input line of the chat. */
    public static SearchPlace chat(int screenWidth, int screenHeight) {
        return new SearchPlace(EDGE, clamp(screenHeight - 14 - HEIGHT - EDGE, screenHeight - HEIGHT - EDGE),
                Math.min(CHAT_WIDTH, screenWidth - 2 * EDGE));
    }

    private static int clamp(int v, int max) {
        return Math.max(EDGE, Math.min(v, max));
    }

    public boolean holds(double px, double py) {
        return px >= x && px < x + width && py >= y && py < y + HEIGHT;
    }
}
