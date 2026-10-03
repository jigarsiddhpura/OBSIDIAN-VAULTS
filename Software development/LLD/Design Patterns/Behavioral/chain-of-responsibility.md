
## 1. Intent

> [!tldr] A design pattern that passes a request along a chain of handler objects. Each handler independently decides to either **process the request** or **forward it to the next handler** in the chain. The pattern's core value is **decoupling the sender of a request from the object(s) that ultimately handle it** — the sender never needs to know which handler, if any, will process the request.

## 2. Real-World Motivating Examples
![[Pasted image 20260907021502.png]]

### 2.1 Logging framework (primary worked example)

A logging system has multiple severity levels — `DEBUG`, `INFO`, `ERROR`, `FATAL` (extensible — a new level can be inserted without touching existing handlers). A log request always enters the chain at the **first handler**, and each handler checks "can I handle this level?" before either processing it or forwarding it downstream.

### 2.2 ATM cash dispenser

A withdrawal request (e.g. ₹50) enters a chain of denomination handlers (₹20 → ₹50 → ₹100). Each handler checks whether it can satisfy the request with its own denomination/stock; if not, it forwards to the next handler.

### 2.3 Other canonical industry examples worth knowing for interviews

- **Servlet filters / HTTP middleware** (Java Servlet `FilterChain`, Express.js middleware, Spring Security filter chain) — the textbook production analogue of this exact pattern.
- **Exception handling** — `try/catch` blocks bubbling an exception up a call stack until a matching handler is found is conceptually
- **Approval workflows** — an expense/leave request escalating from team lead → manager → department head until someone with sufficient authority approves it.
- **DOM event bubbling** — a UI event propagates up through nested elements until a listener handles it (or `stopPropagation()` is called).

> [!tldr] WHY these all count as CoR In every example, the **structure** is identical: a linear (or tree-shaped) sequence of independent handlers, each with authority to act **and** a reference to "who's next," with the request/decision of "did I handle it?" made locally at each node. The pattern name comes from exactly this: responsibility for the request is distributed across a _chain_, not centralized in one dispatcher with a giant if/else-if ladder.

## 3. UML Class Diagram

```mermaid
classDiagram
    class LogLevel {
        <<enumeration>>
        DEBUG
        INFO
        ERROR
        FATAL
    }

    class LogProcessor {
        <<abstract>>
        #LogLevel level
        #LogProcessor next
        +LogProcessor(level, next)
        +logMessage(level, message) void
        #write(message)*
    }

    class DebugLogProcessor {
        +write(message) void
    }
    class InfoLogProcessor {
        +write(message) void
    }
    class ErrorLogProcessor {
        +write(message) void
    }
    class FatalLogProcessor {
        +write(message) void
    }

    class Client {
        +main() void
    }

    LogProcessor <|-- DebugLogProcessor
    LogProcessor <|-- InfoLogProcessor
    LogProcessor <|-- ErrorLogProcessor
    LogProcessor <|-- FatalLogProcessor
    LogProcessor "1" --> "0..1" LogProcessor : next
    LogProcessor ..> LogLevel : uses
    Client ..> LogProcessor : sends request to head
```

> [!tldr] WHY `next` is drawn as a self-referential association on the **abstract** `LogProcessor`, not on each subclass The chaining capability (holding a reference to "the next handler" and the forwarding logic) is _shared behavior_, not something specific to `DebugLogProcessor` vs `FatalLogProcessor`. Placing it once on the abstract base and typing it as the **abstract type itself** (not a concrete subclass) is what allows any handler to be followed by _any other_ handler, in any order, without the base class knowing about its subclasses. This is the same polymorphism principle already captured for `Observer` (subject held as `ObservableInterface`, not a concrete class) — here it's a self-reference instead of a distinct interface, but the reasoning is identical: **depend on the abstraction, not the concrete type, so the object graph stays swappable.**

## 4. Sequence Diagrams

### 4.1 Happy path — handled after one forward (INFO level)

```mermaid
sequenceDiagram
    participant Client
    participant Debug as DebugLogProcessor (level=DEBUG)
    participant Info as InfoLogProcessor (level=INFO)

    Client->>Debug: logMessage(INFO, "msg")
    Debug->>Debug: level(DEBUG) == INFO(INFO)? No
    Debug->>Info: forward to next.logMessage(INFO, "msg")
    Info->>Info: level(INFO) == INFO(INFO)? Yes
    Info->>Info: write("msg")
    Info-->>Client: handled — chain stops here
```

### 4.2 Edge case — request falls off the end of the chain (unmatched level)

```mermaid
sequenceDiagram
    participant Client
    participant Debug
    participant Info
    participant Error
    participant Fatal

    Client->>Debug: logMessage(UNKNOWN, "msg")
    Debug->>Info: no match, forward
    Info->>Error: no match, forward
    Error->>Fatal: no match, forward
    Fatal->>Fatal: no match, next == null
    Note over Fatal: Request is silently dropped.<br/>No handler processed it, no error raised.
```

> [!warning] This second diagram isn't from the transcript — it's an edge case the transcript's design doesn't handle. See §8.2 for the critique and fix.

## 5. Java Implementation (as taught in the transcript, cleaned up)

```java
public enum LogLevel {
    DEBUG(1), INFO(2), ERROR(3), FATAL(4);

    private final int severity;
    LogLevel(int severity) { this.severity = severity; }
    public int getSeverity() { return severity; }
}
```

```java
public abstract class LogProcessor {
    protected LogLevel level;
    protected LogProcessor next;

    public LogProcessor(LogLevel level, LogProcessor next) {
        this.level = level;
        this.next = next;
    }

    public void logMessage(LogLevel level, String message) {
        if (this.level == level) {
            write(message);
        } else if (next != null) {
            next.logMessage(level, message);
        }
        // else: falls off the chain silently — see critique §8.2
    }

    protected abstract void write(String message);
}
```

```java
public class DebugLogProcessor extends LogProcessor {
    public DebugLogProcessor(LogLevel level, LogProcessor next) { super(level, next); }

    @Override
    protected void write(String message) {
        System.out.println("DEBUG: " + message);
    }
}
// InfoLogProcessor, ErrorLogProcessor, FatalLogProcessor follow the same shape.
```

```java
public class Client {
    public static void main(String[] args) {
        // Built tail-first — see §6.3 for WHY
        LogProcessor fatal = new FatalLogProcessor(LogLevel.FATAL, null);
        LogProcessor error = new ErrorLogProcessor(LogLevel.ERROR, fatal);
        LogProcessor info  = new InfoLogProcessor(LogLevel.INFO, error);
        LogProcessor debug = new DebugLogProcessor(LogLevel.DEBUG, info);

        debug.logMessage(LogLevel.DEBUG, "This is a debug message");
        debug.logMessage(LogLevel.INFO, "This is an info message");
    }
}
```

## 6. Design Decisions — WHY

### 6.1 Why an abstract class, not an interface, for `LogProcessor`

`LogProcessor` holds **different value per-instance state** — `level` and `next` — plus a **fully implemented, shared method** (`logMessage`'s match-or-forward logic). Interface fields are implicitly `public static final`, so they cannot hold this kind of per-instance different state. This is the exact abstract-class-vs-interface heuristic already established in the Observer Pattern notes: reach for an abstract class whenever subtypes share mutable state **and** shared concrete behavior alongside methods each subtype must still override (`write()` here).

### 6.2 Why the request always enters at the **head** of the chain, never a specific node directly

This is the entire point of the pattern. If the client had to know "INFO-level messages should go straight to `InfoLogProcessor`," the client would need knowledge of the chain's internal structure — which defeats the decoupling goal. By always entering at the head and letting each handler locally decide "can I handle this?", the client is fully ignorant of how many handlers exist, their order, or which one will ultimately process the request.

> [!tldr] Transferable principle **Sender-receiver decoupling in CoR is only real if the sender has exactly one entry point into the chain.** The moment a client special-cases which handler to call, you've silently reintroduced the coupling the pattern exists to remove.

### 6.3 Why the chain is constructed tail-first (Fatal → Error → Info → Debug), and why constructor injection is fine here

Each handler's `next` reference is a **constructor argument**, so a node can only be constructed once its downstream neighbor already exists — which forces tail-first construction. Unlike the Car Rental System (where `Vehicle` and `RentalManager` needed each other, creating a genuine circular construction-order problem resolved via setter injection), the CoR chain is a **strictly linear, acyclic** structure: `Fatal` never needs to know about `Debug`. There's no cycle to break, so constructor injection is not just viable but preferable — it gives every handler a **non-null, immutable `next` reference from the moment it exists** (except deliberately for the tail, where `null` _is_ the terminal signal). **This is a useful contrast case for interviews: _"when does setter injection become necessary?"_ — only when a genuine circular dependency exists**; CoR is the counter-example showing constructor injection is the default and setter injection is the exception, not the norm.

### 6.4 Why `write()` is abstract while `logMessage()` is concrete

This is effectively the **Template Method** pattern nested inside CoR: the _decision of whether to handle_ (`logMessage`) is identical logic for every handler and lives once in the base class; the _mechanics of handling_ (`write`) is genuinely different per handler (console vs. file vs. alerting system) and is deferred to subclasses. Sharing the invariant logic once, and varying only what must vary, is the same "don't repeat the parts that don't change" instinct behind the Strategy pattern's composition-over-inheritance argument.

### 6.5 Why the transcript's "exact level match" (`level == level`) is a simplification, not the production-correct rule

The instructor explicitly calls this out as a simplification for teaching purposes. In real logging frameworks (Log4j, SLF4J, java.util.logging), severity is **threshold-based, not equality-based**: setting the logger to `INFO` means "log everything at `INFO` severity _or higher_" (`INFO`, `ERROR`, `FATAL`), not "only exact `INFO` messages." An exact-match predicate as shown would mean an `ERROR`-level message never gets logged by an `INFO`-configured logger — which is backwards from how logging actually works in production. See §8.1 for the fix.

## 8. Senior Engineer Critique — Gaps & Production-Readiness Flags

> [!warning] These are gaps in the transcript's design, not errors — the transcript is intentionally a minimal teaching example. Flagging them is what turns "I can describe the pattern" into "I can defend a production design" in an interview.

### 8.1 Exact-match severity logic is not how real loggers behave

Fix: compare on `LogLevel.getSeverity() >= threshold.getSeverity()` (or route via `ordinal()`), not `==`. This single change also removes the need for a _distinct handler per level_ — you'd typically have configurable threshold-per-appender instead, which is closer to how Log4j `Appender`s actually work.

### 8.2 Silent request drop at the end of the chain (§4.2)

If no handler matches and `next == null`, the request vanishes with no signal. Two standard fixes:

- **Null Object pattern**: terminate the chain with a sentinel `UnhandledLogProcessor` that always "matches" and logs a warning/throws, instead of relying on `next == null` checks scattered through the traversal logic.
- Alternatively, have `logMessage` return a `boolean handled` so the client (or a wrapping utility) can detect and react to unhandled requests.

### 8.3 Manual tail-first construction is unwieldy and error-prone at scale

Building a chain by hand as nested constructor calls (as in §5) doesn't scale past 4–5 handlers and reads in _reverse_ of the logical flow, which is a common source of "which one is first?" bugs during code review. Fix: introduce a `LogChainBuilder` with a fluent API (`builder.addHandler(debug).addHandler(info)...build()`) that internally wires `next` references and lets callers describe the chain in natural top-to-bottom reading order.

### 8.4 `write()` hardcodes the output mechanism into each subclass — a missed composition opportunity

Each concrete `LogProcessor` both **decides whether to act** (inherited) and **hardcodes how to act** (console print). A more production-realistic design injects a `LogWriter`/`Appender` strategy object into each handler (composition) rather than encoding the write mechanism via inheritance. This is the same composition-over-inheritance instinct already flagged in the Parking Lot and Car Rental critiques: it avoids a combinatorial explosion if you later need `ConsoleWriter`, `FileWriter`, and `AlertingWriter` variants _per level_.

### 8.5 No runtime reconfiguration

The chain is fixed at construction and immutable thereafter (by design, per §6.3). That's fine for this example, but production chains (Spring's `FilterChain`, Servlet filter chains) often need handlers added/removed without redeploying. If that's a stated requirement, you'd need a mutable registration API — which reopens the setter-injection null-safety tradeoff discussed in §6.3 and in the Car Rental notes.

### 8.6 Thread-safety is incidental, not designed-in

Because `level` and `next` are set once in the constructor and never mutated afterward, the chain is effectively immutable post-construction and safe to share across threads for read-only traversal. This is easy to break silently — e.g., adding a mutable "handler-enabled/disabled" toggle field later would require the same `volatile`/synchronization thinking already applied in the Car Rental System's concurrency handling.

## 9. Complexity & Trade-offs

|Aspect|Assessment|
|---|---|
|Time complexity of a lookup|O(n) in the number of handlers — worst case the request traverses the entire chain (§4.2). Not appropriate if handler count is large and lookups are frequent; a `Map<LogLevel, LogProcessor>` would be O(1) but sacrifices the "each handler can implement arbitrary matching logic" flexibility that justifies using CoR at all.|
|Coupling|Very low — client only knows the head of the chain. Handlers only know "the next one," not the whole chain shape.|
|Extensibility|High — adding a new level/handler means adding one class and re-wiring the chain at construction; existing handlers are untouched (Open/Closed Principle).|
|Debuggability|Can degrade with long chains — a request silently traversing 10+ handlers before being handled (or dropped) is harder to trace than a single dispatch table. Logging/tracing at each hop mitigates this.|

## 10. When to Use / When to Avoid

**Use CoR when:**

- More than one object _might_ handle a request, and which one isn't known until runtime.
- You want to issue a request without hardcoding the receiver.
- The set of potential handlers should be configurable/extensible independently of the sender.

**Avoid / reconsider when:**

- There's really only ever one fixed handler per request type — a direct dispatch map is simpler and O(1).
- The chain would routinely need to be very long — the linear traversal cost and debuggability cost start to dominate.
- You need _all_ handlers to act on every request (that's Decorator or an event bus, not strict CoR).
