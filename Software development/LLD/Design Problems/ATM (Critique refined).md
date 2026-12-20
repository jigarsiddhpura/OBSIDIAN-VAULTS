
## 1. Updated UML

### 1.1 Class diagram

```mermaid
classDiagram
    direction TB

    class Main {
        +main(String[] args) void
    }
    class ATM {
        -CashInventory inventory
        -BankGateway bank
        -DispenseStrategy dispenser
        -ATMStates states
        -ATMState state
        -Card currentCard
        -int pinAttempts
        +insertCard(Card card) Result
        +authenticatePin(String pin) Result
        +selectOperation(TransactionType type) Result
        +withdraw(int amount) Result
        +checkBalance() Result
        +exit() Result
        +reset() Result
    }
    class ATMState {
        <<abstract>>
        +insertCard(ATM atm, Card card) Result
        +authenticatePin(ATM atm, String pin) Result
        +selectOperation(ATM atm, TransactionType type) Result
        +withdraw(ATM atm, int amount) Result
        +checkBalance(ATM atm) Result
        +exit(ATM atm) Result
        +reset(ATM atm) Result
    }
    class ATMStates {
        +idle() ATMState
        +hasCard() ATMState
        +selectOperation() ATMState
        +cashWithdrawal() ATMState
        +checkBalance() ATMState
        +cardRetained() ATMState
    }
    class IdleState
    class HasCardState
    class SelectOperationState
    class CashWithdrawalState
    class CheckBalanceState
    class CardRetainedState

    class Card {
        <<record>>
        +String cardNumber
        +String expiryDate
    }
    class Result {
        <<record>>
        +boolean success
        +String message
    }
    class TransactionType {
        <<enumeration>>
        WITHDRAW
        BALANCE
    }

    class BankGateway {
        <<interface>>
        +verifyPin(String cardNumber, String pin) boolean
        +getBalance(String cardNumber) Optional~Integer~
        +debit(String cardNumber, int amount) boolean
        +credit(String cardNumber, int amount) void
        +blockCard(String cardNumber) void
    }
    class InMemoryBankGateway {
        +openAccount(String cardNumber, String pin, int openingBalance) void
    }

    class CashInventory {
        -Map~Integer, Integer~ notes
        +total() int
        +smallestDenomination() int
        +snapshot() Map~Integer, Integer~
        +commit(DispensePlan plan) boolean
    }
    class DispensePlan {
        <<record>>
        +Map~Integer, Integer~ notes
        +total() int
    }
    class DispenseStrategy {
        <<interface>>
        +plan(Map~Integer, Integer~ available, int amount) Optional~DispensePlan~
    }
    class ChainDispenseStrategy {
        -DenominationHandler head
    }
    class DenominationHandler {
        -int denomination
        -DenominationHandler next
        +plan(Map~Integer, Integer~ available, int remaining, Map~Integer, Integer~ acc) Optional~Map~
    }

    Main ..> ATM : constructs
    Main ..> InMemoryBankGateway : wires
    Main ..> ChainDispenseStrategy : wires
    Main ..> CashInventory : wires

    ATM --> ATMState : current state
    ATM *-- ATMStates : owns
    ATM --> BankGateway
    ATM --> DispenseStrategy
    ATM --> CashInventory
    ATM --> Card : session card

    ATMStates "1" *-- "6" ATMState : shared stateless singletons
    ATMState <|-- IdleState
    ATMState <|-- HasCardState
    ATMState <|-- SelectOperationState
    ATMState <|-- CashWithdrawalState
    ATMState <|-- CheckBalanceState
    ATMState <|-- CardRetainedState
    ATMState ..> Result : returns
    SelectOperationState ..> TransactionType : switches on
    CashWithdrawalState ..> DispensePlan : plans then commits

    BankGateway <|.. InMemoryBankGateway
    DispenseStrategy <|.. ChainDispenseStrategy
    ChainDispenseStrategy *-- DenominationHandler : head of chain
    DenominationHandler --> DenominationHandler : next
    DispenseStrategy ..> DispensePlan : returns
    CashInventory ..> DispensePlan : commit

    note for Main "Composition root. The only place that names concrete types."
    note for ATM "Session data lives here so states stay stateless. Public operations are synchronized. pinAttempts stays between 0 and 3."
    note for ATMState "Default behaviour of every operation is reject, returning a failed Result with no side effects."
    note for CashInventory "Total is derived from the notes, never stored. Counts are non-negative, denominations are positive."
    note for CashWithdrawalState "Amount must be positive and a multiple of the smallest denomination."
    note for ChainDispenseStrategy "Constructor requires each denomination to divide the next larger one, which keeps greedy correct."
    note for BankGateway "debit is an atomic check-and-debit. The ATM never holds balances or PINs."
    note for DenominationHandler "One class parameterised by denomination replaces three subclasses. Planning is pure."
```

### 1.2 State diagram

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> HasCard : insertCard
    HasCard --> HasCard : wrong PIN, attempts left
    HasCard --> SelectOperation : PIN verified by bank
    HasCard --> CardRetained : third wrong PIN
    HasCard --> Idle : exit
    SelectOperation --> CashWithdrawal : choose withdraw
    SelectOperation --> CheckBalance : choose balance
    SelectOperation --> Idle : exit
    CashWithdrawal --> CashWithdrawal : recoverable failure, retry
    CashWithdrawal --> Idle : dispensed or exit
    CheckBalance --> Idle : balance shown or exit
    CardRetained --> Idle : staff reset
```

### 1.3 Withdrawal sequence (plan, authorise, commit)

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant ATM
    participant CW as CashWithdrawalState
    participant INV as CashInventory
    participant STR as DispenseStrategy
    participant BANK as BankGateway

    U->>ATM: withdraw(2700)
    ATM->>CW: withdraw(atm, 2700)
    CW->>INV: smallestDenomination() and total()
    Note over CW: Boundary checks: positive, multiple of smallest note, ATM holds enough cash
    CW->>INV: snapshot()
    INV-->>CW: read-only copy
    CW->>STR: plan(snapshot, 2700)
    STR-->>CW: Optional DispensePlan
    Note over CW: Nothing mutated yet. Empty plan means reject with zero side effects.
    CW->>BANK: debit(card, 2700)
    BANK-->>CW: true (atomic check-and-debit)
    CW->>INV: commit(plan)
    alt inventory unchanged
        INV-->>CW: true
        CW-->>ATM: endSession, state is Idle
        ATM-->>U: Dispensed notes, collect cash and card
    else inventory changed since planning
        INV-->>CW: false
        CW->>BANK: credit(card, 2700) reversal
        CW-->>ATM: fail, state unchanged
    end
```

---

## 2. Updated code

> [!info] Layout One Java package `atm`, one file per heading. States and helpers are package-private; only the public API (`ATM`, `Result`, `Card`, `TransactionType`, `BankGateway`, `CashInventory`, `DispenseStrategy`, `ChainDispenseStrategy`, `DispensePlan`, `InMemoryBankGateway`, `Main`) is exposed.

### Domain & contracts

#### `Result.java`

```java
package atm;

/** Outcome of every ATM operation. Replaces printing + exceptions as the error channel. */
public record Result(boolean success, String message) {
    public static Result ok(String message)   { return new Result(true, message); }
    public static Result fail(String message) { return new Result(false, message); }
}
```

#### `Card.java`

```java
package atm;

/** Identifies the account holder only. No PIN, no CVV, no balance: the bank owns those. */
public record Card(String cardNumber, String expiryDate) { }
```

#### `TransactionType.java`

```java
package atm;

public enum TransactionType { WITHDRAW, BALANCE }
```

#### `BankGateway.java`

```java
package atm;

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
```

#### `InMemoryBankGateway.java`

```java
package atm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Demo/test double. A real bank stores salted PIN hashes (HSM) and a DB-backed ledger. */
public final class InMemoryBankGateway implements BankGateway {
    private record Account(String pin, AtomicInteger balance) { }

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final Set<String> blocked = ConcurrentHashMap.newKeySet();

    public void openAccount(String cardNumber, String pin, int openingBalance) {
        accounts.put(cardNumber, new Account(pin, new AtomicInteger(openingBalance)));
    }

    @Override
    public boolean verifyPin(String cardNumber, String pin) {
        Account account = accounts.get(cardNumber);
        if (account == null || blocked.contains(cardNumber) || pin == null) return false;
        // constant-time comparison: no timing side channel
        return MessageDigest.isEqual(account.pin().getBytes(StandardCharsets.UTF_8),
                                     pin.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Optional<Integer> getBalance(String cardNumber) {
        return Optional.ofNullable(accounts.get(cardNumber))
                       .filter(a -> !blocked.contains(cardNumber))
                       .map(a -> a.balance().get());
    }

    @Override
    public boolean debit(String cardNumber, int amount) {
        Account account = accounts.get(cardNumber);
        if (account == null || blocked.contains(cardNumber) || amount <= 0) return false;
        AtomicInteger balance = account.balance();
        int current;
        do {                                           // compare-and-set loop = atomic check-then-act
            current = balance.get();
            if (current < amount) return false;
        } while (!balance.compareAndSet(current, current - amount));
        return true;
    }

    @Override
    public void credit(String cardNumber, int amount) {
        Account account = accounts.get(cardNumber);
        if (account != null) account.balance().addAndGet(amount);
    }

    @Override
    public void blockCard(String cardNumber) { blocked.add(cardNumber); }
}
```

### Cash handling: plan, commit, Chain of Responsibility

#### `DispensePlan.java`

```java
package atm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable answer to "which notes would we hand out?". Nothing is mutated until commit. */
public record DispensePlan(Map<Integer, Integer> notes) {
    public DispensePlan {
        notes = Collections.unmodifiableMap(new LinkedHashMap<>(notes));   // defensive copy
    }

    public int total() {
        return notes.entrySet().stream().mapToInt(e -> e.getKey() * e.getValue()).sum();
    }
}
```

#### `CashInventory.java`

```java
package atm;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Single owner of the cash cassettes (Manager heuristic): a shared collection whose
 * invariant spans all entries. Total is DERIVED, never stored, so it cannot drift.
 */
public final class CashInventory {
    // final = reference immutability only. Contents change, so every access is synchronized.
    private final Map<Integer, Integer> notes = new TreeMap<>(Comparator.reverseOrder());

    public CashInventory(Map<Integer, Integer> initial) {
        if (initial.isEmpty()) throw new IllegalArgumentException("At least one denomination required");
        initial.forEach((denomination, count) -> {
            if (denomination <= 0 || count < 0) {
                throw new IllegalArgumentException("Invalid denomination/count: " + denomination + "/" + count);
            }
            notes.put(denomination, count);
        });
    }

    public synchronized int total() {
        return notes.entrySet().stream().mapToInt(e -> e.getKey() * e.getValue()).sum();
    }

    public synchronized int smallestDenomination() {
        return Collections.min(notes.keySet());
    }

    /** Read-only, descending-order copy. Strategies plan against this, never the live map. */
    public synchronized Map<Integer, Integer> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(notes));
    }

    /**
     * All-or-nothing. Re-validates under the lock, because the inventory may have changed
     * between plan() and commit() (optimistic concurrency).
     */
    public synchronized boolean commit(DispensePlan plan) {
        for (Map.Entry<Integer, Integer> e : plan.notes().entrySet()) {
            if (notes.getOrDefault(e.getKey(), 0) < e.getValue()) return false;   // validate first
        }
        plan.notes().forEach((denomination, count) -> notes.merge(denomination, -count, Integer::sum));
        return true;
    }
}
```

#### `DispenseStrategy.java`

```java
package atm;

import java.util.Map;
import java.util.Optional;

/** Named strategy for "how do we split an amount into notes?" (same move as AssignmentStrategy). */
public interface DispenseStrategy {
    /** Pure: no side effects. Empty means "cannot be dispensed exactly". */
    Optional<DispensePlan> plan(Map<Integer, Integer> available, int amount);
}
```

#### `DenominationHandler.java`

```java
package atm;

import java.util.Map;
import java.util.Optional;

/**
 * One link of the Chain of Responsibility. ONE class parameterised by denomination
 * replaces the three near-identical subclasses: adding a 200 note is configuration, not code.
 */
final class DenominationHandler {
    private final int denomination;
    private final DenominationHandler next;      // null only at the tail; callers never see it

    DenominationHandler(int denomination, DenominationHandler next) {
        this.denomination = denomination;
        this.next = next;
    }

    /** Pure planning: reads a snapshot, writes only into the caller-owned accumulator. */
    Optional<Map<Integer, Integer>> plan(Map<Integer, Integer> available, int remaining,
                                         Map<Integer, Integer> acc) {
        int take = Math.min(remaining / denomination, available.getOrDefault(denomination, 0));
        if (take > 0) acc.put(denomination, take);
        int left = remaining - take * denomination;
        if (left == 0) return Optional.of(acc);                       // fully served: chain stops
        return next == null ? Optional.empty() : next.plan(available, left, acc);   // forward leftover
    }
}
```

#### `ChainDispenseStrategy.java`

```java
package atm;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Greedy, largest-first dispensing implemented as a Chain of Responsibility. */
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
```

### State pattern

#### `ATMState.java`

```java
package atm;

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
```

#### `ATMStates.java`

```java
package atm;

/** Each state is created exactly once and shared: no allocation per transition. */
final class ATMStates {
    private final ATMState idle = new IdleState();
    private final ATMState hasCard = new HasCardState();
    private final ATMState selectOperation = new SelectOperationState();
    private final ATMState cashWithdrawal = new CashWithdrawalState();
    private final ATMState checkBalance = new CheckBalanceState();
    private final ATMState cardRetained = new CardRetainedState();

    ATMState idle()            { return idle; }
    ATMState hasCard()         { return hasCard; }
    ATMState selectOperation() { return selectOperation; }
    ATMState cashWithdrawal()  { return cashWithdrawal; }
    ATMState checkBalance()    { return checkBalance; }
    ATMState cardRetained()    { return cardRetained; }
}
```

#### `IdleState.java`

```java
package atm;

final class IdleState extends ATMState {
    @Override
    Result insertCard(ATM atm, Card card) {
        atm.startSession(card);
        atm.transitionTo(atm.states().hasCard());
        return Result.ok("Card accepted. Enter PIN.");
    }
}
```

#### `HasCardState.java`

```java
package atm;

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
```

#### `SelectOperationState.java`

```java
package atm;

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
```

#### `CashWithdrawalState.java`

```java
package atm;

import java.util.Optional;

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
```

#### `CheckBalanceState.java`

```java
package atm;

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
```

#### `CardRetainedState.java`

```java
package atm;

/** Terminal: every customer operation is rejected by the base class. Only staff can reset. */
final class CardRetainedState extends ATMState {
    @Override
    Result reset(ATM atm) {
        atm.endSession();
        return Result.ok("Serviced. ATM back in service.");
    }
}
```

### Context & composition root

#### `ATM.java`

```java
package atm;

import java.util.Objects;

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
```

#### `Main.java`

```java
package atm;

import java.util.List;
import java.util.Map;

/** Composition root: the ONLY place that knows concrete types. */
public final class Main {
    public static void main(String[] args) {
        InMemoryBankGateway bank = new InMemoryBankGateway();
        bank.openAccount("4111-0001", "112211", 3000);

        CashInventory inventory = new CashInventory(Map.of(2000, 1, 500, 2, 100, 5));   // 3500
        ATM atm = new ATM(inventory, bank, new ChainDispenseStrategy(List.of(2000, 500, 100)));
        Card card = new Card("4111-0001", "12/29");

        System.out.println("== Session 1: retry PIN, bad amounts, then success ==");
        show("insertCard", atm.insertCard(card), atm);
        show("wrong PIN", atm.authenticatePin("000000"), atm);
        show("correct PIN", atm.authenticatePin("112211"), atm);
        show("select withdraw", atm.selectOperation(TransactionType.WITHDRAW), atm);
        show("withdraw 150", atm.withdraw(150), atm);        // not a multiple of 100
        show("withdraw 1700", atm.withdraw(1700), atm);      // passes both balances, but these notes cannot make 1700
        System.out.println("   cash still " + atm.cashAvailable() + ", account " + bank.getBalance("4111-0001").orElseThrow());
        show("withdraw 2700", atm.withdraw(2700), atm);
        System.out.println("   cash now " + atm.cashAvailable() + ", account " + bank.getBalance("4111-0001").orElseThrow());

        System.out.println("== Session 2: three wrong PINs retain the card ==");
        show("insertCard", atm.insertCard(card), atm);
        show("wrong PIN 1", atm.authenticatePin("1"), atm);
        show("wrong PIN 2", atm.authenticatePin("2"), atm);
        show("wrong PIN 3", atm.authenticatePin("3"), atm);
        show("insertCard", atm.insertCard(card), atm);       // rejected: terminal state
        show("staff reset", atm.reset(), atm);
    }

    private static void show(String step, Result r, ATM atm) {
        System.out.printf("%-16s -> %-4s %-62s [state=%s]%n",
            step, r.success() ? "OK" : "FAIL", r.message(), atm.currentStateName());
    }
}
```

### Verified output

```text
== Session 1: retry PIN, bad amounts, then success ==
insertCard       -> OK   Card accepted. Enter PIN.                                      [state=HasCardState]
wrong PIN        -> FAIL Wrong PIN. 2 attempt(s) left.                                  [state=HasCardState]
correct PIN      -> OK   PIN accepted. Choose an operation.                             [state=SelectOperationState]
select withdraw  -> OK   Enter amount.                                                  [state=CashWithdrawalState]
withdraw 150     -> FAIL Amount must be a positive multiple of 100                      [state=CashWithdrawalState]
withdraw 1700    -> FAIL ATM cannot dispense 1700 with the notes it holds               [state=CashWithdrawalState]
   cash still 3500, account 3000
withdraw 2700    -> OK   Dispensed {2000=1, 500=1, 100=2}. Collect cash and card.       [state=IdleState]
   cash now 800, account 300
== Session 2: three wrong PINs retain the card ==
insertCard       -> OK   Card accepted. Enter PIN.                                      [state=HasCardState]
wrong PIN 1      -> FAIL Wrong PIN. 2 attempt(s) left.                                  [state=HasCardState]
wrong PIN 2      -> FAIL Wrong PIN. 1 attempt(s) left.                                  [state=HasCardState]
wrong PIN 3      -> FAIL Too many wrong PINs. Card retained.                            [state=CardRetainedState]
insertCard       -> FAIL insertCard is not allowed in CardRetainedState                 [state=CardRetainedState]
staff reset      -> OK   Serviced. ATM back in service.                                 [state=IdleState]
```