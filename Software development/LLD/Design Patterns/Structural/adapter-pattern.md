

> [!tldr] **Adapter** is a _structural_ pattern that sits between a **client** that expects interface **A** and an existing component that exposes incompatible interface **B**. It **implements A** (is-a) and **holds a reference to B** (has-a), translating every call from A-shape to B-shape, so neither the client nor the existing component has to change.

> [!info] Terminology map (transcript → GoF) The transcript uses its own names. The speaker's _"adaptive"_ is the transcription of **Adaptee**.
> 
> |Transcript term|GoF term|Role|
> |---|---|---|
> |Client|**Client**|Wants to use a service, but only speaks the _expected_ interface|
> |Adapter interface (`request()`)|**Target**|The interface the client expects|
> |Concrete adapter class|**Adapter**|Implements Target, wraps Adaptee, does the translation|
> |Adaptive / existing interface|**Adaptee**|Existing, incompatible component that already works and that we usually cannot change|

---

## 1. The core idea (the WHY)

The pattern exists because of one recurring situation: **a component that works is incompatible with the code that needs it, and you cannot or should not modify either side.**

- The Adaptee may be a **third-party library, external service, legacy module, or shipped product**. You do not own the code, or changing it is risky and expensive.
- The Client may be **dozens of call sites** written against a stable contract. Changing the contract means touching all of them.

> [!success] Why an adapter instead of editing either side  
> **Open/Closed Principle:** extend behaviour by adding a new class, never by modifying working code on either side.  
> **Single Responsibility:** "translate between formats" becomes the _only_ job of one class instead of being smeared across every consumer.  
> **Dependency Inversion:** the client depends on an abstraction it owns (Target), not on a vendor's shape.

---

## 2. UML structure

The transcript highlights something worth remembering: **Adapter is one of the few patterns that uses both relationships at once**.

|Relationship|Between|Meaning|
|---|---|---|
|**is-a** (realization/inheritance)|Concrete Adapter → Target interface|So the client can use the adapter _as_ the thing it expects|
|**has-a** (association/composition)|Concrete Adapter → Adaptee|So the adapter can _delegate_ to the existing component|

### Generic structure

```mermaid
classDiagram
    class Client
    class Target {
        <<interface>>
        +request()
    }
    class Adapter {
        -Adaptee adaptee
        +request()
    }
    class Adaptee {
        +specificRequest()
    }

    Client --> Target : depends on
    Target <|.. Adapter : is-a (implements)
    Adapter --> Adaptee : has-a (delegates to)
```

> [!warning] Arrow discipline (carried over from the Proxy note) The **Client arrow points to the `Target` interface, never to the concrete `Adapter`.** The code that _constructs_ `new Adapter(new Adaptee())` is a **different role** (factory / DI container / composition root / `main`). It is not "the Client" and should not be drawn as the same box. See [[Proxy Design Pattern]], where this exact mistake was caught and corrected.

### Control flow

```mermaid
sequenceDiagram
    participant C as Client
    participant A as Adapter
    participant X as Adaptee
    C->>A: request()  (expected shape)
    A->>X: specificRequest()  (existing shape)
    X-->>A: raw result (existing format)
    A->>A: translate / convert
    A-->>C: result (expected format)
```

---

## 3. Real-world examples from the transcript

### 3.1 Power adapter and socket (the canonical analogy)

- Socket has a **square** pin layout; the device plug is **oval**. Incompatible, so you cannot plug in directly.
- The travel adapter has a **square side** (fits the socket) and a **round/oval side** (fits the device).
- Mapping: **device = Client**, **adapter = Adapter**, **socket = Adaptee / existing interface**.

> [!info] Why the analogy is good The adapter changes _nothing_ about the socket or the device. It does not add electricity, it only changes the _shape of the connection_. That is the exact discipline a software adapter should have: **translate shape, do not invent behaviour.**

### 3.2 Phone charging cable (USB-C)

Same structure: the phone needs charging, the wall socket cannot connect to it directly, and **the cable is the adapter**. It has a USB-C end the phone understands and knows how to talk to the socket side.

### 3.3 XML server and JSON client

- Server returns **XML**. Client wants **JSON**. They are incompatible.
- An adapter sits in between, **converts XML to JSON**, and returns it. All conversion logic lives in the adapter.

### 3.4 Company vs external component (the most important interview framing)

This is the use case the speaker flags explicitly as a frequent interview question: _"How do you handle a request or response that differs from what you wanted?"_ The answer is **Adapter**.

**Scenario:** your company has **10 components** all consuming an external component. Today the external system returns value `1`. Tomorrow they change it to `1#`.

```mermaid
flowchart LR
    subgraph WITHOUT["Without adapter: every consumer breaks"]
        direction LR
        C1[Component 1] --> EXT1[External]
        C2[Component 2] --> EXT1
        C3[Component ...10] --> EXT1
    end
    subgraph WITH["With adapter: one change, one place"]
        direction LR
        D1[Component 1] --> AD[Adapter]
        D2[Component 2] --> AD
        D3[Component ...10] --> AD
        AD --> EXT2[External]
    end
```

- **Without adapter:** all 10 components parse the external format directly, so **10 places break** and 10 places need a fix.
- **With adapter:** the 10 components read only from the adapter. The adapter still returns `1` (the company's expected form) even though the external now sends `1#`. The adapter "**massages**" the data. **Only one class changes.**

> [!success] The principle to state in an interview **An adapter localizes the blast radius of an external change.** It is a _change-absorption boundary_ between your domain and something you do not control.

### 3.5 Weight machine (pounds to kilograms), the coded example

- An existing product, the **weight machine**, returns weight in **pounds**. Example: infant weight machine returns **28 lb**. Infants cannot stand, so this is a different machine type, but it exposes the same pounds-based interface.
- A new client only understands **kilograms**.
- The product is already built and working, so **do not rewrite it**. Add an adapter that calls the machine, converts pounds to kg, and returns kg.

---

## 4. The coded example (Java)

### 4.1 Class diagram

```mermaid
classDiagram
    class Client
    class WeightMachineAdapter {
        <<interface>>
        +getWeightInKg() double
    }
    class WeightMachineAdapterImpl {
        -WeightMachine weightMachine
        +getWeightInKg() double
    }
    class WeightMachine {
        <<interface>>
        +getWeightInPound() double
    }
    class BabyWeightMachine {
        +getWeightInPound() double
    }

    Client --> WeightMachineAdapter : depends on
    WeightMachineAdapter <|.. WeightMachineAdapterImpl : is-a
    WeightMachineAdapterImpl --> WeightMachine : has-a / delegates
    WeightMachine <|.. BabyWeightMachine
```

|Transcript class|GoF role|
|---|---|
|`WeightMachine` / `BabyWeightMachine`|**Adaptee** (existing, returns pounds)|
|`WeightMachineAdapter` (interface)|**Target** (what the client expects: kg)|
|`WeightMachineAdapterImpl`|**Concrete Adapter**|
|Client code|**Client**|

### 4.2 Adaptee: the existing product

```java
// Existing interface: already shipped, we do not want to touch it.
public interface WeightMachine {
    double getWeightInPound();
}

// One concrete existing machine. Different machine types, same pound-based contract.
public class BabyWeightMachine implements WeightMachine {
    @Override
    public double getWeightInPound() {
        return 28; // infant weight in pounds
    }
}
```

### 4.3 Target: what the client expects

```java
// Expected interface: the client only understands kilograms.
public interface WeightMachineAdapter {
    double getWeightInKg();
}
```

### 4.4 Concrete Adapter: translation lives here

```java
public class WeightMachineAdapterImpl implements WeightMachineAdapter {

    private static final double KG_PER_POUND = 0.453592;

    // has-a: adapter holds the adaptee, typed as the INTERFACE
    private final WeightMachine weightMachine;

    public WeightMachineAdapterImpl(WeightMachine weightMachine) {
        this.weightMachine = weightMachine;
    }

    @Override
    public double getWeightInKg() {
        double pounds = weightMachine.getWeightInPound();   // talk to existing interface
        return pounds * KG_PER_POUND;                       // conversion logic
    }
}
```

### 4.5 Client

```java
public class Main {
    public static void main(String[] args) {
        // Composition root: this is where concrete types are wired together.
        WeightMachineAdapter adapter =
                new WeightMachineAdapterImpl(new BabyWeightMachine());

        // From here on, the client knows ONLY the Target interface.
        System.out.println(adapter.getWeightInKg()); // 28 * 0.453592 = 12.700576
    }
}
```

### 4.6 Step-by-step trace

1. Client calls `adapter.getWeightInKg()` (the only method it knows).
2. Control enters `WeightMachineAdapterImpl`, which **knows how to talk to the existing product** because it holds a `WeightMachine`.
3. It calls `getWeightInPound()` and receives `28`.
4. It converts pounds to kg: `28 * 0.453592 = 12.700576`.
5. It returns kg, and the client never learns that pounds ever existed.

### 4.7 Why each design decision is made

> [!info] WHY the adapter holds `WeightMachine` (interface), not `BabyWeightMachine` Typing the field as the **interface** means **one adapter works for every machine type**: baby, adult, industrial, a future vendor's. If it held the concrete class you would need one adapter per machine, a combinatorial duplicate. Same rule as the Observer note: _hold references as the interface to preserve polymorphism._

> [!info] WHY the Target is a separate interface The client must depend on an **abstraction it owns**. If the client depended on `WeightMachineAdapterImpl`, you could not swap in a different adapter (e.g. a test stub, a kg-native machine that needs no conversion) without editing the client.

> [!info] WHY `final` on the adaptee field + constructor injection The adapter is stateless apart from its collaborator. Constructor injection makes the dependency explicit and testable. `final` guarantees _reference_ immutability (not content immutability, as established in [[design-principles]]).

> [!info] WHY `@Override` On both `getWeightInPound` and `getWeightInKg`: a signature typo would otherwise silently create a _new_ method instead of a compile error.

---

## 5. Pattern classification: why Structural?

The transcript's reasoning: the three GoF families are **Creational, Structural, Behavioural**. Structural patterns are about **clubbing together two or more objects/interfaces to compose a bigger structure that solves a bigger problem**. Adapter joins two otherwise-incompatible interfaces into one working whole, so it is **Structural**.

|Family|Question it answers|Adapter fit|
|---|---|---|
|Creational|_How are objects created?_|No|
|**Structural**|_How are objects composed / connected?_|**Yes**|
|Behavioural|_How do objects communicate / divide responsibility?_|No|

---

# 6. Class Adapter vs Object Adapter (NOT IMP)

> [!info] Beyond the transcript, but a classic interview follow-up The transcript implements the **Object Adapter** (via composition). The other variant is the **Class Adapter** (via inheritance).

| Aspect       | **Object Adapter** (transcript's approach)   | **Class Adapter**                                                                                                          |
| ------------ | -------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| Mechanism    | **Composition**: holds an Adaptee reference  | **Inheritance**: extends Adaptee                                                                                           |
| Java support | Fully supported                              | Limited. Java has **single class inheritance**, so you cannot extend Adaptee if the adapter already extends something else |
| Flexibility  | Can adapt Adaptee **and all its subclasses** | Bound to one concrete Adaptee                                                                                              |
| Coupling     | Loose                                        | Tight (inherits Adaptee internals)                                                                                         |
| Verdict      | **Preferred**                                | Rarely used in Java                                                                                                        |


---

## 7. Adapter vs look-alike patterns (high-yield interview comparison)

All of these are wrappers, and interviewers love asking you to separate them. The discriminator is **what happens to the interface**.

|Pattern|Interface of wrapper vs wrapped|Intent|
|---|---|---|
|**Adapter**|**Different**: converts B into A|Make **incompatible** things work together|
|**Proxy** ([[Proxy Design Pattern]])|**Same**|**Control access** (lazy load, auth, caching)|
|**Decorator** ([[Decorator Design Pattern]])|**Same**|**Add behaviour** dynamically, stackable|
|**Facade**|**New, simplified** over many classes|**Simplify** a complex subsystem|
|**Bridge**|Designed upfront|Separate abstraction from implementation so both vary independently|
|**Composite** ([[Composite Design Pattern]])|Same for leaf and composite|Treat part and whole uniformly|

> [!tip] Memory hook **Adapter = new face for an old thing. Decorator = same face, extra powers. Proxy = same face, gatekeeper. Facade = one friendly face for many things.** Also: **Adapter is usually _retrofitted_ after the mismatch is discovered; Bridge is _planned_ up front.**

---

## 8. Where you will meet it in real code

> [!info] Beyond the transcript, verified-by-recall Java and framework examples
> 
> - `Arrays.asList(array)`: adapts an **array** to the `List` interface.
> - `InputStreamReader`: adapts a byte-oriented `InputStream` to the character-oriented `Reader`.
> - `Executors.callable(Runnable)`: adapts `Runnable` to `Callable`.
> - Spring MVC `HandlerAdapter`: lets `DispatcherServlet` invoke controllers of different shapes uniformly.
> - Payment gateway wrappers: one internal `PaymentProcessor` interface, adapters for Stripe, Razorpay, PayPal, each translating to the vendor SDK.
> - Anti-Corruption Layer in Domain-Driven Design is the architectural-scale cousin of Adapter.

---

## 9. Interview question bank

1. **What is the Adapter pattern?** Bridge between an existing interface and an expected interface. Implements the expected one, wraps the existing one.
2. **Which relationships does it use, and where?** **Is-a** (adapter to target) and **has-a** (adapter to adaptee). Rare to have both in one pattern.
3. **Why structural and not behavioural?** It composes interfaces into a larger working structure; it does not define how objects interact over time.
4. **How would you handle an external service changing its response format?** Put an adapter between your domain and the service so only the adapter changes (the 10-components scenario).
5. **Object adapter vs class adapter, and which would you pick in Java?** Object adapter, because of single inheritance and the composition-over-inheritance rule.
6. **Adapter vs Decorator vs Proxy vs Facade?** Use the interface-change table in section 7.
7. **Can one adapter serve many adaptees?** Yes, if it depends on the Adaptee's _interface_ (as `WeightMachineAdapterImpl` does with `WeightMachine`).
8. **Give a real-world analogy.** Travel plug adapter / USB-C cable.
9. **Does an adapter violate any SOLID principle?** It _upholds_ OCP, SRP, and DIP. It can drift into violating SRP if business logic leaks into it (see critique).

---

## 10. Senior-architect critique (production-readiness gaps not in the transcript)

> [!danger] 10.1 `double` for unit conversion is a smell `double` is fine for a tutorial, but in production unit conversion should use a **value object** (`Weight` carrying value plus unit) or `BigDecimal` where precision and rounding policy matter (medical, billing, regulated measurement). Returning a bare `double` named `InKg` encodes the unit in the _method name only_, so nothing stops a caller from treating it as pounds. A `Weight` type makes the wrong thing unrepresentable. This echoes the earlier lesson of preferring expressive types over primitives.

> [!danger] 10.2 The conversion constant must be named and tested `0.453592` appears as `KG_PER_POUND` above for a reason. A magic number inside the arithmetic is unreviewable. Pin it with a unit test (`28 lb` should give about `12.7006 kg`) and decide the **rounding contract** explicitly; the transcript leaves it undefined.

> [!warning] 10.3 Naming: the _Target_ is called "Adapter" in the transcript The transcript names the **Target interface** `WeightMachineAdapter` and the class `WeightMachineAdapterImpl`. That is functional but muddled: an _interface_ should be named for the **client's concept** (`MetricWeightSource`, `WeightInKgProvider`) and the _class_ should say what it adapts (`PoundToKgWeightAdapter`). The `Impl` suffix is a smell because it says nothing about _what is being implemented_. Good names let the diagram explain itself.

> [!warning] 10.4 Adapter must translate, not decide The transcript says the adapter does "whatever business logic the client wanted". Be careful: that phrase invites **business-rule leakage**. An adapter should do **format, unit, protocol, and naming translation** only. Pricing rules, validation of domain invariants, and workflow decisions belong in the domain layer. If your adapter needs `if (customer.isPremium())`, it has become a service in disguise and will be duplicated or forgotten.

> [!warning] 10.5 Failure modes are an adapter's real job in the external-service case In the `1` to `1#` scenario, the adapter is the **only** place to handle:
> 
> - **Malformed / unexpected** values (what if the external sends `1##` or `null`?): fail loudly with a domain exception or return `Optional.empty()` (per the `Optional` preference from [[Car Rental System LLD]]), never leak a raw parse error upward.
> - **Timeouts, retries, circuit-breaking**, usually wrapped _around_ the adapter (this is where [[Proxy Design Pattern]] / [[Decorator Design Pattern]] compose with Adapter).
> - **Versioning**: when the vendor ships v2, add `VendorV2Adapter` behind the same Target instead of editing v1. That is an [[Strategy Pattern]]-style selection over adapters.

> [!warning] 10.6 An adapter is not a substitute for a contract test Absorbing change in one place is only valuable if you _notice_ the change. Add **contract tests** against the external format so a silent vendor change fails CI rather than failing in production inside the adapter.

> [!info] 10.7 Wiring belongs in a composition root `new WeightMachineAdapterImpl(new BabyWeightMachine())` in `main` is acceptable for a demo. In real systems pick the adapter via a **factory or DI container** (see the Factory notes), so the Client never sees concrete types and you can substitute stubs in tests.

> [!info] 10.8 Do not over-apply it If you **own both sides**, the cleaner fix is usually to change one of them. Adapter is for the case where you **cannot** (third-party, legacy, shipped, or too many consumers). A codebase full of adapters between its own classes is usually a sign of a design that drifted and never got refactored.

> [!info] 10.9 Two-way adapters are a trap A single class implementing both Target and Adaptee interfaces so it can be used in both directions sounds elegant but couples the two worlds. Prefer **two one-way adapters**.

---

## 11. Cross-references to established vault heuristics

| Heuristic (from vault)                                                                     | How it shows up here                                                                                                                                                    |
| ------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Composition over inheritance** ([[Strategy Pattern]], Parking Lot, Car Rental, Elevator) | Object Adapter delegates to Adaptee instead of extending it                                                                                                             |
| **Hold references as the interface** (Observer)                                            | Adapter's field is `WeightMachine`, so one adapter serves all machines                                                                                                  |
| **Client arrow points to the interface** (Proxy correction)                                | Client depends on the Target, never the concrete adapter; construction is a separate role                                                                               |
| **Abstract class vs interface** (interface fields are implicitly `public static final`)    | Target is a pure interface since the adapter needs no inherited per-instance state; the one constant `KG_PER_POUND` is deliberately `private static final` in the class |
| **`Optional` over nullable** (Car Rental)                                                  | Adapter boundary for missing / malformed external data                                                                                                                  |
| **`final` guards the reference, not the contents**                                         | `private final WeightMachine weightMachine`                                                                                                                             |
| **`@Override` discipline**                                                                 | Present on all implemented methods                                                                                                                                      |
| **Wrapper family** ([[Proxy Design Pattern]], [[Decorator Design Pattern]])                | Distinguished by _what happens to the interface_                                                                                                                        |

---

## 12. Quick revision card

> [!tldr] Revise in 30 seconds
> 
> - **Problem:** client expects interface A, existing component offers incompatible B, and neither can be changed.
> - **Solution:** Adapter implements A (**is-a**), wraps B (**has-a**), translates on every call.
> - **Participants:** Client, Target, Adapter, Adaptee.
> - **Family:** Structural.
> - **Variant to prefer in Java:** Object adapter (composition).
> - **Killer interview use case:** shielding 10 consumers from an external format change (`1` to `1#`).
> - **Distinguish from:** Proxy and Decorator (same interface), Facade (simplifies a subsystem), Bridge (planned upfront).
> - **Watch out for:** business logic leaking in, `double` for units, no contract tests, no failure handling.