package AtmPackage;
import java.util.Optional;

import Record.DispensePlan;

final class CashWithdrawalState extends ATMState {
    /**
     * plan (pure) -> validate -> authorise at bank (atomic) -> commit inventory (all-or-nothing)
     * -> compensate if commit fails. Recoverable failures keep the state so the user can retry.
     */
    @Override
    Result withdraw(ATM atm, int amount) {
        int smallest = atm.inventory().smallestDenomination();
        if (amount <= 0 || amount % smallest != 0) {
            return Result.fail("Amount must be a positive multiple of " + smallest);
        }
        if (atm.inventory().total() < amount) {
            return Result.fail("Insufficient cash in ATM");
        }
        Optional<DispensePlan> plan = atm.dispenser().plan(atm.inventory().snapshot(), amount);
        if (plan.isEmpty()) {
            return Result.fail("ATM cannot dispense " + amount + " with the notes it holds");
        }
        String cardNumber = atm.currentCard().cardNumber();
        if (!atm.bank().debit(cardNumber, amount)) {              // atomic check-and-debit
            return Result.fail("Insufficient funds in account");
        }
        if (!atm.inventory().commit(plan.get())) {                // inventory changed since planning
            atm.bank().credit(cardNumber, amount);                // compensating reversal
            return Result.fail("ATM cash changed during the transaction. Please retry.");
        }
        atm.endSession();
        return Result.ok("Dispensed " + plan.get().notes() + ". Collect cash and card.");
    }

    @Override
    Result exit(ATM atm) {
        atm.endSession();
        return Result.ok("Card returned.");
    }
}