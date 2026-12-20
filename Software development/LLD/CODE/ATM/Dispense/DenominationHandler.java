package Dispense;

import java.util.Map;
import java.util.Optional;

/**
 * One link of the Chain of Responsibility. ONE class parameterised by denomination
 * replaces the three near-identical subclasses: adding a 200 note is configuration, not code.
 */
final class DenominationHandler {
    private final int denomination;
    private final DenominationHandler next;      // null only at the tail; callers never see it

    DenominationHandler(int denomination, DenominationHandler next) {
        this.denomination = denomination;
        this.next = next;
    }

    /** Pure planning: reads a snapshot, writes only into the caller-owned accumulator. */
    Optional<Map<Integer, Integer>> plan(Map<Integer, Integer> available, int remaining, Map<Integer, Integer> acc) {
        int take = Math.min(remaining / denomination, available.getOrDefault(denomination, 0));
        if (take > 0) acc.put(denomination, take);
        int left = remaining - take * denomination;
        if (left == 0) return Optional.of(acc);                       // fully served: chain stops
        return next == null ? Optional.empty() : next.plan(available, left, acc);   // forward leftover
    }
}