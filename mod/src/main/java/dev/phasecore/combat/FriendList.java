package dev.phasecore.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * The player's friends, by name with the UUID when the game knew it. Free of game classes, so it is unit tested.
 * Names compare without case; a known UUID wins over the name, so a renamed friend stays a friend.
 */
public final class FriendList {
    /** More would only slow the lookups down; nobody marks this many people by hand. */
    public static final int MAX = 200;
    public static final int MIN_NAME = 3;
    public static final int MAX_NAME = 16;

    /** One stored friend; the form of the config file. */
    public static final class Entry {
        public String name;
        /** Null when the friend was added by name only. */
        public String uuid;

        public Entry() {
        }

        public Entry(String name, String uuid) {
            this.name = name;
            this.uuid = uuid;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private Runnable onChange = () -> {
    };
    private int version;

    /** Called after every change (the config saves). */
    public void onChange(Runnable listener) {
        onChange = listener == null ? () -> {
        } : listener;
    }

    /** Grows with every change, so lists on screen know when to rebuild. */
    public int version() {
        return version;
    }

    /** A Minecraft name as friends.json allows it: Latin letters, digits and underscores, 3 to 16 of them. */
    public static boolean validName(String name) {
        if (name == null || name.length() < MIN_NAME || name.length() > MAX_NAME) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_')) {
                return false;
            }
        }
        return true;
    }

    /** A UUID in its usual text form, or null. */
    static String cleanUuid(String uuid) {
        if (uuid == null) {
            return null;
        }
        try {
            return UUID.fromString(uuid.trim()).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Replaces the list with stored entries, dropping broken ones and repeats (a name twice, in any case, or a UUID). */
    public void load(List<Entry> stored) {
        entries.clear();
        if (stored != null) {
            for (Entry e : stored) {
                String uuid = e == null ? null : cleanUuid(e.uuid);
                if (e != null && validName(e.name) && named(e.name) < 0 && find(null, uuid) < 0 && entries.size() < MAX) {
                    entries.add(new Entry(e.name, uuid));
                }
            }
        }
        version++;
    }

    /** Index of the entry with this name in any case, or -1. */
    private int named(String name) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).name.equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    /** A copy for the config file. */
    public List<Entry> export() {
        List<Entry> out = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            out.add(new Entry(e.name, e.uuid));
        }
        return out;
    }

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    public int size() {
        return entries.size();
    }

    private int find(String name, String uuid) {
        if (uuid != null) {
            for (int i = 0; i < entries.size(); i++) {
                if (uuid.equals(entries.get(i).uuid)) {
                    return i;
                }
            }
        }
        if (name != null) {
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                // a name stored with another UUID belongs to someone else now
                if (e.name.equalsIgnoreCase(name) && (uuid == null || e.uuid == null)) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Whether this player is a friend; looks the UUID up first, then the name. Allocates nothing. */
    public boolean contains(String name, UUID uuid) {
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (uuid != null && e.uuid != null) {
                if (e.uuid.equals(uuid.toString())) {
                    return true;
                }
            } else if (name != null && e.name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    public boolean contains(String name) {
        return contains(name, null);
    }

    /**
     * Adds a friend; a known one gets the UUID or the new name filled in. Returns false when the name is not a player
     * name or the list is full.
     */
    public boolean add(String name, UUID uuid) {
        if (!validName(name)) {
            return false;
        }
        String id = uuid == null ? null : uuid.toString();
        int at = find(name, id);
        if (at < 0 && id != null) {
            // the name belongs to someone else now: the entry follows the new holder, names never repeat
            at = named(name);
        }
        if (at >= 0) {
            Entry e = entries.get(at);
            boolean changed = !e.name.equals(name) || id != null && !id.equals(e.uuid);
            if (changed) {
                e.name = name;
                e.uuid = id != null ? id : e.uuid;
                // a renamed friend may carry a name another entry still had
                for (int i = entries.size() - 1; i >= 0; i--) {
                    if (entries.get(i) != e && entries.get(i).name.equalsIgnoreCase(name)) {
                        entries.remove(i);
                    }
                }
                changed();
            }
            return true;
        }
        if (entries.size() >= MAX) {
            return false;
        }
        entries.add(new Entry(name, id));
        changed();
        return true;
    }

    /** Removes by name (any case); returns whether someone was removed. */
    public boolean remove(String name) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).name.equalsIgnoreCase(name)) {
                entries.remove(i);
                changed();
                return true;
            }
        }
        return false;
    }

    /** Middle click: adds a stranger, removes a friend. Returns true when the player is a friend afterwards. */
    public boolean toggle(String name, UUID uuid) {
        if (contains(name, uuid)) {
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (uuid != null && uuid.toString().equals(e.uuid) || e.name.equalsIgnoreCase(name)) {
                    entries.remove(i);
                    changed();
                    break;
                }
            }
            return false;
        }
        return add(name, uuid);
    }

    private void changed() {
        version++;
        onChange.run();
    }
}
