package Record;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable answer to "which notes would we hand out?". Nothing is mutated until commit. */
public record DispensePlan(Map<Integer, Integer> notes) {
    public DispensePlan {
        notes = Collections.unmodifiableMap(new LinkedHashMap<>(notes));   // defensive copy
    }

    public int total() {
        return notes.entrySet().stream().mapToInt(e -> e.getKey() * e.getValue()).sum();
    }
}