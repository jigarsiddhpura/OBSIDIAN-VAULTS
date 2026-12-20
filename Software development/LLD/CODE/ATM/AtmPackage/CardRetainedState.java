package AtmPackage;

/** Terminal: every customer operation is rejected by the base class. Only staff can reset. */
final class CardRetainedState extends ATMState {
    @Override
    Result reset(ATM atm) {
        atm.endSession();
        return Result.ok("Serviced. ATM back in service.");
    }
}