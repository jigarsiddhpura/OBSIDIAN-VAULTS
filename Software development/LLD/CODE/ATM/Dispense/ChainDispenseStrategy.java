package Dispense;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import Record.DispensePlan;

/** Greedy, largest-first dispensing implemented as a Chain of Responsibility (COR). */
public final class ChainDispenseStrategy implements DispenseStrategy {
    private final DenominationHandler head;

    public ChainDispenseStrategy(List<Integer> denominations) {
        List<Integer> sorted = denominations.stream().sorted(Comparator.reverseOrder()).toList();
        // Greedy is only guaranteed correct when each denomination divides the next larger one.
        for (int i = 0; i < sorted.size() - 1; i++) {
            if (sorted.get(i) % sorted.get(i + 1) != 0) {
                throw new IllegalArgumentException(
                    "Greedy chain unsafe for " + sorted + ": use a different DispenseStrategy");
            }
        }
        DenominationHandler next = null;
        for (int i = sorted.size() - 1; i >= 0; i--) {          // build tail -> head
            next = new DenominationHandler(sorted.get(i), next);
        }
        this.head = Objects.requireNonNull(next, "At least one denomination required");
    }

    @Override
    public Optional<DispensePlan> plan(Map<Integer, Integer> available, int amount) {
        return head.plan(available, amount, new LinkedHashMap<>()).map(DispensePlan::new);
    }
}