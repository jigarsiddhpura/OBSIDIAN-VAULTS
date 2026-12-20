#chain-of-responsibility #state 


> [!tldr] An ATM is a **session lifecycle** (`Idle → HasCard → SelectOperation → <Operation> → Idle`) where **which operations are legal depends on the current mode** → that is the **State pattern**. Inside the _cash withdrawal_ operation, an amount must be **split across note denominations, largest first, each denomination serving what it can and forwarding the remainder** → that is **Chain of Responsibility (CoR)**. State is **always in scope**. CoR is **scope-dependent** — you only build it if the interviewer wants to see _how notes are dispensed_. Clarifying this scope **before** drawing anything is the senior move.

```text
 MACRO view  (State pattern  — the session lifecycle)

   [Idle] --insertCard--> [HasCard] --authenticatePin--> [SelectOperation] --select--> [CashWithdrawal] --done--> [Idle]
                                                                   |                         |
                                                                   |                         |  MICRO view (CoR — inside ONE state)
                                                                   |                         v
                                                                   |                  2000 --> 500 --> 100 --> null
                                                                   +--select--> [CheckBalance] --done--> [Idle]
```

---

## 1. How to _discover_ the two patterns (the thought process)

The video's core lesson is **not** "ATM uses State + CoR". It is _how you arrive there from the requirements_. Memorise the derivation, not the answer.

### 1.1 Signal for State: the operation × state matrix is sparse

Step 1 — list the operations the machine exposes (from the flow): `insertCard`, `authenticatePin`, `selectOperation`, `performOperation` (withdraw / balance / …), `exit/returnCard`.

Step 2 — ask: **"Can every operation be called at any time?"** No.

- In `Idle` you can _only_ insert a card. Authenticating a PIN with no card is meaningless.
- In `HasCard` you can _only_ authenticate the PIN (or cancel).
- And so on.

When the set of valid operations **changes with the object's mode**, and you'd otherwise write `if (state == X)` inside every method — that is the textbook State trigger.

> [!info] Why this matters The naive alternative is booleans (`hasCard`, `isAuthenticated`, `isOperationSelected`) plus `if/else` in every method. Three booleans = 8 combinations, of which only ~4 are legal. **State objects make illegal combinations unrepresentable.** You cannot be "authenticated with no card" because no such state class exists.

### 1.2 Signal for CoR: a request that _no single handler owns_

Take the _cash withdrawal_ operation and dive one level deeper. A ₹3000 request is not served by one "note box" — it is served by _whichever denominations can contribute_, in a fixed priority order, each passing on what it couldn't handle.

Signals that scream CoR:

- A request flows through **ordered handlers**.
- Each handler **decides** "can I (partially) serve this?".
- If not fully served, **forward the remainder** to the next.
- The **sender must not know** which handler(s) served it.
- Handlers should be **addable/removable/reorderable** without touching the others.

### 1.3 Pattern-recognition cheat table

|You observe in the requirements|Pattern|Why|
|---|---|---|
|Legal operations depend on object mode; transitions between modes|**State**|Behaviour is per-mode; mode switch = swap object|
|Request passes through ordered handlers; first (or each) capable one acts|**Chain of Responsibility**|Decouples sender from handlers; order is data|
|Interchangeable algorithm chosen from outside|Strategy → see [[Strategy Pattern]]|Same shape as State, different intent (see §5.6)|

---

## 2. Scope negotiation — _clarify before you design_

The video explicitly says: **"it depends upon the scope of the LLD — clarify with the interviewer."** This is the single most valuable interview habit in the whole video.

```mermaid
flowchart TD
    Q{"Interviewer: how deep is cash withdrawal?"}
    Q -->|"Just simulate it: atmBalance minus amount"| A["State pattern ONLY"]
    Q -->|"Show me how notes are dispensed"| B["State + Chain of Responsibility"]
    A --> A1["Withdraw = two subtractions, no denominations"]
    B --> B1["Model denominations + greedy dispense chain"]
```

> [!warning] Don't over-engineer unprompted If the interviewer is happy with `atmBalance -= amount`, building a denomination chain burns 15 minutes and signals poor scoping. If they say _"no no, I want to see how you dispense"_ — that is your cue for CoR. **State the assumption out loud and let them correct you.**

### 2.1 Requirements (MVP, as defined in the video)

|#|Requirement|Notes|
|---|---|---|
|F1|Insert card into an idle ATM|Only legal in `Idle`|
|F2|Authenticate PIN|Wrong PIN → return card, back to `Idle`|
|F3|Choose an operation|Supported in MVP: **cash withdrawal**, **check balance**|
|F4|Withdraw cash|Validate ATM cash **and** account balance; dispense notes (CoR if in scope)|
|F5|Display balance|Read-only|
|F6|Exit / return card from any card-holding state|Safety escape hatch|
|F7|Extensible: deposit, PIN change, …|Add a state class, don't edit existing ones|

### 2.2 Explicit assumptions (and _why_ each one is fine)

|Assumption|WHY it's acceptable|
|---|---|
|**One operation per session** — after any operation the card is returned and ATM goes to `Idle`; user re-inserts to do another|Removes a back-edge (`Operation → SelectOperation`) and keeps the lifecycle linear for the interview. Extension is a one-line change in the transition (see §13).|
|Three note denominations: **2000, 500, 100**|Enough to demonstrate chain behaviour; each divides the next, so greedy is safe (§10.6).|
|Withdrawal dispenses **largest notes first**|Real-world behaviour; minimises note count and dispense time.|
|PIN hard-coded on the `Card`|Demo shortcut only — **not** how real PIN verification works (§10.7).|
|Single ATM, single user at a time|A physical ATM serves one person; no concurrency _inside_ the machine (the bank is another story, §10.5).|
|Deposit and PIN change out of scope|MVP. State pattern makes adding them cheap — that _is_ the point.|

---

## 3. The lifecycle (flow)

### 3.1 Narrative

1. User walks up with a card. ATM is **idle**.
2. User **inserts card** → ATM now _has a card_.
3. ATM asks for PIN → user **authenticates**.
4. ATM shows operations → user **selects one** (withdraw / balance / …).
5. User **performs** the operation.
6. Operation completes → card returned → ATM **idle** again.

### 3.2 Failure paths (equally important)

|Where|Failure|MVP behaviour|
|---|---|---|
|`HasCard`|Wrong PIN|Return card → `Idle`|
|`SelectOperation`|Invalid/unknown option|`exit` → return card → `Idle`|
|`CashWithdrawal`|ATM cash < amount|"Insufficient fund in ATM" → exit|
|`CashWithdrawal`|Account balance < amount|"Insufficient fund in account" → exit|
|any card-holding state|User cancels|`exit` → return card → `Idle`|

> [!success] Invariant worth stating in an interview **"From every state that holds a card, there is a transition to `Idle` that returns the card."** The card can never be trapped. In the video this is why `exit/returnCard` is implemented in _every_ non-idle state.

---

## 4. Pattern #1 — State

### 4.1 Recap (from the video, 2-minute version)

An object has operations `op1…opN`. Not every operation is valid in every state. Model each state as a class; the **context** (here `ATM`) holds a reference to the current state object and **delegates every call to it**. Switching state = swapping the reference. States override **only** the operations that are valid for them; everything else inherits a default (reject).

### 4.2 The operation × state matrix (this is what _proves_ State)

|Operation ↓ / State →|`Idle`|`HasCard`|`SelectOperation`|`CashWithdrawal`|`CheckBalance`|
|---|:-:|:-:|:-:|:-:|:-:|
|`insertCard`|✅|❌|❌|❌|❌|
|`authenticatePin`|❌|✅|❌|❌|❌|
|`selectOperation`|❌|❌|✅|❌|❌|
|`cashWithdrawal`|❌|❌|❌|✅|❌|
|`displayBalance`|❌|❌|❌|❌|✅|
|`exit` / `returnCard`|❌|✅|✅|✅|✅|

> [!info] Reading the matrix Each state implements **one or two** operations; the rest are ❌. That sparseness is exactly why a base class with _default reject_ is such a good fit: concrete states only write the ✅ cells.

### 4.3 State diagram

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> HasCard : insertCard
    HasCard --> SelectOperation : authenticatePin correct
    HasCard --> Idle : wrong PIN or exit
    SelectOperation --> CashWithdrawal : choose withdraw
    SelectOperation --> CheckBalance : choose balance
    SelectOperation --> Idle : invalid option or exit
    CashWithdrawal --> Idle : success or insufficient funds or exit
    CheckBalance --> Idle : balance shown or exit
```



### 4.5 Design decisions & WHYs

> [!question] WHY does each _state_ decide the next state (not the ATM)? In the video, `IdleState.insertCard()` itself calls `atm.setState(new HasCardState())`. This is the **state-driven transition** variant (the other GoF option is context-driven). **Pro:** the transition logic lives next to the behaviour that triggers it; adding a state touches only its neighbours. **Con:** states now know about each other (`Idle → HasCard`), so there is mild coupling between concrete states (see §10.4 for the fix).

> [!question] WHY a base class `ATMState` with default behaviour? The video's rule: _"if concrete state 1 needs only op1 and op2, it overrides those; the rest use the default."_ The default is **reject** (print/throw "operation not allowed in this state"). That makes the sparse matrix cheap to write and **fails loudly** if someone calls an illegal operation. Honest nuance: this base type holds **no per-instance fields**, so a Java 8+ `interface` with `default` methods would work equally well. An **abstract class** is chosen here for convention and to share helpers (e.g. `reject()`); contrast with the CoR processor in §5.5 where the abstract class is _required_ — see §11.

> [!danger] `@Override` is non-negotiable here With a default-reject base class, forgetting `@Override` and mistyping a signature (e.g. `cashWithdrawl`) **silently creates a new method** — the base default then runs and the real operation is "rejected" at runtime. `@Override` turns that into a compile error. (Established rule — see §11.)

> [!question] WHY is each _operation_ its own state (`CashWithdrawalState`, `CheckBalanceState`)? Because each operation has a **different set of valid inputs and sub-steps** (withdrawal needs an amount; balance needs none). Giving each its own state keeps `SelectOperationState` a pure router and makes "add Deposit" = "add `DepositState` + one case in the router". **Honest critique:** `CheckBalanceState` is ceremonial (no further input needed). You could execute it inside `SelectOperationState`. The video chooses **uniformity** — every operation is a state — which is defensible for extensibility but is a conscious trade-off.

> [!question] WHY does ATM _context_ just delegate? `atm.insertCard(card)` → `state.insertCard(this, card)`. The context has **zero** `if (state == …)`. If you ever see the context branching on state, the pattern has been defeated.

> [!question] WHY one-operation-per-session? See §2.2. It removes the `Operation → SelectOperation` back-edge. Because behaviour is in states, changing that later is a _transition edit_, not a rewrite.


---

## 5. Pattern #2 — Chain of Responsibility (cash dispensing)

### 5.1 Recap (from the video)

A request enters a chain of processors. Processor 1 tries; if it cannot fully fulfil, it **forwards** to processor 2 (it holds a reference to the next); the chain stops when satisfied. → Full treatment: [[Chain of Responsibility]] (logger example).

### 5.2 Why withdrawal is a CoR problem

Real ATMs dispense **largest denomination first**. With notes `2000 / 500 / 100`, a ₹3000 request becomes `1 × 2000 + 2 × 500`.

> [!info] WHY descending (greedy)? Fewest notes → faster dispensing, less cassette wear, and it matches user expectation. Greedy is also _correct_ here because every denomination divides the next larger one (2000 = 4 × 500, 500 = 5 × 100). See §10.6 for when greedy breaks.

### 5.3 Structure

```text
 request: withdraw(atm, 2700)

   +----------------+  rem 700   +----------------+  rem 200   +----------------+  rem 0
   |  2000 Proc     | ---------> |  500 Proc      | ---------> |  100 Proc      | ------> DONE
   |  notes held: 1 |            |  notes held: 2 |            |  notes held: 5 |
   |  gives 1 note  |            |  gives 1 note  |            |  gives 2 notes |
   +----------------+            +----------------+            +----------------+
        next --> 500                  next --> 100                  next --> null
```

### 5.4 Trace (the exact numbers from the video)

|Processor|Notes held|Remaining in|Takes = min(⌊rem ÷ denom⌋, held)|Remaining out|Notes after|
|---|:-:|:-:|:-:|:-:|:-:|
|2000|1|2700|min(1, 1) = **1**|700|0|
|500|2|700|min(1, 2) = **1**|200|1|
|100|5|200|min(2, 5) = **2**|0|3|

**Algorithm inside every processor** (identical shape, different denomination):

```text
withdraw(atm, remaining):
    take      = min( remaining / denomination , notesHeldInATM )
    remove 'take' notes from ATM inventory
    remaining = remaining - take * denomination
    if remaining != 0:
        super.withdraw(atm, remaining)     // base class forwards to `next` if present
```

### 5.5 Design decisions & WHYs

> [!question] WHY is the processor an **abstract class** holding `next` (not an interface)? `next` is **per-instance state** — every processor instance needs its own field. Interface fields are implicitly `public static final`, so they cannot hold per-instance storage. An abstract class gives you the field **and** the forwarding logic (`super.withdraw`) in one place. _(Same conclusion as the [[Chain of Responsibility]] note, using the corrected "per-instance state" justification.)_

> [!question] WHY forward via `super.withdraw(...)`? The "if `next != null`, call `next.withdraw(remaining)`" logic is written **once** in the base class; subclasses only implement their denomination arithmetic. That's the **Template-style reuse** that keeps the three subclasses ~5 lines each.

> [!question] WHY is the chain wired in `CashWithdrawalState`? It is the **only** place that needs a withdrawal chain; building it there keeps the processors unaware of ordering. Wiring = `2000 → 500 → 100 → null`. Order is **configuration, not code inside the processors**.

> [!question] WHY do the processors mutate the ATM's note counts? In the video the processors "take care of reducing the notes", while `CashWithdrawalState` updates the **ATM balance** and the **bank account**. Works for the demo — but this split is the root of several defects in §10.

---

## 6. Domain model & UML

### 6.1 Entities and relationships (from the video)

|Relationship|Meaning|WHY|
|---|---|---|
|`ATMRoom` ◆— `ATM`|Room contains an ATM|Driver/composition root for the demo, **not** a domain concept|
|`ATMRoom` ◆— `User`|Room contains a user|Brings user + ATM together so an operation can happen|
|`User` → `Card`|User owns a card|A card belongs to a person|
|`User` → `BankAccount`|User owns an account|—|
|`Card` → `BankAccount`|Card is linked to an account|Real-world: card ↔ account link is how the bank resolves who to debit|
|`ATM` → `ATMState`|Current state (has-a)|**The State pattern hook**|
|`BankAccount.balance` + `updateBalance()`|Mutated on every withdrawal/deposit|Single place that owns the money|

### 6.2 Diagram A — domain + State pattern (as designed in the video)

```mermaid
classDiagram
    direction TB
    class ATMRoom {
        -ATM atm
        -User user
        +main() void
    }
    class User {
        -String name
        -Card card
        -BankAccount bankAccount
    }
    class Card {
        -String cardNumber
        -String cvv
        -String expiryDate
        -String pin
        -BankAccount bankAccount
        +isCorrectPin(String pin) boolean
    }
    class BankAccount {
        -int balance
        +getBalance() int
        +updateBalance(int delta) void
    }
    class ATM {
        -ATMState state
        -int balance
        -int twoThousandNotes
        -int fiveHundredNotes
        -int hundredNotes
        +setState(ATMState state) void
        +insertCard(Card card) void
        +authenticatePin(Card card, String pin) void
        +selectOperation(TransactionType type) void
        +cashWithdrawal(Card card, int amount) void
        +displayBalance(Card card) void
        +exit() void
    }
    class ATMState {
        <<abstract>>
        +insertCard(ATM atm, Card card) void
        +authenticatePin(ATM atm, Card card, String pin) void
        +selectOperation(ATM atm, TransactionType type) void
        +cashWithdrawal(ATM atm, Card card, int amount) void
        +displayBalance(ATM atm, Card card) void
        +exit(ATM atm) void
    }
    class IdleState
    class HasCardState
    class SelectOperationState
    class CashWithdrawalState
    class CheckBalanceState
    class TransactionType {
        <<enumeration>>
        CASH_WITHDRAWAL
        CHECK_BALANCE
    }

    ATMRoom *-- ATM
    ATMRoom *-- User
    User --> Card : owns
    User --> BankAccount : owns
    Card --> BankAccount : linked to
    ATM --> ATMState : current state
    ATMState <|-- IdleState
    ATMState <|-- HasCardState
    ATMState <|-- SelectOperationState
    ATMState <|-- CashWithdrawalState
    ATMState <|-- CheckBalanceState
    SelectOperationState ..> TransactionType : switches on

    note for ATM "balance should equal the sum of denomination x note count. The video stores both, so they can drift."
    note for ATMState "Default implementation of every method = reject. Concrete states override only their valid operations."
```

> [!info] Diagram conventions (vault standards)
> 
> - `ATM → ATMState` points to the **abstract type**, never a concrete state ([[#11. Cross-references to established vault heuristics|see §11]]).
> - The enum `TransactionType` gets a **dashed dependency** (`..>`), not a has-a arrow.

### 6.3 Diagram B — Chain of Responsibility (as designed in the video)

```mermaid
classDiagram
    direction LR
    class CashWithdrawalState {
        -CashWithdrawProcessor chain
        +cashWithdrawal(ATM atm, Card card, int amount) void
    }
    class CashWithdrawProcessor {
        <<abstract>>
        -CashWithdrawProcessor next
        +withdraw(ATM atm, int amount) void
    }
    class TwoThousandProcessor {
        +withdraw(ATM atm, int amount) void
    }
    class FiveHundredProcessor {
        +withdraw(ATM atm, int amount) void
    }
    class HundredProcessor {
        +withdraw(ATM atm, int amount) void
    }
    class ATM

    CashWithdrawalState --> CashWithdrawProcessor : holds head of chain
    CashWithdrawProcessor --> CashWithdrawProcessor : next
    CashWithdrawProcessor <|-- TwoThousandProcessor
    CashWithdrawProcessor <|-- FiveHundredProcessor
    CashWithdrawProcessor <|-- HundredProcessor
    CashWithdrawProcessor ..> ATM : reads and mutates note counts

    note for CashWithdrawProcessor "next is per-instance state, so this is an abstract class and not an interface."
```

> [!tip] Reading the self-association The video highlights that `CashWithdrawProcessor` **has a reference to itself** (`next`). That self-loop _is_ the chain. The three concrete processors are just different denominations plugged into it.

---

## 7. End-to-end execution (the demo run)

### 7.1 Initial world

|Item|Value|
|---|---|
|ATM state|`IdleState`|
|ATM cash|**3500** = 1×2000 + 2×500 + 5×100|
|User account|**3000**|
|Card PIN|`112211`|
|Action|Insert card → auth PIN → choose _Cash Withdrawal_ → withdraw **2700**|

### 7.2 Sequence

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant ATM as ATM (context)
    participant Idle as IdleState
    participant Has as HasCardState
    participant Sel as SelectOperationState
    participant CW as CashWithdrawalState
    participant P2k as 2000 Processor
    participant P5h as 500 Processor
    participant P1h as 100 Processor

    U->>ATM: insertCard(card)
    ATM->>Idle: insertCard(atm, card)
    Idle-->>ATM: setState(HasCard)

    U->>ATM: authenticatePin(112211)
    ATM->>Has: authenticatePin(atm, card, pin)
    Has-->>ATM: pin ok, setState(SelectOperation)

    U->>ATM: selectOperation(CASH_WITHDRAWAL)
    ATM->>Sel: selectOperation(atm, type)
    Sel-->>ATM: setState(CashWithdrawal)

    U->>ATM: cashWithdrawal(2700)
    ATM->>CW: cashWithdrawal(atm, card, 2700)
    Note over CW: Guard 1: ATM cash 3500 >= 2700<br/>Guard 2: account 3000 >= 2700
    CW->>P2k: withdraw(atm, 2700)
    P2k->>P5h: super.withdraw(atm, 700)
    P5h->>P1h: super.withdraw(atm, 200)
    P1h-->>CW: remaining 0, chain ends
    Note over CW: ATM cash 3500 to 800<br/>Account 3000 to 300
    CW-->>ATM: exit, return card, setState(Idle)
```

### 7.3 Final world

|Item|Before|After|
|---|---|---|
|ATM cash|3500|**800**|
|2000-notes|1|**0**|
|500-notes|2|**1**|
|100-notes|5|**3**|
|User account|3000|**300**|
|ATM state|`Idle`|`Idle`|

> [!success] Self-check Remaining notes = `0×2000 + 1×500 + 3×100 = 800` ✅ matches ATM cash. Account `3000 − 2700 = 300` ✅.

---

## 8. Reference implementation sketch (Java)

> [!warning] Provenance The video's code lives on the author's GitLab and is **not in the transcript**. The sketch below is **reconstructed from the behaviour described in the video**, so use it for structure, not as a verbatim copy.

```java
// ───────────── State: context ─────────────
public class ATM {
    private ATMState state = new IdleState();
    private int balance;
    private int twoThousandNotes, fiveHundredNotes, hundredNotes;

    public void setState(ATMState state) { this.state = state; }

    // Context delegates — zero if(state == ...) branching
    public void insertCard(Card card)                    { state.insertCard(this, card); }
    public void authenticatePin(Card card, String pin)   { state.authenticatePin(this, card, pin); }
    public void selectOperation(TransactionType type)    { state.selectOperation(this, type); }
    public void cashWithdrawal(Card card, int amount)    { state.cashWithdrawal(this, card, amount); }
    public void displayBalance(Card card)                { state.displayBalance(this, card); }
    public void exit()                                   { state.exit(this); }

    // getters/mutators for balance and notes omitted
}

// ───────────── State: base (default = reject) ─────────────
public abstract class ATMState {
    public void insertCard(ATM atm, Card card)                  { reject("insertCard"); }
    public void authenticatePin(ATM atm, Card card, String pin) { reject("authenticatePin"); }
    public void selectOperation(ATM atm, TransactionType type)  { reject("selectOperation"); }
    public void cashWithdrawal(ATM atm, Card card, int amount)  { reject("cashWithdrawal"); }
    public void displayBalance(ATM atm, Card card)              { reject("displayBalance"); }
    public void exit(ATM atm)                                   { reject("exit"); }

    private void reject(String op) {
        throw new IllegalStateException(op + " is not allowed in " + getClass().getSimpleName());
    }

    protected void returnCardAndReset(ATM atm) {
        System.out.println("Please collect your card");
        atm.setState(new IdleState());
    }
}

// ───────────── Concrete states (only their ✅ cells) ─────────────
public class IdleState extends ATMState {
    @Override
    public void insertCard(ATM atm, Card card) {
        System.out.println("Card inserted");
        atm.setState(new HasCardState());
    }
}

public class HasCardState extends ATMState {
    @Override
    public void authenticatePin(ATM atm, Card card, String pin) {
        if (card.isCorrectPin(pin)) {
            atm.setState(new SelectOperationState());
        } else {
            System.out.println("Wrong PIN");
            returnCardAndReset(atm);          // MVP: no retry counter
        }
    }
    @Override public void exit(ATM atm) { returnCardAndReset(atm); }
}

public class SelectOperationState extends ATMState {
    @Override
    public void selectOperation(ATM atm, TransactionType type) {
        switch (type) {
            case CASH_WITHDRAWAL -> atm.setState(new CashWithdrawalState());
            case CHECK_BALANCE   -> atm.setState(new CheckBalanceState());
            default              -> returnCardAndReset(atm);   // invalid option
        }
    }
    @Override public void exit(ATM atm) { returnCardAndReset(atm); }
}

public class CashWithdrawalState extends ATMState {
    // Chain wiring: ORDER is configuration, not logic
    private final CashWithdrawProcessor chain =
        new TwoThousandProcessor(new FiveHundredProcessor(new HundredProcessor(null)));

    @Override
    public void cashWithdrawal(ATM atm, Card card, int amount) {
        if (atm.getBalance() < amount) {
            System.out.println("Insufficient funds in ATM");
            returnCardAndReset(atm); return;
        }
        if (card.getBankAccount().getBalance() < amount) {
            System.out.println("Insufficient funds in account");
            returnCardAndReset(atm); return;
        }
        chain.withdraw(atm, amount);                       // CoR dispenses & decrements notes
        atm.deductBalance(amount);
        card.getBankAccount().updateBalance(-amount);
        returnCardAndReset(atm);
    }
    @Override public void exit(ATM atm) { returnCardAndReset(atm); }
}

// ───────────── Chain of Responsibility ─────────────
public abstract class CashWithdrawProcessor {
    private final CashWithdrawProcessor next;          // per-instance state → abstract class

    protected CashWithdrawProcessor(CashWithdrawProcessor next) { this.next = next; }

    public void withdraw(ATM atm, int remaining) {
        if (next == null) {
            throw new IllegalStateException("Cannot dispense remaining " + remaining);
        }
        next.withdraw(atm, remaining);
    }
}

public class TwoThousandProcessor extends CashWithdrawProcessor {
    public TwoThousandProcessor(CashWithdrawProcessor next) { super(next); }

    @Override
    public void withdraw(ATM atm, int remaining) {
        int take = Math.min(remaining / 2000, atm.getTwoThousandNotes());
        atm.removeTwoThousandNotes(take);
        remaining -= take * 2000;
        if (remaining != 0) super.withdraw(atm, remaining);   // forward leftover
    }
}
// FiveHundredProcessor / HundredProcessor: same shape, different denomination & counter
```

---

## 9. What the video got right (keep these)

- **Scope first.** Explicitly separating "State is mandatory / CoR depends on scope" is exactly how a strong candidate behaves.
- **Derived patterns from the flow**, not from memory (operation × state → State; ordered handlers with leftover → CoR).
- **Default-reject base class** so concrete states stay tiny.
- **Context has zero state branching.**
- **Escape hatch (`exit`) in every card-holding state** — the "never trap the card" invariant.
- **Two-level validation** on withdrawal (ATM cash _and_ account balance) with early exit.
- **Chain order lives in wiring**, not inside the processors.
- **MVP discipline**: two operations implemented, extension path explicit.

---

## 10. Senior-architect critique — gaps the video does not cover

> [!danger] Severity legend: 🔴 correctness / money-losing · 🟠 design debt · 🟡 polish

| #     | Sev | Gap                                                                                                           | One-line fix                                       |
| ----- | :-: | ------------------------------------------------------------------------------------------------------------- | -------------------------------------------------- |
| 10.1  | 🔴  | **Partial mutation**: chain decrements notes _as it goes_; if it fails midway, inventory is already corrupted | **Plan first, then commit**                        |
| 10.2  | 🔴  | **Passing balance checks ≠ dispensable**: 2750 passes both guards but can't be made from 2000/500/100         | Feasibility check = "plan returned a result"       |
| 10.3  | 🟠  | **Two sources of truth**: `balance` _and_ note counts                                                         | Derive `balance` from inventory                    |
| 10.4  | 🟠  | States instantiate each other with `new` (allocation per transition; mutual coupling)                         | Stateless singleton states / state registry        |
| 10.5  | 🔴  | **TOCTOU / concurrency on the account**: check balance then debit is not atomic at the bank                   | Atomic `debit()` at the bank / DB                  |
| 10.6  | 🟠  | Greedy is only safe for "divisor-chain" denominations                                                         | Make dispense algorithm a **strategy**             |
| 10.7  | 🔴  | **Security**: PIN stored on `Card`, no retry limit, plain string compare                                      | Bank verifies PIN; attempt counter; card retention |
| 10.8  | 🟠  | Three processor _subclasses_ differ only by a number                                                          | One class parameterised by denomination            |
| 10.9  | 🟠  | ATM holds `BankAccount` directly; real ATM talks to a **bank service**                                        | `BankGateway` interface (DIP)                      |
| 10.10 | 🟡  | `Card` passed on every call; session data leaks into every signature                                          | Context keeps `currentCard` for the session        |
| 10.11 | 🟡  | `System.out` + exceptions as the error channel                                                                | Result/Outcome type + receipt/audit log            |
| 10.12 | 🟡  | `amount` not validated (negative, zero, not a multiple of smallest note)                                      | Validate at the boundary                           |

### 10.1 🔴 Partial mutation — the sharpest hole

Trace `withdraw 2750` with the demo inventory (`2000×1, 500×2, 100×5`):

```text
 guards: ATM cash 3500 >= 2750 OK ; account 3000 >= 2750 OK
 2000 proc: take 1  -> inventory 2000 = 0     remaining 750
  500 proc: take 1  -> inventory  500 = 1     remaining 250
  100 proc: take 2  -> inventory  100 = 3     remaining  50
   next == null  -> IllegalStateException       <-- notes ALREADY decremented, nothing dispensed
```

The machine's books now disagree with the cassettes. **Never mutate during the search.**

> [!tip] Principle: _plan (pure) → validate → commit (atomic)_ Let each handler compute a **plan** against a read-only snapshot and return `Optional<Plan>`; only when a full plan exists do you `commit(plan)` once. Same ordering applies to money: **dispense first, then debit** (or hold → commit/rollback) so you never debit without dispensing.

```java
// Pure, side-effect free: CoR still earns its place as the *planning* engine
public final class DenominationHandler {
    private final int denomination;
    private final DenominationHandler next;          // null for the last handler

    public DenominationHandler(int denomination, DenominationHandler next) {
        this.denomination = denomination;
        this.next = next;
    }

    public Optional<Map<Integer, Integer>> plan(Map<Integer, Integer> available,
                                                 int remaining,
                                                 Map<Integer, Integer> acc) {
        int take = Math.min(remaining / denomination, available.getOrDefault(denomination, 0));
        if (take > 0) acc.put(denomination, take);
        int left = remaining - take * denomination;
        if (left == 0) return Optional.of(acc);
        return next == null ? Optional.empty() : next.plan(available, left, acc);
    }
}
```

### 10.3 🟠 Two sources of truth → extract a manager

`ATM.balance` and the three note counters encode the **same fact**. They _will_ drift (see 10.1). Apply the vault's **Manager/Repository heuristic**: a shared collection, touched by several callers (every processor), with an invariant spanning the whole collection (`total == Σ denom × count`) → it deserves its own owner, `CashInventory`. `balance` becomes `inventory.total()`, never stored.

### 10.4 🟠 `new` on every transition

States here carry **no per-session fields**, so they are safe to share. Create them once (held by the ATM or a registry) and swap references. If a state ever needs session data (pending amount, attempt count), put it in the **context** and keep states stateless. Trade-off: shared states must stay immutable and thread-safe.

### 10.5 🔴 [[TOCTOU]] on the account

`if (account.getBalance() >= amount) … account.updateBalance(-amount)` is **check-then-act**. A second channel (UPI, another ATM) can debit between the two lines. Fix at the bank: a single atomic `debit(cardNo, amount)` that returns success/failure (conditional update, or optimistic/pessimistic locking). → Deep dive: [[Distributed Concurrency Control]]. Inside the ATM process: if you add a session-timeout watchdog thread, the `state` field needs **`volatile` for visibility**, but `volatile` alone **does not make a transition atomic** — transitions (`check state → set state`) still need `synchronized`/a lock.

### 10.6 🟠 When greedy fails

For each-divides-next sets (like 500/100) with limited stock, greedy-largest-first finds a solution **iff one exists**. For arbitrary sets it does not:

```text
 notes: 500 x2, 200 x3        request: 600
 greedy:  500 x1 -> remaining 100 -> no 100 notes -> FAIL
 actual:  200 x3 = 600  -> feasible
```

Make the algorithm a **named strategy** — the same move as `AssignmentStrategy` in [[Elevator System LLD]]:

```java
public interface DispenseStrategy {
    Optional<DispensePlan> plan(Map<Integer, Integer> available, int amount);
}
// GreedyChainStrategy (the CoR), MinNotesDpStrategy, PreserveSmallNotesStrategy ...
```

### 10.7 🔴 Security & card handling

- **Never compare PINs inside the ATM.** The PIN (or its hash) must not live on the `Card` object; the ATM sends an encrypted PIN block to the bank, which verifies it.
- **Retry counter**: after 3 failures, **retain the card** and lock it (`CardRetained` / `OutOfService` terminal path) instead of returning it.
- **Session timeout**: idle card-holding states must auto-`exit`, otherwise a walk-away leaves an authenticated session open.
- **Don't log PINs/card numbers.**

### 10.8 🟠 Three subclasses that differ by one integer

`TwoThousandProcessor`, `FiveHundredProcessor`, `HundredProcessor` are identical except a constant. That is **inheritance used where data would do** — the combinatorial-subclass smell the vault's _composition-over-inheritance_ heuristic warns about. Parameterise: `new DenominationHandler(2000, next)`. Adding a ₹200 note becomes **configuration**, not a new class. (Keeping three subclasses in an interview is fine pedagogically — _say_ you'd collapse them.)

### 10.9 🟠 Depend on a bank abstraction

The ATM is a **client of the bank**, not the owner of accounts. Model it:

```mermaid
classDiagram
    direction LR
    class ATM {
        -ATMState state
        -Card currentCard
        -CashInventory inventory
        -BankGateway bank
        -DispenseStrategy dispenser
    }
    class ATMState {
        <<abstract>>
    }
    class BankGateway {
        <<interface>>
        +verifyPin(String cardNo, String pin) boolean
        +getBalance(String cardNo) Optional~Integer~
        +debit(String cardNo, int amount) boolean
    }
    class CashInventory {
        -Map~Integer, Integer~ notes
        +total() int
        +plan(int amount) Optional~DispensePlan~
        +commit(DispensePlan plan) void
    }
    class DispenseStrategy {
        <<interface>>
        +plan(Map~Integer, Integer~ available, int amount) Optional~DispensePlan~
    }
    class GreedyChainStrategy
    class RemoteBankGateway
    class InMemoryBankGateway

    ATM --> ATMState : current state
    ATM --> BankGateway
    ATM --> CashInventory
    ATM --> DispenseStrategy
    BankGateway <|.. RemoteBankGateway
    BankGateway <|.. InMemoryBankGateway
    DispenseStrategy <|.. GreedyChainStrategy

    note for CashInventory "final on the map field gives reference immutability only. Contents still change, so guard commit()."
```

> [!info] What this buys you
> 
> - ATM depends on **interfaces** (`BankGateway`, `DispenseStrategy`) — testable with an in-memory fake; arrows point at abstractions, never concrete classes.
> - Money logic lives in one place (`CashInventory`) instead of being smeared across processors + state.
> - The 🔴 items (10.1, 10.2, 10.5) all become _local_ fixes.

---

## 11. Cross-references to established vault heuristics

|Heuristic (source note)|Where it shows up in ATM|
|---|---|
|**Abstract class vs interface** — pick abstract class when per-instance fields are needed; interface fields are implicitly `public static final` ([[Chain of Responsibility]], [[Parking Lot LLD]])|`CashWithdrawProcessor` needs per-instance `next` → **abstract class**. `ATMState` has _no_ per-instance fields, so it is a convention/helper-sharing choice, not a requirement (§4.5).|
|**Composition over inheritance** ([[Parking Lot LLD]], [[Car Rental System LLD]], [[Elevator System LLD]])|Three denomination subclasses → one parameterised handler (§10.8); dispense algorithm via composition (§10.6).|
|**Named strategy interface** (`AssignmentStrategy`, [[Elevator System LLD]])|`DispenseStrategy` formalises "how do we split an amount into notes" (§10.6).|
|**Manager/Repository heuristic** ([[Parking Lot LLD]])|Shared collection + cross-instance invariant → `CashInventory` (§10.3).|
|**`Optional` over nullable returns** ([[Car Rental System LLD]])|`plan()` returns `Optional<DispensePlan>`; `getBalance()` returns `Optional<Integer>` (§10.1, §10.9).|
|**`@Override` discipline**|Critical with the default-reject base state (§4.5).|
|**`final` on a collection reference ≠ immutable contents**|`CashInventory.notes` (§10.9 diagram note).|
|**`volatile` ≠ mutual exclusion**|State field visibility vs atomic transitions (§10.5).|
|**Client arrows point to the interface; composition root is a separate role** ([[Proxy Design Pattern]])|`ATM → ATMState`/`BankGateway`; `ATMRoom` is the composition root that constructs concrete types, not a "client" of concrete states.|
|**Enums: no has-a arrows**|`TransactionType` shown with `..>` dependency (§6.2).|
|**Scalar invariants as `note for`, not multiplicity**|Add `amount > 0 and amount % 100 == 0` as a note, not an arrow (§10.12).|
|**TOCTOU awareness** ([[Distributed Concurrency Control]])|Balance check then debit (§10.5).|
|**Null Object** ([[Null Object Pattern]])|The terminal `next == null` check could be a `NoOpHandler` that fails explicitly — removes the null branch from the chain.|

---

## 12. Edge-case & test matrix

|#|Scenario|Expected|
|---|---|---|
|T1|`insertCard` while in `HasCard`|Rejected (illegal in state), state unchanged|
|T2|Correct PIN|→ `SelectOperation`|
|T3|Wrong PIN|Card returned, → `Idle`|
|T4|Invalid operation choice|Card returned, → `Idle`|
|T5|Withdraw 2700 (demo)|Notes `2000:0, 500:1, 100:3`; ATM 800; account 300|
|T6|Withdraw 3000|`2000×1 + 500×2`; chain stops at 500|
|T7|Withdraw amount > ATM cash|"Insufficient funds in ATM"; no inventory change|
|T8|Withdraw amount > account|"Insufficient funds in account"; no inventory change|
|T9|Withdraw 2750 (guards pass, notes can't)|**Must fail cleanly with zero side-effects** (exposes 10.1)|
|T10|Withdraw 0 / negative / 150|Rejected at the boundary|
|T11|`exit` from every card-holding state|Card returned, → `Idle`|
|T12|`cashWithdrawal` called in `Idle`|Rejected; balances untouched|
|T13|Withdraw exactly ATM cash|Succeeds; all notes 0|
|T14|Two consecutive sessions|State fully reset; no stale card/amount|

---

## 13. Extension playbook (why this design scales)

|Feature|Change required|Existing classes touched|
|---|---|---|
|**Cash deposit**|Add `DepositState`; add one `case` in `SelectOperationState`|1 (router)|
|**PIN change**|Add `PinChangeState`; one `case`|1|
|**New ₹200 note**|New handler in chain wiring (or config row if parameterised)|1 (wiring)|
|**Multiple operations per session**|Change terminal transitions to `→ SelectOperation` + "another transaction?"|the operation states|
|**Out-of-service / card-retained state**|Add terminal state; reachable from any state via a `reportError` operation|base state + new class|
|**Low-cash alert**|Observer on `CashInventory` ([[Observer Pattern]])|0 existing (new observer)|
|**Daily withdrawal limit**|Guard in `CashWithdrawalState` (or a validation chain — CoR again)|1|
|**Receipt / audit**|Decorator or event after commit|0–1|

> [!success] The payoff of State + CoR New _modes_ → new state class. New _handlers_ → new link in the chain. Both are **open for extension, closed for modification** — which is the real reason an interviewer wants these two patterns here.

---

## 14. Interview drill — likely follow-ups

> [!question]- Why not just an enum `state` and a `switch` in each method? It works for 3 states and 2 operations. Every new state edits **every** method (violates OCP), illegal operations require explicit guards everywhere, and state-specific data has nowhere to live. State objects localise each mode's rules in one class.

> [!question]- Why CoR instead of a simple loop over denominations? Honest answer: a sorted loop is **~10 lines and perfectly fine in production**. CoR earns its keep when the handler set/order is dynamic or configurable, handlers have different logic (not just different numbers), or you're explicitly asked to demonstrate it. In an interview, say both — and that scope decides.

> [!question]- How do you add a ₹200 note? Wire a new handler into the chain between 500 and 100 (or add a config row if handlers are parameterised). No existing handler changes. _But_ re-check the greedy-correctness assumption (§10.6): 500/200/100 is **not** a divisor chain.

> [!question]- What if the chain can't dispense the exact amount? Today: exception mid-mutation (bad). Correct: plan against a read-only snapshot, return empty → reject the request with zero side-effects (§10.1).

> [!question]- Where does the bank account live? Behind a `BankGateway` interface. The ATM never holds balances; it asks the bank to verify and debit atomically (§10.9, §10.5).

> [!question]- Is `ATMState` stateless? Can states be singletons? Yes if all session data (card, attempts, pending amount) lives in the context. Then one instance per state class, shared and immutable.

> [!question]- How would you make the ATM thread-safe? One physical user → mostly unnecessary inside the machine. Add synchronisation only if timers/other threads mutate state (`volatile` for visibility is not enough for check-then-act). The real concurrency risk is at the **bank** (TOCTOU).

> [!question]- How would you handle "card retained after 3 wrong PINs"? Attempt counter in the **context**; on the 3rd failure, `HasCardState` transitions to `CardRetainedState` (terminal, requires staff reset) instead of `Idle`.

---

## 15. Transcript artefacts (auto-captions) — cleaned up

|In transcript|Meant|
|---|---|
|"hash card" / "has cut"|`HasCard` state|
|"idol"|`Idle`|
|"nodes"|**notes** (currency notes)|
|"2001 processor" / "200 withdraw processor"|the **2000** processor|
|"5000 processor" / "501"|the **500** processor|
|"cbb number"|**CVV**|
|"500 has 200 nodes"|500-processor held **2** notes (matches the 3500 total)|
|"super withdraw"|base-class `withdraw` that forwards to `next`|

---

## 16. External reference points (for corroboration only)

> [!info] Note on sourcing A Glasp-scoped search did not surface relevant Glasp pages, so this section only lists general web references that agree with the design above. Paraphrased, not quoted.

- **State-pattern ATM walkthrough** — treats concrete states as **stateless singletons** with all mutable data in the context ([algo.monster ATM LLD](https://algo.monster/courses/lld/lld_atm)).
- **State-machine ATM interview write-up** — adds **PIN attempt counting with card locking** and models operations as **Command** objects ([techinterview.org](https://techinterview.org/lld-atm-machine/)).
- **Chain of Responsibility with bill denominations** — a classic illustration where unfulfillable amounts (e.g. needing a bill that doesn't exist) are the failure case ([Design Patterns in Swift cheat-sheet](https://github.com/IamMashed/Design-Patterns-In-Swift)).

---

## 17. One-page revision sheet

```text
PROBLEM        : ATM session lifecycle + cash dispensing
PATTERN 1      : STATE  (always)        -> Idle, HasCard, SelectOperation, CashWithdrawal, CheckBalance
PATTERN 2      : CoR    (scope-based)   -> 2000 -> 500 -> 100 -> null   (greedy, remainder forwarded)
SCOPE LINE     : "Should I model note dispensing, or is balance -= amount enough?"
STATE TRICK    : build operation x state matrix; sparse => State
CONTEXT RULE   : ATM delegates to state; ZERO state branching in ATM
BASE CLASS     : default = reject; concrete states override only valid ops; ALWAYS @Override
INVARIANT      : every card-holding state can reach Idle and RETURN the card
COR RULE       : abstract class (per-instance 'next'); super.withdraw forwards leftover
DEMO NUMBERS   : ATM 3500 {2000:1,500:2,100:5}; account 3000; withdraw 2700 -> ATM 800 {0,1,3}; account 300
TOP 3 FLAWS    : (1) mutate-while-searching  (2) two sources of truth  (3) check-then-debit TOCTOU
FIXES          : plan -> validate -> commit | CashInventory manager | atomic debit at BankGateway
SAY OUT LOUD   : "Greedy is safe only for divisor-chain denominations; I'd make dispensing a strategy."
```

**Related notes:** [[State Design Pattern]] · [[Chain of Responsibility]] · [[Parking Lot LLD]] · [[Elevator System LLD]] · [[Car Rental System LLD]] · [[Proxy Design Pattern]] · [[Null Object Pattern]] · [[Distributed Concurrency Control]]