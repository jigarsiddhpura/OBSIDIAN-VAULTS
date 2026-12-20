package AtmPackage;
import Enum.TransactionType;

final class SelectOperationState extends ATMState {
    @Override
    Result selectOperation(ATM atm, TransactionType type) {
        // Exhaustive switch: adding a TransactionType without a case is a COMPILE error.
        return switch (type) {
            case WITHDRAW -> {
                atm.transitionTo(atm.states().cashWithdrawal());
                yield Result.ok("Enter amount.");
            }
            case BALANCE -> {
                atm.transitionTo(atm.states().checkBalance());
                yield Result.ok("Balance selected.");
            }
        };
    }

    @Override
    Result exit(ATM atm) {
        atm.endSession();
        return Result.ok("Card returned.");
    }
}