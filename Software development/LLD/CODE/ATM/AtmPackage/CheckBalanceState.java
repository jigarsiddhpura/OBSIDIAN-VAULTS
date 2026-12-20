package AtmPackage;

import java.util.Optional;

final class CheckBalanceState extends ATMState {
    @Override
    Result checkBalance(ATM atm) {
        Optional<Integer> balance = atm.bank().getBalance(atm.currentCard().cardNumber());
        if (balance.isEmpty()) return Result.fail("Account unavailable");
        atm.endSession();
        return Result.ok("Balance: " + balance.get());
    }

    @Override
    Result exit(ATM atm) {
        atm.endSession();
        return Result.ok("Card returned.");
    }
}