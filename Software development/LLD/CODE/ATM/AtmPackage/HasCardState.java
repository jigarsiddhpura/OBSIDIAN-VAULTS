package AtmPackage;

final class HasCardState extends ATMState {
    @Override
    Result authenticatePin(ATM atm, String pin) {
        String cardNumber = atm.currentCard().cardNumber();
        if (atm.bank().verifyPin(cardNumber, pin)) {              // the BANK verifies, not the ATM
            atm.resetPinAttempts();
            atm.transitionTo(atm.states().selectOperation());
            return Result.ok("PIN accepted. Choose an operation.");
        }
        int attempts = atm.recordFailedPin();
        if (attempts >= ATM.MAX_PIN_ATTEMPTS) {
            atm.bank().blockCard(cardNumber);
            atm.retainCard();                                      // terminal until staff reset
            return Result.fail("Too many wrong PINs. Card retained.");
        }
        return Result.fail("Wrong PIN. " + (ATM.MAX_PIN_ATTEMPTS - attempts) + " attempt(s) left.");
    }

    @Override
    Result exit(ATM atm) {
        atm.endSession();
        return Result.ok("Card returned.");
    }
}