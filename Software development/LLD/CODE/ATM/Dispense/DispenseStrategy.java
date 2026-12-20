package Dispense;

import java.util.Map;
import java.util.Optional;

import Record.DispensePlan;

/** Named strategy for "how do we split an amount into notes?" (same move as AssignmentStrategy). */
public interface DispenseStrategy {
    /** Pure: no side effects. Empty means "cannot be dispensed exactly". */
    Optional<DispensePlan> plan(Map<Integer, Integer> available, int amount);
}