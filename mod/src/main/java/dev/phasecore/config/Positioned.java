package dev.phasecore.config;

/** Anything with a stored HUD position (HUD elements), kept free of game classes for tests. */
public interface Positioned {
    String id();

    HudPosition position();

    void setPosition(HudPosition position);

    HudPosition defaultPosition();

    default void resetPosition() {
        setPosition(defaultPosition());
    }
}
