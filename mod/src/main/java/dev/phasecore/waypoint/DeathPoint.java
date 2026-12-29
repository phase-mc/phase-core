package dev.phasecore.waypoint;

/** Where the player died last in a world. */
public record DeathPoint(int x, int y, int z, String dimension, long time) {
}
