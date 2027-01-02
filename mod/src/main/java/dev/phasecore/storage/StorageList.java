package dev.phasecore.storage;

import dev.phasecore.search.SearchText;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/** The remembered containers of one world, the one seen last at the end. */
public final class StorageList {
    /** Past this the container not seen for the longest time is forgotten. */
    public static final int MAX = 2000;

    /** A container with something of the query in it: the kinds that matched, the best one first. */
    public record Hit(Storage storage, List<StoredItem> items) {
        /** How many pieces of the best match lie there, in boxes too. */
        public int count() {
            int n = 0;
            for (StoredItem item : items) {
                if (item.id().equals(items.get(0).id()) && Objects.equals(item.name(), items.get(0).name())) {
                    n += item.count();
                }
            }
            return n;
        }

        /** The box the best match lies in, null when it lies right in the container. */
        public String box() {
            return items.get(0).box();
        }

        /** Whether the best match lies in more than one place of the container. */
        public boolean spread() {
            return items.stream().anyMatch(item -> item.id().equals(items.get(0).id())
                    && Objects.equals(item.name(), items.get(0).name()) && !Objects.equals(item.box(), items.get(0).box()));
        }
    }

    private final List<Storage> all = new ArrayList<>();
    private int version;

    public List<Storage> all() {
        return Collections.unmodifiableList(all);
    }

    /** Grows with every change. */
    public int version() {
        return version;
    }

    public boolean isEmpty() {
        return all.isEmpty();
    }

    /** Remembers what was seen now instead of what was there before; an empty container is remembered too. */
    public void put(Storage storage) {
        all.removeIf(storage::replaces);
        all.add(storage);
        if (all.size() > MAX) {
            all.subList(0, all.size() - MAX).clear();
        }
        version++;
    }

    public boolean remove(Collection<Storage> gone) {
        boolean changed = all.removeAll(List.copyOf(gone));
        if (changed) {
            version++;
        }
        return changed;
    }

    /** Puts forgotten containers back, except where a newer one is known by now. */
    public void restore(List<Storage> forgotten) {
        List<Storage> back = new ArrayList<>();
        for (Storage old : forgotten) {
            if (all.stream().noneMatch(now -> now.replaces(old) || old.replaces(now))) {
                back.add(old);
            }
        }
        all.addAll(0, back);
        if (all.size() > MAX) {
            all.subList(0, all.size() - MAX).clear();
        }
        version++;
    }

    public Storage at(Storage.Spot spot, String dimension) {
        for (Storage s : all) {
            if (s.covers(spot, dimension)) {
                return s;
            }
        }
        return null;
    }

    /**
     * Containers that hold something of the query, in the order they were seen.
     *
     * @param typed    the query as it was typed: a name that is or starts with it goes first
     * @param shown    leaves out containers that are not to be looked through
     * @param itemName the usual name of an item in the language of the game now: the texts keep the one of their day
     */
    public List<Hit> find(SearchText query, String typed, Predicate<Storage> shown, Function<String, String> itemName) {
        List<Hit> hits = new ArrayList<>();
        if (query.isEmpty()) {
            return hits;
        }
        String start = SearchText.normalize(typed).strip();
        Map<String, String> names = new HashMap<>();
        Function<StoredItem, String> name = item -> item.name() != null ? SearchText.normalize(item.name())
                : names.computeIfAbsent(item.id(), id -> SearchText.normalize(itemName.apply(id)));
        Comparator<StoredItem> best = Comparator.comparingInt((StoredItem item) -> {
            String n = name.apply(item);
            return n.equals(start) ? 0 : n.startsWith(start) ? 1 : 2;
        }).thenComparingInt(item -> -item.count());
        for (Storage s : all) {
            List<StoredItem> named = new ArrayList<>();
            List<StoredItem> other = new ArrayList<>();
            for (StoredItem item : s.items()) {
                if (query.matches(name.apply(item))) {
                    named.add(item);
                } else if (query.matches(name.apply(item) + "\n" + item.text())) {
                    other.add(item);
                }
            }
            if (named.isEmpty() && other.isEmpty() || !shown.test(s)) {
                continue;
            }
            named.sort(best);
            named.addAll(other);
            hits.add(new Hit(s, List.copyOf(named)));
        }
        return hits;
    }
}
