package dev.phasecore.waypoint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Marks and the last death of one world. Free of game classes, so it is unit tested. */
public final class WaypointList {
    /** More would only cover the view; nobody places this many by hand. */
    public static final int MAX = 200;

    private final List<Waypoint> marks = new ArrayList<>();
    private DeathPoint death;
    private int version;

    /** Grows with every change, so whoever draws the marks knows when to rebuild. */
    public int version() {
        return version;
    }

    public List<Waypoint> marks() {
        return Collections.unmodifiableList(marks);
    }

    public DeathPoint death() {
        return death;
    }

    public boolean isEmpty() {
        return marks.isEmpty() && death == null;
    }

    /** False when the list is full. */
    public boolean add(Waypoint mark) {
        return insert(marks.size(), mark);
    }

    /** Puts a removed mark back where it was. */
    public boolean insert(int index, Waypoint mark) {
        if (marks.size() >= MAX) {
            return false;
        }
        marks.add(Math.max(0, Math.min(index, marks.size())), mark);
        version++;
        return true;
    }

    /** Replaces exactly this mark; false when it is gone already. */
    public boolean replace(Waypoint old, Waypoint next) {
        int i = index(old);
        if (i < 0) {
            return false;
        }
        marks.set(i, next);
        version++;
        return true;
    }

    /** The place in the list the mark had, or -1. */
    public int remove(Waypoint mark) {
        int i = index(mark);
        if (i >= 0) {
            marks.remove(i);
            version++;
        }
        return i;
    }

    /** By identity: two marks may be equal in everything. */
    private int index(Waypoint mark) {
        for (int i = 0; i < marks.size(); i++) {
            if (marks.get(i) == mark) {
                return i;
            }
        }
        return -1;
    }

    public void setDeath(DeathPoint point) {
        if (death != point) {
            death = point;
            version++;
        }
    }

    /** The smallest free number for "Mark N", where {@code pattern} holds {@code %s} in the place of the number. */
    public int nextNumber(String pattern) {
        for (int n = 1; ; n++) {
            String name = pattern.replace("%s", Integer.toString(n));
            boolean taken = false;
            for (Waypoint m : marks) {
                taken |= m.name().equalsIgnoreCase(name);
            }
            if (!taken) {
                return n;
            }
        }
    }
}
