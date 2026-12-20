package AtmPackage;

import Enum.TransactionType;
import Record.Card;

/**
 * Stateless state. Default behaviour = reject (returns a failed Result, changes nothing).
 * Concrete states override ONLY their valid operations. Always use @Override: a typo in a
 * signature would otherwise silently fall back to the reject default.
 */
abstract class ATMState {
    Result insertCard(ATM atm, Card card)                 { return reject("insertCard"); }
    Result authenticatePin(ATM atm, String pin)           { return reject("authenticatePin"); }
    Result selectOperation(ATM atm, TransactionType type) { return reject("selectOperation"); }
    Result withdraw(ATM atm, int amount)                  { return reject("withdraw"); }
    Result checkBalance(ATM atm)                          { return reject("checkBalance"); }
    Result exit(ATM atm)                                  { return reject("exit"); }
    Result reset(ATM atm)                                 { return reject("reset"); }   // staff only

    private Result reject(String operation) {
        return Result.fail(operation + " is not allowed in " + getClass().getSimpleName());
    }
}