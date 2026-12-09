package dev.solmara.questkeeper.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

public record QuestMove(UUID source, UUID anchor, boolean after) {
    /** Replaces the slots belonging to one list, keeping the positions of all other groups. */
    public <T> LinkedHashMap<UUID, T> apply(LinkedHashMap<UUID, T> current, Predicate<T> inGroup) {
        List<Map.Entry<UUID, T>> group = new ArrayList<>();
        int from = -1;
        int target = -1;
        for (var entry : current.entrySet()) {
            if (inGroup.test(entry.getValue())) {
                if (entry.getKey().equals(source)) from = group.size();
                if (entry.getKey().equals(anchor)) target = group.size();
                group.add(entry);
            }
        }
        if (from < 0 || target < 0 || from == target) return current;
        int destination = target + (after ? 1 : 0) - (from < target ? 1 : 0);
        if (from == destination) return current;
        group.add(destination, group.remove(from));
        var reordered = new LinkedHashMap<UUID, T>();
        var rows = group.iterator();
        for (var entry : current.entrySet()) {
            var next = inGroup.test(entry.getValue()) ? rows.next() : entry;
            reordered.put(next.getKey(), next.getValue());
        }
        return reordered;
    }
}
