package AtmPackage;

import java.util.Objects;

import Bank.BankGateway;
import Dispense.CashInventory;
import Dispense.DispenseStrategy;
import Enum.TransactionType;
import Record.Card;

/**
 * Context. Holds session data and collaborators; delegates every call to the current state
 * with ZERO branching on state. Public operations are synchronized so check-then-act
 * transitions are atomic (volatile alone gives visibility, not mutual exclusion). A session
 * timeout watchdog can safely call exit() from another thread.
 */
public final class ATM {
    static final int MAX_PIN_ATTEMPTS = 3;

    private final CashInventory inventory;
    private final BankGateway bank;
    private final DispenseStrategy dispenser;
    private final ATMStates states = new ATMStates();

    // Session data lives in the context so the states can stay stateless singletons.
    private ATMState state = states.idle();       // guarded by 'this'
    private Card currentCard;
    private int pinAttempts;

    public ATM(CashInventory inventory, BankGateway bank, DispenseStrategy dispenser) {
        this.inventory = Objects.requireNonNull(inventory);
        this.bank = Objects.requireNonNull(bank);
        this.dispenser = Objects.requireNonNull(dispenser);
    }

    public synchronized Result insertCard(Card card) {
        return state.insertCard(this, Objects.requireNonNull(card));
    }
    public synchronized Result authenticatePin(String pin)           { return state.authenticatePin(this, pin); }
    public synchronized Result selectOperation(TransactionType type) { return state.selectOperation(this, Objects.requireNonNull(type)); }
    public synchronized Result withdraw(int amount)                  { return state.withdraw(this, amount); }
    public synchronized Result checkBalance()                        { return state.checkBalance(this); }
    public synchronized Result exit()                                { return state.exit(this); }
    public synchronized Result reset()                               { return state.reset(this); }

    public synchronized String currentStateName() { return state.getClass().getSimpleName(); }
    public int cashAvailable()                    { return inventory.total(); }

    // ---- package-private API used by the states ----
    ATMStates states()            { return states; }
    CashInventory inventory()     { return inventory; }
    BankGateway bank()            { return bank; }
    DispenseStrategy dispenser()  { return dispenser; }

    Card currentCard() {
        if (currentCard == null) throw new IllegalStateException("No card in session");
        return currentCard;
    }
    void transitionTo(ATMState next) { this.state = next; }
    void startSession(Card card)     { this.currentCard = card; this.pinAttempts = 0; }
    void endSession()                { this.currentCard = null; this.pinAttempts = 0; this.state = states.idle(); }
    void retainCard()                { this.currentCard = null; this.pinAttempts = 0; this.state = states.cardRetained(); }
    int recordFailedPin()            { return ++pinAttempts; }
    void resetPinAttempts()          { this.pinAttempts = 0; }
}