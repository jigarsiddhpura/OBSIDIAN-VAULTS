
#vending-machine #traffic-light

# State Design Pattern

> [!tldr] One-paragraph summary **State** is a _behavioral_ pattern that lets an object **change its behavior at runtime when its internal state changes**, by moving each state's behavior into its own class and having the object **delegate** to the _current_ state object. The object (the **Context**) never contains `if/switch` on "what mode am I in" - it just calls `state.operation(this)`, and the state object does the work **and decides the next state**. Recognize it by one question: _"Does an operation's legality or outcome depend on what phase the object is in, and do operations move it to another phase?"_

---

## 0. How to read this note

|If you want...|Go to|
|---|---|
|The _thinking process_ for spotting State in an interview|[[#1. Problem recognition - the thought process]]|
|The core mechanics|[[#2. Definition decoded]], [[#3. Structure (UML)]]|
|The simple worked example|[[#4. Example 1 - Traffic Signal]]|
|The mid-level interview example|[[#5. Example 2 - Vending Machine]]|
|The "why" behind each decision|[[#6. Design decisions - the WHYs]]|
|Production gaps the video skips|[[#8. Senior-architect critique]]|
|A 45-minute interview script|[[#9. Interview playbook]]|

---

## 1. Problem recognition - the thought process

### 1.1 The signal the instructor teaches

> Objects that **change state after performing an operation** -> State pattern.

Traffic light: performing "show RED" moves it to GREEN. Vending machine: performing "insert coin" moves it to "has money".

### 1.2 The sharper test (what I actually run in my head)

```mermaid
flowchart TD
    A["New LLD problem"] --> B{"Does the object have distinct phases / a lifecycle?"}
    B -- No --> Z1["State pattern not needed"]
    B -- Yes --> C{"Does the SAME operation behave differently per phase?"}
    C -- No --> Z2["A plain enum field is enough"]
    C -- Yes --> D{"Do operations themselves move the object between phases?"}
    D -- No --> Y["Consider Strategy - behavior is chosen from outside"]
    D -- Yes --> S["Use State pattern"]
```

> [!info] WHY three questions and not one
> 
> - Q1 filters out stateless objects.
> - Q2 filters out cases where a phase is just _data_ (an enum label with no behavioral consequence).
> - Q3 is the **State vs Strategy** discriminator - see [[#7. State vs Strategy vs enum-plus-switch]].

### 1.3 Domains that smell like State

TV (on/off), ATM (card inserted -> PIN verified -> cash dispensed), order lifecycle (placed -> paid -> shipped -> delivered), document workflow (draft -> review -> published), elevator, ticket/seat booking, game status.

---

## 2. Definition decoded

> _"A state design pattern allows an object to change its behavior dynamically at runtime whenever there is a change in internal state."_

Word by word:

|Phrase|What it really means|
|---|---|
|"an object"|The **Context** (traffic light, vending machine)|
|"change its behavior"|The **same method call** (`change()`, `insertCoin()`) does _different things_|
|"dynamically at runtime"|The behavior is swapped by **replacing a reference** (`this.state = next`), not by recompiling or subclassing the Context|
|"internal state"|Which **State object** the Context currently points to|

> [!tip] Mental model The Context _appears to change its class_ at runtime. In reality it is a thin shell holding a pointer; **swap the pointer = swap the behavior.**

---

## 3. Structure (UML)

```mermaid
classDiagram
    direction LR
    class Client
    class Product {
        -ProductState currentState
        +setCurrentState(ProductState s) void
        +operation1() void
        +operationN() void
    }
    class ProductState {
        <<interface>>
        +operation1(Product p) void
        +operationN(Product p) void
    }
    class StateOne
    class StateTwo
    class StateThree

    Client --> Product : uses
    Product --> ProductState : has-a current state
    ProductState <|.. StateOne
    ProductState <|.. StateTwo
    ProductState <|.. StateThree
    StateOne ..> Product : triggers transition via setCurrentState
```

### 3.1 Terminology bridge (video -> GoF)

|Video says|GoF term|Responsibility|
|---|---|---|
|Product (VendingMachine, TrafficLight)|**Context**|Holds the current state, exposes the public API, delegates|
|ProductState|**State**|Declares _all_ operations any state may support|
|StateOne / StateTwo ...|**ConcreteState**|Implements only the operations legal in that state, and picks the next state|
|`setCurrentState(...)`|transition hook|Lets a state replace the Context's current state|

### 3.2 The two rules that make the pattern work

1. **Each state implements only the operations it cares about.** Example from the video: with 10 operations, State1 handles ops 1, 5, 7; State2 handles 2, 8; and so on.
2. **On each operation, the state decides the next state** - stay (same state) or move (different state).

> [!info] WHY the State (not the Context) owns transitions It keeps the Context closed to modification (OCP): adding a state never edits the Context. The price is that states become aware of their _successors_ (coupling between concrete states) - see the critique section for the table-driven alternative.

### 3.3 The Context <-> State cycle is intentional

The Context depends on the `State` interface (to delegate). Concrete states depend on the Context (to call `setState`). This is a **bidirectional dependency by design** - the only thing that keeps it sane is that the Context depends on the **abstraction** while the concrete states depend on a deliberately small surface of the Context.

> [!warning] Heuristic carried over from [[Proxy Design Pattern]] The _Client_ arrow points at the **Context**, never at a concrete state. In the video's demo code, the client fetches the state and calls it directly (`vm.getState().insertCoin(vm, ...)`). That bypasses the Context and leaks the pattern to callers. The reference implementation below routes everything through the Context.

### 3.4 Why operations appear on both Context and State

> [!question] Why define operations in both `Product` and `ProductState`? Why not keep them only in the State?

They are **two layers, not duplicates**:

| Layer                         | Role                                                    | Signature shape                                     |
| ----------------------------- | ------------------------------------------------------- | --------------------------------------------------- |
| Context (`VendingMachine`)    | Public API that clients call; does nothing but delegate | `insertCoin(Coin c)` -> `state.insertCoin(this, c)` |
| State (`VendingMachineState`) | Behavior contract; holds the per-state logic            | `insertCoin(VendingMachine m, Coin c)`              |


```mermaid
flowchart LR
    Client -->|"insertCoin(coin)"| Ctx["Context"]
    Ctx -->|"state.insertCoin(this, coin)"| St["Current State"]
    St -.->|"setState(next)"| Ctx
```

**WHY not State-only?** The client would have to fetch the state and call it directly: `vm.getState().insertCoin(vm, coin)` (exactly what the video's demo does). That causes three problems:

1. The client now depends on the **concrete state classes** (violates the "client arrow points at the Context" convention).
2. The client must pass the machine in by hand, so it can pass the **wrong instance**.
3. It forces a public `getState()` / `setState()`, which lets any caller **bypass the protocol**.

**Cost accepted:** every new operation must be added in both places (the same "adding an operation is expensive" axis from [[#5.3 The operations x states matrix (the real design artifact)]]).

> [!tip] The Context does not have to mirror every State operation **User-driven** operations (`insertCoin`, `chooseProduct`, `cancel`) are exposed on the Context. **System-driven** ones (`getChange`, `dispenseProduct`) exist only on the State side, because users must never call them out of order (decision #9 in [[#6. Design decisions - the WHYs]]).

### 3.5 Why the current state lives in the Context

> [!question] Why not store `currentState` in `ProductState`? Every state could still use it via inheritance, right?

It breaks either way you store it:

- **Instance field in the State base class:** every state object gets its **own copy**. If `IdleState` runs `this.currentState = new HasMoneyState()`, it changes only Idle's private copy. The machine never sees it, and the next call still reaches `IdleState`. Worse, the Context would have **nothing to delegate to**, because the pointer to the current state would live inside the state itself.
- **Static field:** all machines in the JVM **share one state**. Two vending machines interfere with each other, and it is hostile to unit tests and threads.

**WHY the Context:** the pointer must live in an object that (a) **outlives any single state**, (b) **belongs to exactly one machine**, and (c) is the **entry point** where delegation starts. Only the Context satisfies all three.

---

## 4. Example 1 - Traffic Signal

> [!example] Why the instructor starts here One operation, three states, a strict cycle. It isolates the _mechanism_ (delegation + self-driven transition) without any business logic noise.

### 4.1 State diagram

```mermaid
stateDiagram-v2
    [*] --> Red
    Red --> Green : action
    Green --> Yellow : action
    Yellow --> Red : action
```

### 4.2 Class diagram

```mermaid
classDiagram
    class TrafficLight {
        -TrafficLightState state
        +TrafficLight()
        +setState(TrafficLightState s) void
        +change() void
    }
    class TrafficLightState {
        <<interface>>
        +action(TrafficLight signal) void
    }
    class RedState
    class GreenState
    class YellowState

    TrafficLight --> TrafficLightState : has-a current state
    TrafficLightState <|.. RedState
    TrafficLightState <|.. GreenState
    TrafficLightState <|.. YellowState
    RedState ..> GreenState : creates next
    GreenState ..> YellowState : creates next
    YellowState ..> RedState : creates next
    note for TrafficLight "initial state = RedState, set in constructor"
```

### 4.3 Code

```java
public interface TrafficLightState {
    void action(TrafficLight signal);
}

public class RedState implements TrafficLightState {
    @Override
    public void action(TrafficLight signal) {
        System.out.println("RED - STOP");
        signal.setState(new GreenState());     // state decides the successor
    }
}

public class GreenState implements TrafficLightState {
    @Override
    public void action(TrafficLight signal) {
        System.out.println("GREEN - GO");
        signal.setState(new YellowState());
    }
}

public class YellowState implements TrafficLightState {
    @Override
    public void action(TrafficLight signal) {
        System.out.println("YELLOW - SLOW");
        signal.setState(new RedState());
    }
}

public class TrafficLight {
    private TrafficLightState state;

    public TrafficLight() { this.state = new RedState(); }          // valid at birth

    public void setState(TrafficLightState state) { this.state = state; }

    public void change() { state.action(this); }                    // pure delegation
}
```

### 4.4 Execution trace

```mermaid
sequenceDiagram
    participant C as Client
    participant T as TrafficLight
    participant R as RedState
    participant G as GreenState
    participant Y as YellowState

    C->>T: change()
    T->>R: action(this)
    R->>T: setState(new GreenState)
    C->>T: change()
    T->>G: action(this)
    G->>T: setState(new YellowState)
    C->>T: change()
    T->>Y: action(this)
    Y->>T: setState(new RedState)
```

|Call #|State when called|Output|State after|
|---|---|---|---|
|1|Red|RED - STOP|Green|
|2|Green|GREEN - GO|Yellow|
|3|Yellow|YELLOW - SLOW|Red|
|4|Red|RED - STOP|Green (cycle repeats)|

### 4.5 WHY these choices

- **Interface, not abstract class.** One operation, no shared defaults, no shared per-instance fields -> nothing for an abstract base to hold. (Consistent with the abstract-class-vs-interface heuristic: choose abstract class only when per-instance storage or shared default behavior is needed; interface fields are implicitly `public static final`.)
- **`change()` is a one-liner.** If you ever write `if (state instanceof ...)` inside the Context, the pattern has failed.
- **The state is passed `this`.** The state needs a handle to call `setState`. Alternative: inject the Context into each state's constructor (makes states per-instance, un-shareable).

> [!warning] Honest senior take For three states and **one** operation, State is _over-engineering_. An `enum Signal { RED, GREEN, YELLOW; Signal next() {...} }` is simpler and perfectly adequate. The pattern earns its keep when you have an **operations x states matrix** (see vending machine). The traffic light is a teaching vehicle, not a recommendation.

---

## 5. Example 2 - Vending Machine

### 5.1 Requirements (minimal, as scoped in the video)

1. Machine starts **idle**.
2. User presses **insert coin** -> machine can accept coins.
3. User inserts one or more coins (balance accumulates).
4. User presses **start product selection**, then enters a **code** (e.g. `102`).
5. If balance >= price: **return change**, **dispense**, return to idle. Otherwise: error.
6. User may **cancel / refund** before dispensing.
7. Operator can **update inventory** while idle.

> [!info] The instructor's explicit disclaimer The state diagram is _deliberately minimal_, "depending on your discussion with the interviewer you can modify or upgrade" it. That sentence is a **requirements-clarification cue**: in the interview, draw _your_ diagram, get it confirmed, then code against it.

### 5.2 State diagram

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Idle : updateInventory
    Idle --> HasMoney : clickOnInsertCoinButton
    HasMoney --> HasMoney : insertCoin
    HasMoney --> Selection : clickOnStartProductSelectionButton
    HasMoney --> Idle : refundFullMoney
    Selection --> Dispense : chooseProduct - funds sufficient
    Selection --> Idle : refundFullMoney
    Dispense --> Idle : dispenseProduct done
```

### 5.3 The operations x states matrix (the real design artifact)

This table is the single most useful thing to draw in an interview - it _is_ the design.

|Operation|Idle|HasMoney|Selection|Dispense|
|---|---|---|---|---|
|`clickOnInsertCoinButton`|-> HasMoney|X|X|X|
|`insertCoin`|X|stay|X|X|
|`clickOnStartProductSelectionButton`|X|-> Selection|X|X|
|`chooseProduct`|X|X|-> Dispense|X|
|`getChange`|X|X|helper, stay|X|
|`refundFullMoney`|X|-> Idle|-> Idle|X|
|`dispenseProduct`|X|X|X|-> Idle|
|`updateInventory`|stay|X|X|X|

`X` = illegal in that state. **9 of 32 cells are legal; 23 are illegal.**

> [!success] Two insights this matrix gives you for free
> 
> 1. **Why the base class has default implementations.** 72% of cells are "illegal". If the base were a pure interface (pre-Java 8 thinking), every concrete state would hand-write stubs for the operations it does not support (23 stubs). A base class with a default "not allowed" body means each state overrides **only its legal cells**.
> 2. **State pattern = slicing the matrix by column.** A `switch(state)` monolith organizes code by **row** (each operation has a switch over states). State pattern organizes by **column** (each state class owns its column). Adding a _state_ = adding a column = one new class. Adding an _operation_ = adding a row = touching **every** state class. Pick the pattern when states grow faster than operations. (Same trade-off as Visitor / the expression problem.)

### 5.4 Class diagram *(select - pay - dispense flow)*

```mermaid
classDiagram
    class VendingMachine {
        -VendingMachineState state
        -Inventory inventory
        -List~Coin~ coinList
        +VendingMachine(int shelfCount)
        +pressInsertCoin() void
        +insertCoin(Coin c) void
        +pressStartSelection() void
        +chooseProduct(int code) void
        +cancel() List~Coin~
        +restock(Item i, int code) void
    }
    class VendingMachineState {
        <<abstract>>
        +clickOnInsertCoinButton(VendingMachine m) void
        +clickOnStartProductSelectionButton(VendingMachine m) void
        +insertCoin(VendingMachine m, Coin c) void
        +chooseProduct(VendingMachine m, int code) void
        +getChange(int returnMoney) int
        +dispenseProduct(VendingMachine m, int code) Item
        +refundFullMoney(VendingMachine m) List~Coin~
        +updateInventory(VendingMachine m, Item i, int code) void
    }
    class IdleState
    class HasMoneyState
    class SelectionState
    class DispenseState
    class Inventory {
        -List~ItemShelf~ shelves
        +findItem(int code) Optional~Item~
        +addItem(Item i, int code) void
        +takeItem(int code) Item
    }
    class ItemShelf {
        -int code
        -Item item
        -boolean soldOut
    }
    class Item {
        -ItemType type
        -int price
    }
    class ItemType {
        <<enumeration>>
        COKE
        PEPSI
        JUICE
        SODA
        WATER
    }
    class Coin {
        <<enumeration>>
        PENNY
        NICKEL
        DIME
        QUARTER
    }

    VendingMachine --> VendingMachineState : has-a current state
    VendingMachineState <|-- IdleState
    VendingMachineState <|-- HasMoneyState
    VendingMachineState <|-- SelectionState
    VendingMachineState <|-- DispenseState
    VendingMachine *-- Inventory : owns
    Inventory "1" *-- "0..*" ItemShelf : owns
    ItemShelf --> Item : holds
    Item ..> ItemType : typed by
    VendingMachine ..> Coin : accumulates
    IdleState ..> HasMoneyState : transitions to
    HasMoneyState ..> SelectionState : transitions to
    HasMoneyState ..> IdleState : refund
    SelectionState ..> DispenseState : transitions to
    SelectionState ..> IdleState : refund
    DispenseState ..> IdleState : transitions to
    note for Item "construction-time invariant: price must be positive"
    note for VendingMachine "initial state = IdleState, assigned in constructor"
```

> [!info] Diagram conventions (from the vault)
> 
> - `Item.price > 0` is a **construction-time invariant** -> shown as a `note for`, not as multiplicity.
> - Enums (`ItemType`, `Coin`) get **dashed dependency** arrows, not has-a arrows.
> - The only real multiplicity is `Inventory 1 -> 0..* ItemShelf` (a genuine collection).

### 5.5 Reference implementation (Java)

> [!info] Reading guide Faithful to the video's structure. Every deviation is tagged `// [REFINED]` and justified in [[#8. Senior-architect critique]].

#### Enums and domain objects

```java
public enum Coin {
    PENNY(1), NICKEL(5), DIME(10), QUARTER(25);
    private final int value;
    Coin(int value) { this.value = value; }
    public int getValue() { return value; }
}

public enum ItemType { COKE, PEPSI, JUICE, SODA, WATER }

public class Item {
    private final ItemType type;
    private final int price;                          // minor units, never double
    public Item(ItemType type, int price) {
        if (price <= 0) throw new IllegalArgumentException("price must be positive");
        this.type = type;
        this.price = price;
    }
    public ItemType getType() { return type; }
    public int getPrice()     { return price; }
}

public class ItemShelf {
    private final int code;
    private Item item;
    private boolean soldOut = true;                   // empty until stocked
    public ItemShelf(int code) { this.code = code; }
    public int getCode()       { return code; }
    public Item getItem()      { return item; }
    public boolean isSoldOut() { return soldOut; }
    public void stock(Item item) { this.item = item; this.soldOut = false; }
    public Item take() {
        Item taken = item;
        this.item = null;
        this.soldOut = true;
        return taken;
    }
}

public class Inventory {
    private final List<ItemShelf> shelves = new ArrayList<>();

    public Inventory(int shelfCount) {
        for (int i = 0; i < shelfCount; i++) shelves.add(new ItemShelf(101 + i));
    }

    // [REFINED] Optional instead of nullable return
    public Optional<Item> findItem(int code) {
        return shelves.stream()
                .filter(s -> s.getCode() == code && !s.isSoldOut())
                .findFirst()
                .map(ItemShelf::getItem);
    }

    public void addItem(Item item, int code) {
        shelves.stream().filter(s -> s.getCode() == code).findFirst()
               .orElseThrow(() -> new IllegalArgumentException("No shelf " + code))
               .stock(item);
    }

    public Item takeItem(int code) {
        return shelves.stream().filter(s -> s.getCode() == code).findFirst()
               .orElseThrow(() -> new IllegalArgumentException("No shelf " + code))
               .take();
    }
}
```

#### Context

```java
public class VendingMachine {
    private VendingMachineState state;                         // the "mode" pointer
    private final Inventory inventory;                         // final: reference fixed, contents mutable
    private final List<Coin> coinList = new ArrayList<>();

    public VendingMachine(int shelfCount) {
        this.inventory = new Inventory(shelfCount);
        this.state = new IdleState();                          // valid at birth
    }

    // ---- Public facade: clients talk ONLY to the Context [REFINED] ----
    public void pressInsertCoin()               { state.clickOnInsertCoinButton(this); }
    public void insertCoin(Coin coin)           { state.insertCoin(this, coin); }
    public void pressStartSelection()           { state.clickOnStartProductSelectionButton(this); }
    public void chooseProduct(int code)         { state.chooseProduct(this, code); }
    public List<Coin> cancel()                  { return state.refundFullMoney(this); }
    public void restock(Item item, int code)    { state.updateInventory(this, item, code); }

    // ---- Package-private: only the state classes (same package) may drive transitions [REFINED] ----
    void setState(VendingMachineState next)     { this.state = next; }
    Inventory getInventory()                    { return inventory; }
    List<Coin> getCoinList()                    { return coinList; }
    int totalPaid() { return coinList.stream().mapToInt(Coin::getValue).sum(); }
}
```

#### State base class (all 8 operations declared once)

```java
public abstract class VendingMachineState {

    protected IllegalStateException illegal(String op) {
        return new IllegalStateException(op + " is not allowed in " + getClass().getSimpleName());
    }

    // [REFINED] default = fail loudly. The video's default is a silent no-op.
    public void clickOnInsertCoinButton(VendingMachine m)             { throw illegal("clickOnInsertCoinButton"); }
    public void clickOnStartProductSelectionButton(VendingMachine m)  { throw illegal("clickOnStartProductSelectionButton"); }
    public void insertCoin(VendingMachine m, Coin coin)               { throw illegal("insertCoin"); }
    public void chooseProduct(VendingMachine m, int code)             { throw illegal("chooseProduct"); }
    public int getChange(int returnMoney)                             { throw illegal("getChange"); }
    public Item dispenseProduct(VendingMachine m, int code)           { throw illegal("dispenseProduct"); }
    public List<Coin> refundFullMoney(VendingMachine m)               { throw illegal("refundFullMoney"); }
    public void updateInventory(VendingMachine m, Item item, int code){ throw illegal("updateInventory"); }

    // shared behavior used by two states -> a legit reason for a base CLASS
    protected List<Coin> refundAndReset(VendingMachine m) {
        List<Coin> refund = new ArrayList<>(m.getCoinList());
        m.getCoinList().clear();
        m.setState(new IdleState());
        return refund;
    }
}
```

#### Concrete states

```java
public class IdleState extends VendingMachineState {
    @Override
    public void clickOnInsertCoinButton(VendingMachine m) {
        m.setState(new HasMoneyState());                      // Idle -> HasMoney
    }
    @Override
    public void updateInventory(VendingMachine m, Item item, int code) {
        m.getInventory().addItem(item, code);                 // stay in Idle
    }
}

public class HasMoneyState extends VendingMachineState {
    @Override
    public void insertCoin(VendingMachine m, Coin coin) {
        m.getCoinList().add(coin);                            // stay in HasMoney
    }
    @Override
    public void clickOnStartProductSelectionButton(VendingMachine m) {
        m.setState(new SelectionState());                     // HasMoney -> Selection
    }
    @Override
    public List<Coin> refundFullMoney(VendingMachine m) {
        return refundAndReset(m);                             // HasMoney -> Idle
    }
}

public class SelectionState extends VendingMachineState {
    @Override
    public void chooseProduct(VendingMachine m, int code) {
        Item item = m.getInventory().findItem(code)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or sold-out code " + code));

        int paid = m.totalPaid();
        if (paid < item.getPrice()) {
            throw new IllegalStateException("Insufficient amount: paid " + paid + ", price " + item.getPrice());
        }
        if (paid > item.getPrice()) {
            getChange(paid - item.getPrice());                // same-state helper operation
        }

        // [REFINED] set state FIRST, then dispense. See the DANGER callout in section 8.
        DispenseState dispense = new DispenseState();
        m.setState(dispense);
        dispense.dispenseProduct(m, code);                    // moves to Idle when done
    }

    @Override
    public int getChange(int returnMoney) {
        System.out.println("Returning change: " + returnMoney);
        return returnMoney;
    }

    @Override
    public List<Coin> refundFullMoney(VendingMachine m) {
        return refundAndReset(m);                             // Selection -> Idle
    }
}

public class DispenseState extends VendingMachineState {
    @Override
    public Item dispenseProduct(VendingMachine m, int code) {
        Item item = m.getInventory().takeItem(code);          // update inventory
        m.getCoinList().clear();                              // [REFINED] reset balance
        System.out.println("Dispensed: " + item.getType());
        m.setState(new IdleState());                          // Dispense -> Idle
        return item;
    }
}
```

#### Driver

```java
public class Main {
    public static void main(String[] args) {
        VendingMachine vm = new VendingMachine(10);

        vm.restock(new Item(ItemType.COKE, 12), 102);          // idle: restock allowed

        vm.pressInsertCoin();                                  // Idle -> HasMoney
        vm.insertCoin(Coin.NICKEL);                            // stay (balance 5)
        vm.insertCoin(Coin.QUARTER);                           // stay (balance 30)
        vm.pressStartSelection();                              // HasMoney -> Selection
        vm.chooseProduct(102);                                 // price 12, paid 30, change 18 -> Dispense -> Idle
    }
}
```

### 5.6 Execution trace

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant M as VendingMachine
    participant I as IdleState
    participant H as HasMoneyState
    participant S as SelectionState
    participant D as DispenseState

    Note over M,I: constructor sets initial state Idle
    C->>M: pressInsertCoin()
    M->>I: clickOnInsertCoinButton(this)
    I->>M: setState(new HasMoneyState)
    C->>M: insertCoin(NICKEL)
    M->>H: insertCoin(this, NICKEL)
    C->>M: insertCoin(QUARTER)
    M->>H: insertCoin(this, QUARTER)
    Note over H: stays in HasMoney - balance 30
    C->>M: pressStartSelection()
    M->>H: clickOnStartProductSelectionButton(this)
    H->>M: setState(new SelectionState)
    C->>M: chooseProduct(102)
    M->>S: chooseProduct(this, 102)
    Note over S: price 12 - paid 30 - change 18
    S->>M: setState(new DispenseState)
    S->>D: dispenseProduct(m, 102)
    D->>M: setState(new IdleState)
```

|Step|Call|State before|Effect|State after|
|---|---|---|---|---|
|1|`new VendingMachine(10)`|-|10 empty shelves, no coins|Idle|
|2|`restock(...)`|Idle|Shelf 102 stocked|Idle|
|3|`pressInsertCoin()`|Idle|Machine ready for coins|HasMoney|
|4|`insertCoin(NICKEL)`|HasMoney|Balance 5|HasMoney|
|5|`insertCoin(QUARTER)`|HasMoney|Balance 30|HasMoney|
|6|`pressStartSelection()`|HasMoney|Ready for a code|Selection|
|7|`chooseProduct(102)`|Selection|Funds OK, change 18 returned|Dispense|
|8|(internal) dispense|Dispense|Inventory updated, balance cleared|Idle|

> [!note] Units The video says "rupees" while using nickel/quarter (US coins). Treat amounts as **abstract minor units**; the logic is unit-agnostic.

### 5.7 Optional extension from the video - the inventory model

```mermaid
flowchart LR
    VM["VendingMachine"] -->|owns| INV["Inventory"]
    INV -->|"list of"| SH["ItemShelf: code, item, soldOut"]
    SH -->|holds| IT["Item: type, price"]
```

>[!question] **WHY a separate `Inventory` class instead of `List<ItemShelf>` on the machine?** 
>
>This is the **manager/repository heuristic**: a manager is warranted when (a) a shared collection is accessed by multiple callers, (b) operations depend on cross-instance state (find-by-code across all shelves), (c) membership changes independently of any single shelf's state. Here (a) states and the operator both touch it, (b) `findItem` scans all shelves, (c) restocking changes contents without the machine's state changing. Without `Inventory`, every state class would re-implement shelf iteration.

---

## 6. Design decisions - the WHYs

| #   | Decision                                                | WHY                                                                                                                                  | Trade-off accepted                                                                                                                     |
| --- | ------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | One class per state                                     | Each state's logic is isolated -> SRP; adding a state = new class (OCP)                                                              | More classes (class proliferation)                                                                                                     |
| 2   | Base type declares **all** operations                   | The Context can delegate **blindly** (`state.op(this)`) without knowing which state is current -> polymorphism replaces conditionals | Fat interface (ISP tension): states "inherit" operations they do not support                                                           |
| 3   | Defaults in an **abstract class**                       | 23 of 32 cells are illegal; defaults avoid 23 stubs                                                                                  | Java 8 `default` methods could also do this - so the rationale is _shared default/helper behavior_, **not** per-instance field storage |
| 4   | States choose the **next state**                        | Keeps the Context closed to modification; transition logic lives beside the behavior that triggers it                                | States know their successors (coupling), transitions are scattered across classes                                                      |
| 5   | Context holds the state in a field and exposes a setter | A state needs a hook to request transition                                                                                           | A _public_ setter lets anyone corrupt the machine -> make it package-private [REFINED]                                                 |
| 6   | Initial state set in the constructor                    | Object must be valid at birth (class invariant: `state != null`)                                                                     | None                                                                                                                                   |
| 7   | `updateInventory` legal only in Idle                    | Restocking mid-transaction could change the price/availability under a customer                                                      | Operator must wait for idle                                                                                                            |
| 8   | `DispenseState` auto-fires (no user button)             | Dispensing is **system-driven**, not user-driven; no button exists for it                                                            | A _transient_ state that exists only to run one action - see critique                                                                  |
| 9   | `getChange`/`dispenseProduct` not exposed on the facade | They are **system-driven** operations invoked by states; exposing them lets users call them out of order                             | Slight mismatch: base class mixes user-driven and system-driven operations                                                             |
| 10  | `Inventory` manager                                     | See manager/repository heuristic above                                                                                               | One more class                                                                                                                         |
| 11  | `Optional<Item> findItem`                               | Absent code is a _normal_ outcome; `Optional` forces the caller to handle it                                                         | Slight verbosity                                                                                                                       |

> [!question]- Why does each operation take `VendingMachine m` as a parameter instead of storing it in the state? **Stateless states.** If `IdleState`/`HasMoneyState`/`SelectionState` hold no fields, one instance of each can be **shared** (flyweight/singleton) across all machines. Storing `m` in the state would make each state instance machine-specific. The video's `DispenseState(machine, code)` is the exception - it is stateful (holds `code`) so it cannot be shared; my refined version passes `code` to `dispenseProduct` and makes it stateless too.

### 6.1 Is the State type always an abstract class

> [!question] Why is `VendingMachineState` an abstract class and not an interface? Is the State type always abstract in the State pattern?

The State type is always an **abstraction**, but it does **not** have to be an abstract class. An interface is equally valid; the traffic light uses one.

Reasons for the abstract class in the vending machine:

1. **Default behavior:** 23 of 32 matrix cells are illegal, so a default "not allowed" body lets each state override only its legal operations.
2. **Shared helper code:** `refundAndReset` is used by two states.

Neither strictly _requires_ an abstract class: Java 8 `default` methods can supply the defaults. The decisive difference is the **helper**: interface helpers are either `public` (leaking into the contract) or `private` (invisible to implementing states). Only an abstract class gives you a `protected` helper or shared fields.

|Choose|When|
|---|---|
|**Interface**|One or two operations, no defaults, no shared code or fields (traffic light)|
|**Abstract class**|Many operations where most are illegal per state, or shared fields/helpers (vending machine)|

**Trade-off:** extending an abstract class uses up each state's single inheritance slot. See also the abstract-class-vs-interface bullet in [[#11. Principles reinforced (cross-reference)]].

### 6.2 Passing the Context into every state

> [!question] Why is the Context passed as an argument to each state method? Is it bad practice? What is the better way?

**Why it exists.** States need the Context for two things: (a) **reading or changing its data** (coins, inventory) and (b) **triggering transitions** (`setState`). Passing it as a parameter keeps the state objects **stateless**, so one instance of each can be shared across all machines. This is the standard GoF form, so it is a deliberate choice, not an accident.

**Real drawbacks:** every state sees the Context's **entire surface**, and every signature carries an extra parameter.

|Option|How|Gains|Costs|
|---|---|---|---|
|**A. Narrow interface**|State receives a small `MachineOps` interface that the Context implements|Interface segregation: the state sees only what it needs; easy to fake in tests|One extra interface; still a parameter|
|**B. Return the next state**|Operation returns the next state; the Context assigns it|States never call `setState`; removes the "overwritten state" bug class from [[#8. Senior-architect critique]] #1; the Context can log, validate or run `onEnter` in one place|Still needs data access (combine with A); operations that already return a value (e.g. `refundFullMoney`) need a result object such as `Transition(nextState, payload)`|
|**C. Constructor injection**|Each state stores the Context in a field|Cleaner signatures|States become **per-machine**, so they cannot be shared and are allocated per machine|

java

```java
// A. Narrow interface
interface MachineOps {
    void setState(VendingMachineState next);
    void addCoin(Coin c);
    int totalPaid();
}
// state: public void insertCoin(MachineOps m, Coin c)

// B. Return the next state
// state
public VendingMachineState clickOnInsertCoinButton() { return new HasMoneyState(); }
// context
public void pressInsertCoin() { state = state.clickOnInsertCoinButton(); }
```

> [!tip] Interview stance Pass the Context: it is the textbook form. If the interviewer asks how to reduce coupling, offer **A** (narrow interface) and **B** (return-next-state) as the improvement.


---

## 7. State vs Strategy vs enum-plus-switch

```mermaid
classDiagram
    class StrategyContext {
        -Strategy strategy
        +setStrategy(Strategy s) void
        +execute() void
    }
    class Strategy {
        <<interface>>
        +algorithm() void
    }
    class StateContext {
        -State state
        +request() void
    }
    class State {
        <<interface>>
        +handle(StateContext c) void
    }
    StrategyContext --> Strategy
    StateContext --> State
    State ..> StateContext : may call setState
```

|Axis|**Strategy** ([[Strategy Pattern]])|**State** (this note)|**enum + switch**|
|---|---|---|---|
|Intent|Pick an _algorithm_|Model a _lifecycle_|Label a phase|
|Who changes it|The **client / config** from outside|The **state objects themselves** from inside|The Context|
|Do siblings know each other?|No (independent)|**Yes** (states name successors)|Single place|
|Binding time|Usually bound once|Re-bound on **every** transition|N/A|
|Typical trigger|Requirement variant (pricing, assignment)|Operation outcome|Operation outcome|
|Scales with|More algorithms|More states|Poorly - `switch` everywhere|

> [!tip] Structurally identical, semantically opposite Both are "Context holds an interface, delegates to implementation". The **difference is who swaps the pointer and why**. Strategy = _"how should I do this?"_ (decided by caller). State = _"what can I do right now?"_ (decided by history). Reusing the composition-over-inheritance instinct from [[Strategy Pattern]], [[Parking Lot LLD]], and [[Elevator System LLD]] gets you the _structure_; the **Q3 test** in section 1.2 tells you which pattern it is.

⭐⭐ **Relation to [[Chain of Responsibility]]:** CoR handlers decide _whether to pass the request along_; State objects decide _which state becomes current_. Both give the "decide the next link" feel; CoR's chain is typically fixed per request, State's successor depends on the operation.

**Relation to [[Null Object Pattern]]:** the video's default state method is a silent no-op, which looks like a Null Object. But a Null Object models a legitimately _absent collaborator_; an operation invoked in a state that doesn't support it is a **protocol violation**. That deserves a loud failure, not a quiet no-op (see critique #4).

### The anti-pattern State replaces

```java
// Monolith: 8 methods x 4 branches = the same 32-cell matrix, hidden in conditionals
public void insertCoin(Coin c) {
    switch (state) {
        case IDLE      -> throw new IllegalStateException();
        case HAS_MONEY -> coinList.add(c);
        case SELECTION -> throw new IllegalStateException();
        case DISPENSE  -> throw new IllegalStateException();
    }
}
// ...7 more methods, each with the same switch. Add MAINTENANCE and edit all 8.
```

---

## 8. Senior-architect critique

> [!danger] #1 - Constructor side effect + wrapped `setState` can leave the machine in the wrong state As described in the video, `DispenseState`'s **constructor** calls `dispenseProduct`, which ends with `setState(new IdleState())`, and the caller wraps it as `m.setState(new DispenseState(m, code))`. Java evaluates the argument first: the constructor runs and sets **Idle**, _then_ the outer `setState` assigns the **DispenseState** object - **overwriting** Idle. The machine can end up stuck in Dispense. I haven't seen the repository code, so **verify by printing the state after the call** - but this is the textbook reason to never do work or transitions in constructors. Fix used above: _assign the state, then invoke the operation_. Cleaner alternative: an `onEnter` hook.
> 
> ```java
> // Context
> void setState(VendingMachineState next) {
>     this.state = next;      // assign FIRST
>     next.onEnter(this);     // THEN run entry action (may itself transition safely)
> }
> // Base state
> public void onEnter(VendingMachine m) { }   // default no-op is legitimate here
> ```

> [!warning] #2 - Public `setState` / client reaching into the state The video exposes `setState` and the demo calls `vm.getState().xxx(vm)`. That lets any caller force an illegal transition (`setState(new DispenseState(...))` with no payment). **Fix:** package-private setter, facade on the Context, states in the same package. **WHY:** the machine's protocol invariants must be enforceable _only_ by the state classes.

> [!warning] #3 - Doc/code mismatch on insufficient funds The state diagram says insufficient funds -> refund -> Idle. The code throws an exception from `chooseProduct` and **stays** in Selection. Either is defensible, but they must agree. Also: insufficient funds is a _normal business outcome_, not an exceptional one - return a result type (`Result.INSUFFICIENT_FUNDS`) or let the user add more coins. Throwing for expected flows makes the happy path depend on try/catch.

> [!warning] #4 - Silent no-op default hides bugs Default "do nothing" means `insertCoin` in Idle **silently swallows the user's coin**. Fail fast with `IllegalStateException`, or return a result the UI can render ("Press insert coin first"). Use a no-op only when "nothing happens" is a _defined_ behavior ([[Null Object Pattern]] semantics).

> [!warning] #5 - Concurrency: check-then-act (TOCTOU) `paid >= price` followed by `setState` + dispense is **check-then-act**. A physical machine is single-user, but a networked/IoT machine receives remote `restock`, telemetry, and maintenance commands concurrently. Make Context operations atomic (single lock on the Context, or a single-threaded event loop). `volatile` on `state` fixes **visibility** only - the transition touches `state`, `coinList`, and `inventory` together and needs **mutual exclusion** (`synchronized`/lock). `final` on `inventory` and `coinList` makes the **reference** immutable, not the **contents**. For multi-node scenarios see [[Distributed Concurrency Control]] (optimistic vs pessimistic).

> [!info] #6 - Money correctness
> 
> - Use integer minor units (as above) or `BigDecimal`; never `double`.
> - `getChange` in the video returns an _amount_; a real machine must **dispense coins**, which needs a **coin inventory** and a change-making algorithm (greedy works for canonical coin systems). Edge case: _exact change only_ mode when the machine cannot make change.
> - Reset the balance on every exit to Idle (refund and dispense).

> [!info] #7 - Missing states and transitions Production machines need: `OutOfService/Maintenance`, `OutOfStock`, **timeout** (idle in HasMoney for N seconds -> auto-refund), **dispense failure** (motor jam -> refund path). Each is a new class plus 1-2 edited transitions - which is the OCP payoff of the pattern. Also **persist** the current state (store the state _name_, rehydrate on reboot) so a power loss mid-transaction doesn't lose money.

> [!info] #8 - State object allocation `new HasMoneyState()` on every transition is cheap but wasteful. Stateless states -> singletons (or an `enum` implementing the state interface). Stateful states (video's `DispenseState(code)`) can't be shared. **WHY it matters:** GC churn on embedded hardware, and identity comparisons (`state == IDLE`) become possible.

> [!info] #9 - Observability and testing
> 
> - Emit **transition events** (from, to, trigger) through an [[Observer Pattern]] listener - audit trail, UI refresh, metrics. Keep the Observer's reference to the observable typed as the interface.
> - Test each state in isolation with a fake Context, plus a **parameterized test over all 32 matrix cells** asserting either the target state or `IllegalStateException`. The matrix _is_ the test plan.

> [!info] #10 - When _not_ to use State
> 
> - Few states, one operation (traffic light) -> `enum` with `next()`.
> - Dozens of states and transitions driven by data/config -> **table-driven FSM** (`EnumMap<State, Map<Event, State>>`) or a library; centralizes transitions so you can see/validate the whole graph. The State pattern _hides_ the graph across classes - great for behavior, poor for global visibility.
> - Operations grow faster than states -> every new operation edits every state class.

---

## 9. Interview playbook

### 9.1 Script (about 45 minutes)

1. **Clarify (3-5 min):** coins only or cards? change-making? cancel allowed? restock while idle? concurrency? Get _their_ state diagram confirmed.
2. **Name the states (2 min):** Idle, HasMoney, Selection, Dispense. State aloud _why_ it's State pattern (Q1-Q3 from section 1.2).
3. **Draw the state diagram (5 min)** - transitions labeled with operations.
4. **Draw the matrix (3 min)** - operations x states; mark legal cells.
5. **Class diagram (7 min):** Context, State base, concrete states, then supporting classes (Inventory, ItemShelf, Item, enums).
6. **Code (15 min):** base class -> two states -> Context -> driver. Keep each state short.
7. **Extensions (10 min):** maintenance state, timeout, coin inventory, concurrency, persistence.

### 9.2 Likely follow-ups

> [!question]- "How do you add a Maintenance state?" New `MaintenanceState extends VendingMachineState`, override only `updateInventory`/`exitMaintenance`; add one transition from Idle. **No other state class changes** (OCP). WHY it's cheap: you're adding a _column_ to the matrix.

> [!question]- "How do you add a new operation, e.g. `scanQRCode`?" Add to the base class with a default "illegal" body, then override in only the states that support it. Cost: touches the base plus every supporting state. Honest answer: **this is the pattern's weak axis**.

> [!question]- "Why not just a `switch` on an enum?" Works for few states/operations. It organizes code by operation, so each new state edits every method; illegal-transition handling is repeated; behavior can't be unit-tested per state. State pattern organizes by state, so changes are local.

> [!question]- "State vs Strategy?" Same structure, different intent: Strategy is chosen **from outside** and generally stays; State is changed **from inside** by the operations themselves and changes constantly.

> [!question]- "How do you make it thread-safe?" Serialize Context operations (lock or single-threaded executor); keep states stateless; make `state` access happen under the same lock; `volatile` alone is insufficient because transitions are compound.

> [!question]- "Can you reuse state objects?" Yes if stateless: singletons/enum constants, passing the Context as a method parameter.

### 9.3 Cheap tell-tales that you understand it

- You draw the **matrix** unprompted.
- You separate **user-driven** from **system-driven** operations.
- You volunteer **fail-fast defaults** and **package-private `setState`**.
- You say "adding a state is cheap, adding an operation is expensive."

---

## 10. Where to reuse it (links into the vault)

|Note|State candidate|Phases|
|---|---|---|
|[[Elevator System LLD]]|Elevator car|IDLE, MOVING_UP, MOVING_DOWN, DOOR_OPEN (assignment stays a Strategy: `AssignmentStrategy`)|
|[[Movie Ticket Booking System LLD]]|Seat|AVAILABLE, LOCKED, BOOKED (the LOCKED -> BOOKED race is a [[Distributed Concurrency Control]] problem, not a State problem)|
|[[Car Rental System LLD]]|Reservation|BOOKED, PICKED_UP, RETURNED, CANCELLED|
|[[Parking Lot LLD]]|Ticket / spot|ACTIVE, PAID, EXITED / FREE, OCCUPIED|
|Game notes (Tic-Tac-Toe, Snake and Ladder)|Game status|IN_PROGRESS, WON, DRAW (often an enum is enough - apply Q2)|

> [!tip] The combination principle **State answers "what may I do now?"; Strategy answers "how do I do it?"** Real systems use both: the Elevator is a State machine whose _assignment decision_ is a Strategy.

---

## 11. Principles reinforced (cross-reference)

- **Composition over inheritance:** the Context _has-a_ state; behavior varies by swapping, not subclassing the Context.
- **Abstract class vs interface:** traffic light -> interface (no shared fields/defaults). Vending -> abstract class for **shared default/helper behavior** (and per-instance storage if the base ever needs fields - interface fields are implicitly `public static final`).
- **Manager/repository:** `Inventory` over `ItemShelf`.
- **`Optional` over null:** `findItem`.
- **Client arrow points to the abstraction/facade:** callers use the Context, never a concrete state.
- **`@Override` discipline:** every state method is annotated; a signature typo would otherwise silently create a _new_ method and the default "illegal" body would run.
- **`final` = reference immutability; `volatile` = visibility, not atomicity.**
- **Enum UML:** enums shown with dashed dependencies; scalar invariants (`price > 0`) as notes.

---

## 12. Self-test

> [!question]- Q1. In one sentence, what does swapping the state pointer achieve? It changes which class handles the next call, so the Context's behavior changes without any conditional in the Context.

> [!question]- Q2. Why does the abstract base declare operations that most states don't support? So the Context can delegate uniformly without type checks; defaults cover the illegal cells.

> [!question]- Q3. Which axis is cheap and which is expensive to extend? Adding states is cheap (new class). Adding operations is expensive (edits every state).

> [!question]- Q4. What is the bug risk in a state constructor that triggers a transition? The caller's own `setState(new X(...))` runs _after_ the constructor's inner transition and overwrites it.

> [!question]- Q5. Why should `setState` not be public? It lets callers bypass the protocol (force Dispense without payment); only state classes should drive transitions.

> [!question]- Q6. When is an enum better than State? Few states, one operation, no per-state logic beyond a label or `next()`.

---

## 13. One-screen cheat sheet

```text
RECOGNIZE : lifecycle + same op behaves differently per phase + ops move phases
ROLES     : Context (holds state, delegates) | State (all ops) | ConcreteState (legal ops + next state)
DRAW      : state diagram -> operations x states matrix -> class diagram
DEFAULTS  : illegal-by-default in base class (fail fast)
GUARD     : package-private setState, facade on Context, stateless states -> singletons
EXTEND    : new state = new class (cheap) | new operation = edit all states (expensive)
AVOID     : work in constructors, public setState, silent no-ops, switch(state) in Context
PAIR WITH : Strategy (how), Observer (transition events), Distributed Concurrency Control (races)
```

