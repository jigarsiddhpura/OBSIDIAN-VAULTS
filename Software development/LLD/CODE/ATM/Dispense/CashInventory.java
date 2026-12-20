package Dispense;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import Record.DispensePlan;

/**
 * Single owner of the cash cassettes (Manager heuristic): a shared collection whose
 * invariant spans all entries. Total is DERIVED, never stored, so it cannot drift.
 */
public final class CashInventory {
    // final = reference immutability only. Contents change, so every access is synchronized.
    private final Map<Integer, Integer> notes = new TreeMap<>(Comparator.reverseOrder());

    public CashInventory(Map<Integer, Integer> initial) {
        if (initial.isEmpty()) throw new IllegalArgumentException("At least one denomination required");
        initial.forEach((denomination, count) -> {
            if (denomination <= 0 || count < 0) {
                throw new IllegalArgumentException("Invalid denomination/count: " + denomination + "/" + count);
            }
            notes.put(denomination, count);
        });
    }

    public synchronized int total() {
        return notes.entrySet().stream().mapToInt(e -> e.getKey() * e.getValue()).sum();
    }

    public synchronized int smallestDenomination() {
        return Collections.min(notes.keySet());
    }

    /** Read-only, descending-order copy. Strategies plan against this, never the live map. */
    public synchronized Map<Integer, Integer> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(notes));
    }

    /**
     * All-or-nothing. Re-validates under the lock, because the inventory may have changed
     * between plan() and commit() (optimistic concurrency).
     */
    public synchronized boolean commit(DispensePlan plan) {
        for (Map.Entry<Integer, Integer> e : plan.notes().entrySet()) {
            if (notes.getOrDefault(e.getKey(), 0) < e.getValue()) return false;   // validate first
        }
        plan.notes().forEach((denomination, count) -> notes.merge(denomination, -count, Integer::sum));
        return true;
    }
}