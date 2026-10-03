

> [!tldr] **Instead of returning `null` for "nothing here", return a real object that implements the same interface and does nothing (or returns safe defaults).** Callers stop asking _"is it null?"_ and just _use_ the object. Polymorphism replaces the `if (x != null)` branch. One line to remember: **replace a conditional with polymorphism**.

---

## 1. Where it fits

| Aspect           | Detail                                                                                                                                                                                           |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Category         | Behavioral (as taught in the video and most catalogs)                                                                                                                                            |
| In the GoF book? | **No.** Origin: _Void Value_ / _Null Object_ in the Pattern Languages of Program Design (PLoPD) series. Appears in Fowler's _Refactoring_ as the **Introduce / Insert Null Object** refactoring. |
| Real nature      | A **special case of [[strategy-pattern \| Strategy Pattern]] (strategy = "do nothing")** and sometimes of State                                                                                  |
| Core mechanism   | Polymorphism + a _safe default implementation_ of an interface                                                                                                                                   |
| Typical partner  | A **factory** that decides which concrete object (real or null) to hand out, see [[factory-and-abstract-factory pattern \| Factory Pattern]]                                                     |
|                  |                                                                                                                                                                                                  |

> [!info] Interview nuance If an interviewer says "name the 23 GoF patterns", Null Object is not one of them. Say so confidently, then add: _"It's a widely used idiom, a special case of Strategy, documented in PLoPD and Fowler's refactoring catalog."_ That signals depth.

---

## 2. The problem: why `null` hurts

### 2.1 What the video describes

1. A factory returns `null` for unsupported input.
2. The client calls a method on the result and gets a `NullPointerException` (NPE).
3. Engineers respond by sprinkling `if (x != null)` everywhere, often even where it is not needed, _"just for confidence"_.

```mermaid
flowchart LR
    C["Client asks for TRUCK"] --> F["VehicleFactory"]
    F -->|"not CAR, not BIKE"| N["returns null"]
    N --> D{"Client remembered<br/>the null check?"}
    D -->|"No"| X["NullPointerException<br/>= server error, bad UX"]
    D -->|"Yes"| OK["if (truck != null) truck.start()"]
```

### 2.2 WHY this is a real design problem, not just style

> [!warning] The four costs of null-returning APIs
> 
> 1. **Hidden contract.** The method signature `Vehicle getVehicle(...)` says "I return a Vehicle". It silently lies: it may return _nothing_. The compiler cannot help you.
> 2. **Responsibility leaks to every caller.** One decision (what happens when there is no vehicle?) is re-made at N call sites. Miss one and production breaks. This is a classic _shotgun surgery_ and _duplication_ smell.
> 3. **Code pollution and cognitive load.** Defensive checks bury the business logic. Readers can no longer tell which checks are _necessary_ and which are superstition.
> 4. **Failure is far from the cause.** The NPE fires where the value is _used_, not where `null` was _created_. Debugging means walking backwards through the call stack.

### 2.3 Scale argument from the video

Two classes already needed `return null` plus `!= null`. With **1000 classes and thousands of call sites**, the checks become unmanageable and inconsistently applied. The pattern moves the decision to **one place** (the null class).

---

## 3. The core idea

> [!success] The shift **Before:** absence is represented by _no object_ (`null`), so every caller must branch. **After:** absence is represented by _a real object with neutral behavior_, so callers never branch.

The Null Object:

- implements the **same interface** as real objects (so it is substitutable, see LSP in section 6),
- does **nothing** (no-op) or returns **safe default values**,
- is returned **instead of `null`**, usually by a factory/lookup.

---

## 4. Structure

### 4.1 Generic structure

```mermaid
classDiagram
    direction LR
    class Client
    class AbstractInterface {
        <<interface>>
        +operation()
    }
    class RealObject {
        +operation()
    }
    class NullObject {
        +operation()
    }
    Client ..> AbstractInterface : uses
    RealObject ..|> AbstractInterface
    NullObject ..|> AbstractInterface
```

### 4.2 Role mapping to the video's example

|Pattern role|Video's example|Responsibility|
|---|---|---|
|Abstract interface|`Vehicle`|Defines `start()`, `stop()`|
|Real objects|`Car`, `Bike`|Actual behavior + type-specific fields|
|**Null object**|`NullVehicle`|Implements `Vehicle` with no-op behavior and default field values|
|Creator / provider|`VehicleFactory`|Returns the real object, or the null object **instead of `null`**|
|Client|Calling code (`truck.start()`)|Uses `Vehicle` only, never knows if it is real|

---

## 5. Worked example: Vehicle factory

### 5.1 Class diagram

> [!note] Deviations from the transcript (intentional)
> 
> - `VehicleType` is an **enum** instead of a raw `String`: typos like `"trcuk"` become compile errors.
> - `Vehicle` exposes `getColor()` and `getSeatingCapacity()` so the video's _"default color, seating capacity zero"_ idea has a place to live. In Java, **interface fields are implicitly `public static final`**, so per-instance data must be exposed through methods, never fields on the interface.
> - `NullVehicle` is a **singleton** (see section 7).

```mermaid
classDiagram
    direction TB
    class Client
    class Vehicle {
        <<interface>>
        +start()
        +stop()
        +getColor() String
        +getSeatingCapacity() int
    }
    class Car {
        -String color
        -int seatingCapacity
        +start()
        +stop()
        +getColor() String
        +getSeatingCapacity() int
    }
    class Bike {
        -String color
        -boolean hasCarrier
        +start()
        +stop()
        +getColor() String
        +getSeatingCapacity() int
    }
    class NullVehicle {
        -NullVehicle INSTANCE$
        -String DEFAULT_COLOR$
        -int DEFAULT_CAPACITY$
        +getInstance() NullVehicle$
        +start()
        +stop()
        +getColor() String
        +getSeatingCapacity() int
    }
    class VehicleFactory {
        +getVehicle(VehicleType) Vehicle$
    }
    class VehicleType {
        <<enumeration>>
        CAR
        BIKE
        TRUCK
    }
    Client ..> Vehicle : uses
    Client ..> VehicleFactory : asks
    Car ..|> Vehicle
    Bike ..|> Vehicle
    NullVehicle ..|> Vehicle
    VehicleFactory ..> Vehicle : returns
    VehicleFactory ..> VehicleType : switches on
    VehicleFactory ..> Car : creates
    VehicleFactory ..> Bike : creates
    VehicleFactory ..> NullVehicle : returns shared instance
```

> [!info] Diagram conventions used (vault standards)
> 
> - **Client points at the interface** (`Vehicle`), never at `Car`/`Bike`/`NullVehicle`. The factory is the _only_ place that knows concrete types. It is a separate role from "Client"
> - The enum gets a **dashed `..>` dependency**, not a has-a arrow.
> - `TRUCK` exists in the enum but the factory does not support it yet. That is deliberately realistic: _enum grows faster than factory_.

### 5.2 Code (Java)

```java
// ---------- Abstraction ----------
public interface Vehicle {
    void start();
    void stop();
    String getColor();
    int getSeatingCapacity();
}
```

```java
// ---------- Real objects ----------
public class Car implements Vehicle {
    private final String color;
    private final int seatingCapacity;

    public Car(String color, int seatingCapacity) {
        this.color = color;
        this.seatingCapacity = seatingCapacity;
    }

    @Override public void start() { System.out.println("Car engine started"); }
    @Override public void stop()  { System.out.println("Car engine stopped"); }
    @Override public String getColor() { return color; }
    @Override public int getSeatingCapacity() { return seatingCapacity; }
}

public class Bike implements Vehicle {
    private final String color;
    private final boolean hasCarrier;   // bike-specific field

    public Bike(String color, boolean hasCarrier) {
        this.color = color;
        this.hasCarrier = hasCarrier;
    }

    @Override public void start() { System.out.println("Bike kick-started"); }
    @Override public void stop()  { System.out.println("Bike stopped"); }
    @Override public String getColor() { return color; }
    @Override public int getSeatingCapacity() { return 2; }
}
```

```java
// ---------- The Null Object ----------
public final class NullVehicle implements Vehicle {

    private static final NullVehicle INSTANCE = new NullVehicle();
    private static final String DEFAULT_COLOR = "NA";
    private static final int DEFAULT_CAPACITY = 0;

    private NullVehicle() { }                       // no one else can create it

    public static NullVehicle getInstance() { return INSTANCE; }

    @Override public void start() { /* intentionally no-op */ }
    @Override public void stop()  { /* intentionally no-op */ }
    @Override public String getColor() { return DEFAULT_COLOR; }
    @Override public int getSeatingCapacity() { return DEFAULT_CAPACITY; }
}
```

```java
// ---------- Factory: the ONLY place that decides real vs null ----------
public enum VehicleType { CAR, BIKE, TRUCK }

public final class VehicleFactory {
    private VehicleFactory() { }

    public static Vehicle getVehicle(VehicleType type) {
        Objects.requireNonNull(type, "type must not be null"); // null INPUT is a bug, fail fast
        return switch (type) {
            case CAR  -> new Car("Red", 5);
            case BIKE -> new Bike("Black", true);
            default   -> NullVehicle.getInstance();            // never return null
        };
    }
}
```

```java
// ---------- Client ----------
public class Main {
    public static void main(String[] args) {
        Vehicle truck = VehicleFactory.getVehicle(VehicleType.TRUCK);
        truck.start();   // no null check, no NPE, silently does nothing
    }
}
```

### 5.3 Before vs after (behavior)

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant F as VehicleFactory
    Note over C,F: BEFORE - factory returns null
    C->>F: getVehicle(TRUCK)
    F-->>C: null
    alt client forgot the check
        C->>C: truck.start()
        Note right of C: NullPointerException
    else client has the check
        C->>C: if (truck != null) truck.start()
    end
```

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant F as VehicleFactory
    participant N as NullVehicle
    Note over C,N: AFTER - factory returns the null object
    C->>F: getVehicle(TRUCK)
    F-->>C: NullVehicle.getInstance()
    C->>N: start()
    N-->>C: returns (no-op)
    Note right of C: No branch, no exception
```

> [!success] What changed structurally The `if (x != null)` **moved from N call sites into zero call sites**. The _"what does absence mean?"_ decision now lives in exactly one class: `NullVehicle`.

---

## 6. WHY it works (the reasoning a senior should articulate)

1. **Polymorphism replaces conditionals.** The branch "real vs missing" is resolved by the runtime dispatching to a different `start()`, not by caller `if`s. This is the same instinct as [[strategy-pattern | Strategy Pattern]] : _replace `if/else` on type with objects_.
2. **Tell, Don't Ask.** Callers _tell_ the vehicle to start instead of _asking_ whether it exists first. Fewer questions about state, fewer places to be wrong.
3. **[[Liskov Substitution Principle]] (LSP), with a caveat.** `NullVehicle` is a `Vehicle` and callers should not need to know. But LSP is about _behavioral_ substitutability. If a caller assumes "after `start()` the vehicle is running", the null object **violates that postcondition**. So the contract of the interface must be written so that _"no-op is a legal outcome"_ (see critique 9.2).
4. **Open/Closed.** Adding a new "absence" behavior (e.g. log a metric) happens inside `NullVehicle`; callers are untouched.
5. **Single Responsibility.** Callers handle business logic; the null class owns _absence semantics_.
6. **Contract moves into the type system.** The method `getVehicle` now truthfully means _"I always give you a usable Vehicle"_.

---

## 7. Design decisions and their WHYs

|Decision|Choice|WHY|
|---|---|---|
|Implement the **same interface** as real objects|Mandatory|Substitutability is the entire point. A "null class" with a different type brings back casts and checks.|
|Make it a **singleton** (one shared instance)|Recommended|It is **stateless and immutable**, so sharing is free and thread-safe. Avoids allocating a new object per miss; enables `==` identity comparison if ever needed.|
|`final` class + private constructor|Recommended|Nobody should subclass a null object and add behavior or state. Prevents "null object with a secret mutable counter".|
|**Stateless / immutable**|Strongly recommended|A mutable null object becomes shared global state. Concurrency bugs and cross-test leakage appear. If you find yourself adding state, you probably need a _real_ default object, not a null object.|
|Interface vs abstract class for the abstraction|**Interface** here|`Vehicle` carries no per-instance state; the contract is purely behavioral. (Vault heuristic: choose abstract class only when **per-instance field storage** is needed, since interface fields are implicitly `public static final`. See [[Chain of Responsibility]], [[Observer Pattern]].)|
|Default **field values** (color, capacity 0)|Expose via getters returning constants|The video puts defaults on `NullVehicle`. In Java, keep them as `private static final` constants and expose via the interface's getters. Never mutable instance fields.|
|Where to return it|**Single choke point** (factory / repository / lookup)|If three methods can produce "nothing", all three must return the null object. One missed path = NPE returns. Centralize creation.|
|Naming|`NullVehicle`, `NoOpVehicle`, `EmptyVehicle`, `UnknownVehicle`|Name should say _"intentionally inert"_. `NoOp...` is the clearest for behavior-only objects.|
|`@Override` on every method|Always|Without it, a typo in a signature creates a new method and the null object silently stops being null-safe. (Vault heuristic: `@Override` discipline.)|
|Fail-fast on null **arguments**|`Objects.requireNonNull`|The pattern fixes null **returns**. It does not fix null **inputs**. Do not conflate them.|

---

## 8. Benefits (as the video lists, plus the reasons behind them)

- **Cleaner code**: no repetitive `!= null` guards. _Because the guard logic lives once, in the type._
- **Lower NPE risk**: every path returns a callable object. _Because "absence" is now a value, not the lack of one._
- **Better readability**: business logic reads as intent. _Because defensive noise is removed._
- **Easy testing (bonus)**: a null object doubles as a stub or fake for an unavailable dependency (database, notifier, logger).
- **Consistent absence behavior across the codebase (bonus)**: one definition of "nothing", not N interpretations.

---

## 9. Senior engineering critique (beyond the transcript)

> [!danger] The biggest risk: it can hide real bugs The pattern converts a **loud failure** (NPE) into a **silent no-op**. If `TRUCK` is _supposed_ to be supported and someone forgot to add it to the factory, the system quietly "starts" nothing and the user sees no error. You traded a crash for **silent wrong behavior**, which is often worse in production.

### 9.1 Is absence a _valid outcome_ or an _error_?

This is the central design question. The pattern only fits when **"do nothing" is a correct, business-valid response.**

|Situation|Right tool|
|---|---|
|Absence is **normal and harmless** (no logger configured, no discount, no listeners)|**Null Object**|
|Absence is a **business outcome the caller must act on** (no car available to rent, parking lot full)|`Optional<T>` or a result type|
|Absence means **caller or config bug** (invalid type, missing mandatory dependency)|**Throw** (`IllegalArgumentException`, `NoSuchElementException`)|

> [!example] Applying it to earlier vault notes
> 
> - [[Car Rental System LLD]]: `findAvailableCar(...)` should return `Optional<Car>`, **not** a `NullCar`. "No car available" must change what the user sees (show "unavailable", suggest another date). A null car would silently "rent" nothing. This is the vault's **`Optional` over nullable returns** heuristic: Optional _forces_ the decision; Null Object _hides_ it.
> - [[Parking Lot LLD]]: `findFreeSlot()` returning a `NullSlot` would let the system issue a ticket for a nonexistent slot. Same reasoning: `Optional<Slot>`.
> - Contrast: a `NoOpNotifier` when notifications are disabled is a perfect Null Object use. Skipping is _exactly_ the correct behavior.

### 9.2 LSP strain and contract design

`NullVehicle.start()` does nothing, yet `Car.start()` starts an engine. If any caller relies on the _effect_, substitutability is broken. Mitigations:

- Document in the interface Javadoc: _"Implementations may be inert; callers must not assume side effects occurred."_
- Prefer interfaces whose methods are **commands with optional effect** (notify, log, track), not ones whose result drives control flow.

### 9.3 Value-returning methods are the hard part

`void` methods are trivial: do nothing. Methods that **return values** force you to invent an answer:

- `getSeatingCapacity()` returning `0` is plausible. `getPrice()` returning `0` can be a **financial bug** (free vehicle!). `getId()` returning `-1` leaks a sentinel.
- Rule of thumb: if you cannot defend the default as **_semantically** true_, the object is **not a good Null Object candidate**. Use `Optional` or throw.

### 9.4 The `isNull()` escape hatch is a smell

Some implementations add `boolean isNull()` or clients write `instanceof NullVehicle`. That **re-introduces the null check**, just with extra steps. If clients truly need to branch on absence, that is a signal absence is a _business outcome_, so use `Optional`.

### 9.5 Partial adoption is worse than none

If _one_ code path still returns raw `null`, clients that dropped their checks now **NPE in prod**. Protect the boundary:

- Annotate with `@NonNull`/`@Nullable` and enforce with static analysis (e.g. NullAway, Checker Framework, IDE inspections).
- Add a **contract test**: `assertNotNull(factory.getVehicle(t))` for **every enum value**.
- In code review, any `return null;` in a method that returns an abstraction should be questioned.

### 9.6 Other production considerations

- **Observability.** Silent no-ops are invisible. Consider a **debug log or a counter metric** in the null object (`null_vehicle_requests_total`) so misconfigurations show up in dashboards. Keep it side-effect-light so the object stays safe.
- **Persistence and serialization.** Never persist or expose a null object as real data. Mapping layers (DB, JSON) should translate it back to _absent_ (`null`/missing field/HTTP 404) at the system boundary. Null Object is an **in-process** convenience, not a data-model concept.
- **Equality and caching.** Singleton makes `==` safe. Do not put it in a `Set`/`Map` as if it were a real entity.
- **Thread-safety.** Free **only because** it is stateless and immutable. The moment someone adds a mutable field, it is shared mutable state.
- **Enum/factory drift.** `TRUCK` in the enum with no factory case silently routes to the null object. Prefer an exhaustive `switch` (no `default`) so the compiler flags unhandled enum values, and keep the null-return as an _explicit, deliberate case_.
- **Language context.** Kotlin/Swift non-nullable types and Rust's `Option` handle this at the type system level. In Java, `Optional` is for **return types**, not fields/parameters, so the pattern still earns its place.

> [!warning] Common mistakes
> 
> |Mistake|Consequence|
> |---|---|
> |Null object holds mutable state|Shared global state, concurrency bugs|
> |Returns "plausible" fake values (price = 0)|Silent business-logic bugs|
> |Some paths still return `null`|NPE in code that dropped its checks|
> |Used where absence is an error|Failures become invisible|
> |Clients check `instanceof NullX`|Defeats the whole pattern|
> |Creates a new instance per call|Pointless allocations, breaks identity|
> |Forgets `@Override`|Typo creates a new method, null-safety is lost silently|

---

## 10. When to use, and when not to

### 10.1 Decision flow

```mermaid
flowchart TD
    A["A method may have 'nothing' to return"] --> B{"Is 'do nothing' a<br/>correct, safe response?"}
    B -->|"Yes"| C{"Are default return values<br/>semantically true?"}
    B -->|"No, caller must react"| D["Use Optional or a Result type"]
    C -->|"Yes or void methods"| E["Use Null Object"]
    C -->|"No, e.g. price = 0 lies"| D
    A --> F{"Is absence a<br/>programming or config error?"}
    F -->|"Yes"| G["Throw fast, do not hide it"]
```

### 10.2 Use it when

- You want to **avoid null checks** and a no-op default is genuinely correct.
- The abstraction is **behavioral** (loggers, notifiers, strategies, handlers, listeners).
- Absence is **common and unremarkable**, so it deserves a first-class representation.
- You want a **safe stub** for a missing dependency in tests or local environments.

### 10.3 Avoid it when

- Absence needs **distinct handling** or user-visible feedback.
- The "null" behavior would be **complex or stateful** (that is no longer a null object, it is a default object or a real strategy).
- Hiding the failure would **mask a genuine defect**.
- The abstraction is a **data-only entity** where fake default values would be misleading.

### 10.4 Comparison table

| Aspect                      | `null`                        | `Optional<T>`                 | **Null Object**        | Throw exception               |
| --------------------------- | ----------------------------- | ----------------------------- | ---------------------- | ----------------------------- |
| Caller must handle absence? | No (but crashes if forgotten) | **Yes, enforced by type**     | **No, by design**      | Yes (must catch or propagate) |
| Failure visibility          | NPE far from cause            | Explicit                      | **Silent** (risk)      | Loud, at the cause            |
| Best for                    | Avoid                         | Lookups with business meaning | Safe no-op defaults    | Invalid state or input        |
| Boilerplate at call sites   | `if != null` everywhere       | `isPresent`/`orElse`          | **None**               | try/catch                     |
| Needs an extra class?       | No                            | No                            | **Yes, per hierarchy** | No                            |

---

## 11. Relationship to other patterns (vault cross-links)

| Pattern                                  | Connection                                                                                                                                                                                                 |
| ---------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| [[strategy-pattern]]                     | Null Object **is** a degenerate strategy: `NoOpStrategy`. E.g. `NoDiscountStrategy` in a pricing engine instead of `if (discount != null)`. Same composition-over-inheritance instinct.                    |
| [[factory-and-abstract-factory pattern]] | Factories are the natural **choke point** that decides "real or null". A factory's `default` branch is where `return null` traditionally lives.                                                            |
| [[chain-of-responsibility]]              | The **end-of-chain** problem: instead of `if (next != null) next.handle(req)` in every handler, set `next = NullHandler`. Terminates cleanly, removes the guard. Excellent interview example.              |
| [[observer-pattern]]                     | A subject with no observers, or an optional listener, can use a `NoOpObserver` rather than null-checking before notify.                                                                                    |
| [[decorator-pattern]]                    | An "identity decorator" that delegates straight through is structurally a null-like object. Useful as a neutral element in a decorator chain.                                                              |
| [[proxy-pattern]]                        | Do not confuse them: Proxy **controls access** to a real object; Null Object **stands in for the absence** of one. A "do-nothing proxy" is not a null object because a real target still exists behind it. |
| State pattern                            | A `NullState` (or terminal state) that ignores all events is a null object inside a state machine.                                                                                                         |

> [!info] Vault heuristics applied in this note
> 
> - **Composition and polymorphism over conditionals** (Strategy lineage).
> - **`Optional` over nullable returns for lookups** (Car Rental): reaffirmed, and sharpened to _"Optional when absence matters, Null Object when absence is harmless"_.
> - **Interface vs abstract class** decided by per-instance state need: `Vehicle` is an interface because it holds no per-instance storage.
> - **Client arrows target the interface**, and the factory is a separate role from the client.
> - **`@Override` discipline** and **enums get `..>` dependencies**, not has-a arrows.

---

## 12. Real-world examples

- **Logging:** a no-op logger instead of `if (logger != null)`. SLF4J ships a `NOPLogger` for exactly this reason.
- **Collections:** returning `Collections.emptyList()` instead of `null` is the same idea applied to collections. Never return `null` for a collection.
- **Caching:** Spring has a `NoOpCacheManager` for running with caching disabled.
- **Streams:** a null/discarding `OutputStream` for "write nowhere".
- **Feature toggles:** a `NoOpNotificationService` when notifications are turned off.
- **Trees and linked structures:** empty/sentinel nodes so traversal logic needs no `null` checks on children.
- **Pricing:** `NoDiscount` instead of a nullable discount.

---

## 13. Interview Q&A

> [!question]- Q1. Why not just add null checks? They duplicate one decision at N call sites, are easy to forget, pollute logic, and the compiler cannot enforce them. The pattern centralizes the decision once, in a type.

> [!question]- Q2. Is Null Object a GoF pattern? Which category? No. It is catalogued in PLoPD and Fowler's refactoring work. It is usually listed as behavioral and is best understood as a **special case of Strategy** (strategy = do nothing).

> [!question]- Q3. Null Object vs `Optional`: which one and when? `Optional` when absence is **meaningful** and the caller must decide (no car available). Null Object when absence is **harmless** and a no-op is the correct behavior (disabled notifier). Optional _forces_ handling; Null Object _removes the need_.

> [!question]- Q4. What are the downsides? Can mask real bugs (silent failure), strains LSP if callers expect effects, awkward for value-returning methods, adds one extra class per hierarchy, and partial adoption reintroduces NPEs.

> [!question]- Q5. Why make the null object a singleton and stateless? It has no state, so one shared instance is safe, allocation-free, and thread-safe. Any mutable state turns it into shared global state.

> [!question]- Q6. How do you keep the team from reintroducing `null` returns? Annotations plus static analysis (NullAway, IDE inspections), contract tests over every factory input, code review rules, and a clearly documented "never return null" policy for abstraction-returning methods.

> [!question]- Q7. Does the pattern solve null _arguments_? No. It only addresses null **returns**. For arguments, fail fast with `Objects.requireNonNull` or validation at the boundary.

> [!question]- Q8. Give a use inside Chain of Responsibility. Make the last handler's `next` a `NullHandler` that does nothing. Every handler can then call `next.handle(req)` unconditionally.

> [!question]- Q9. How do you make a null object observable without breaking the pattern? Add a debug log or counter metric inside the no-op methods. Keep it free of business side effects and keep the class stateless (counters belong in a metrics registry, not in the object).

---

## 14. Cheat sheet

> [!tldr] Revision card
> 
> - **Problem:** returning `null` pushes `!= null` checks onto every caller; forgotten checks cause NPEs.
> - **Fix:** return an object that implements the same interface and does nothing (or safe defaults).
> - **Mechanism:** polymorphism replaces the conditional.
> - **Roles:** `Interface`, `RealObject(s)`, `NullObject`, `Factory/Provider`, `Client`.
> - **Make the null object:** `final`, stateless, singleton, `@Override` everything.
> - **Use when:** a no-op is a _correct_ answer (logger, notifier, strategy, end-of-chain).
> - **Avoid when:** absence needs handling (use `Optional`) or signals a bug (throw).
> - **Biggest risk:** silent failure that hides defects.
> - **Mantra:** _"Optional when absence matters, Null Object when absence is harmless, exception when absence is a bug."_

