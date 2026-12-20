package Bank;

import java.util.Optional;

/** The ATM is a CLIENT of the bank. It never holds balances or PINs. */
public interface BankGateway {
    boolean verifyPin(String cardNumber, String pin);
    Optional<Integer> getBalance(String cardNumber);

    /** Atomic check-and-debit: removes the check-then-act (TOCTOU) window. */
    boolean debit(String cardNumber, int amount);

    /** Reversal if the physical side fails after a successful debit. */
    void credit(String cardNumber, int amount);

    void blockCard(String cardNumber);
}