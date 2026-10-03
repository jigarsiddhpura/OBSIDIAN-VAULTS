

> [!tldr] A **Proxy** is a surrogate object that implements the _exact same interface_ as a **Real Subject** and sits between the **Client** and that Real Subject. Because the client only ever codes against the shared interface, the proxy can transparently inject cross-cutting behavior — access control, caching, lazy instantiation, logging, remote delegation — **without touching the Real Subject's code**. The word the source video kept returning to was **"centralized"**: a proxy exists to centralize a concern that would otherwise be duplicated across every caller.

## 1. Intent

Provide a surrogate or placeholder for another object so the surrogate can **control access to it** — either denying/permitting the call outright, or wrapping it with logic that must run before and/or after it reaches the real implementation.

## 2. The mental model from the video

Two analogies were used, and both are worth keeping:

1. **College Wi-Fi / campus proxy server** — a student's request for a website doesn't go directly to the internet. It first hits a proxy server holding a blocklist. If the destination is blocklisted, the proxy denies the request itself; the real server never sees it. If allowed, the proxy forwards the request and relays the response back.
2. **A cache sitting in front of an expensive resource** — before the app hits the real object, it asks "do I already have this in cache?" If yes, the proxy answers directly and the real object is never touched.

Both analogies describe the same structural shape: **client → proxy → (maybe) real subject**. That "maybe" is the entire point of the pattern — the proxy has the _authority_ to short-circuit the call.

## 3. Participants

| Role                    | Responsibility                                                                                                   | In our running example |
| ----------------------- | ---------------------------------------------------------------------------------------------------------------- | ---------------------- |
| **Subject** (interface) | Declares operations both RealSubject and Proxy must support, so the client can use either interchangeably        | `EmployeeTable`        |
| **RealSubject**         | The actual object doing real work; has no awareness a proxy exists                                               | `EmployeeTableImpl`    |
| **Proxy**               | Implements Subject, holds a reference to a RealSubject, and adds control logic around delegation                 | `EmployeeTableProxy`   |
| **Client**              | Depends only on the Subject interface — genuinely cannot tell whether it's talking to the real object or a proxy | Calling code           |

> [!info] Why the client must not be able to tell the difference This is [[Liskov Substitution Principle|Listkov Substitution]] in practice: swapping `EmployeeTableImpl` for `EmployeeTableProxy` anywhere an `EmployeeTable` is expected must not break the client. If the client needs to _know_ it's talking to a proxy, the abstraction has leaked and you no longer have a proxy — you have a special-cased wrapper the client must be aware of.

## 4. Structure

```mermaid
classDiagram
    class EmployeeTable {
        <<interface>>
        +create(Employee e)
        +delete(String id)
        +get(String id) Optional~Employee~
    }

    class EmployeeTableImpl {
        -Map~String, Employee~ store
        +create(Employee e)
        +delete(String id)
        +get(String id) Optional~Employee~
    }

    class EmployeeTableProxy {
        -EmployeeTable realSubject
        -String clientRole
        +create(Employee e)
        +delete(String id)
        +get(String id) Optional~Employee~
        -validateAccess() void
    }

    class Client

    EmployeeTable <|.. EmployeeTableImpl : implements
    EmployeeTable <|.. EmployeeTableProxy : implements
    EmployeeTableProxy o--> EmployeeTable : holds reference to\n(typed as interface)
    Client --> EmployeeTable : depends on
```


## 5. Sequence — access control + pre/post-processing combined

The video described three behaviors separately (access check, pre-processing, post-processing). In practice a single proxy call site typically threads all three together:

```mermaid
sequenceDiagram
    actor Client
    participant Proxy as EmployeeTableProxy
    participant Real as EmployeeTableImpl

    Client->>Proxy: create(employee)
    activate Proxy
    Proxy->>Proxy: validateAccess(clientRole)
    alt role != ADMIN
        Proxy-->>Client: throw AccessDeniedException
    else role == ADMIN
        Proxy->>Proxy: preProcess() e.g. audit log
        Proxy->>Real: create(employee)
        activate Real
        Real-->>Proxy: void
        deactivate Real
        Proxy->>Proxy: postProcess() e.g. publish EmployeeCreated event
        Proxy-->>Client: success
    end
    deactivate Proxy
```

> [!info] The "notify observers on change" hook the video mentioned is [[Observer Pattern]] When the video says _"whenever we touch some object we have to notify our clients that something has changed... all the alarms get notified"_ — that's the Proxy's post-processing step **delegating to an Observer**. Proxy and Observer compose naturally: Proxy decides _when_ a notification-worthy event happened; Observer decides _who_ gets told and _how_.

## 6. Code

```java
public interface EmployeeTable {
    void create(Employee employee);
    void delete(String employeeId);
    Optional<Employee> get(String employeeId);
}
```

```java
public class EmployeeTableImpl implements EmployeeTable {
    private final Map<String, Employee> store = new ConcurrentHashMap<>();

    @Override
    public void create(Employee employee) {
        store.put(employee.getId(), employee);
    }

    @Override
    public void delete(String employeeId) {
        store.remove(employeeId);
    }

    @Override
    public Optional<Employee> get(String employeeId) {
        return Optional.ofNullable(store.get(employeeId));
    }
}
```

```java
public class EmployeeTableProxy implements EmployeeTable {

    private final EmployeeTable realSubject;   // typed as interface, not EmployeeTableImpl
    private final String clientRole;

    public EmployeeTableProxy(EmployeeTable realSubject, String clientRole) {
        this.realSubject = realSubject;
        this.clientRole = clientRole;
    }

    @Override
    public void create(Employee employee) {
        validateAccess();
        realSubject.create(employee);
    }

    @Override
    public void delete(String employeeId) {
        validateAccess();
        realSubject.delete(employeeId);
    }

    @Override
    public Optional<Employee> get(String employeeId) {
        // Reads are open to every role here — access control is a
        // per-method decision, not an all-or-nothing gate.
        return realSubject.get(employeeId);
    }

    private void validateAccess() {
        if (!"ADMIN".equals(clientRole)) {
            throw new AccessDeniedException(
                "Role '" + clientRole + "' cannot mutate EmployeeTable");
        }
    }
}
```


## 7. Why this pattern, not just an `if` block inside the real class?

The video's answer was one word, repeated: **centralization**. The fuller architectural reasoning:

- **Open/Closed Principle** — `EmployeeTableImpl` never changes when you add authorization, caching, or auditing. You _add_ a Proxy; you don't _edit_ the RealSubject.
- **Single Responsibility** — RealSubject owns business logic only. Cross-cutting concerns (who's allowed, what's cached, what's logged) live in exactly one place instead of being copy-pasted into every method of every subject that needs them.
- **Composition over inheritance** — the Proxy _holds a reference to_ the RealSubject rather than extending it. The RealSubject implementation can be swapped, mocked, or lazily constructed without the Proxy's code changing.
- **Substitutability** — because Proxy and RealSubject implement the same interface, every existing call site keeps working unmodified when a proxy layer is introduced later. This is what makes Proxy retrofittable onto an existing codebase, unlike patterns that require the caller to change.

## 8. Naming the unnamed: canonical GoF Proxy variants

The video described four behaviors without ever naming them. They map directly onto the standard classification, worth knowing by name for interviews:

| Video's example                                  | Canonical name                                         | What it protects against                                                                       |
| ------------------------------------------------ | ------------------------------------------------------ | ---------------------------------------------------------------------------------------------- |
| Campus blocklist before reaching the real server | **Protection Proxy**                                   | Unauthorized access to a resource                                                              |
| App checks cache before hitting the real object  | **Virtual Proxy** (caching is a virtual-proxy variant) | Redundant expensive computation/IO                                                             |
| Role check before `create`/`delete`              | **Protection Proxy**                                   | Unauthorized mutation                                                                          |
| Logging before the call, event publication after | **Smart Proxy** (Smart Reference)                      | Missing observability / missing side effects                                                   |
| _(not in video, same family)_                    | **Remote Proxy**                                       | Cost/complexity of a resource living in a different process or machine (RMI stubs, gRPC stubs) |

> [!warning] "Virtual Proxy" in the GoF sense usually means _deferred construction_, not just caching The textbook Virtual Proxy defers creating an expensive RealSubject until it's actually needed (classic example: a large image not decoded until `display()` is called). The video's cache example is a close cousin but subtly different: the RealSubject already exists, and the proxy is skipping a _call_ to it, not skipping its _construction_. Worth distinguishing precisely if asked in an interview.

## 9. Where it shows up in real systems (beyond the video)

- **Spring beans** — the video correctly notes Spring creates a proxy of a bean, but doesn't say how:
    - **[[Spring AOP | JDK dynamic proxy]]** (`java.lang.reflect.Proxy`); — used when the bean implements at least one interface; generated at runtime via reflection, implementing that same interface.
    - **CGLIB proxy** — used when the bean has no interface; generated at runtime by subclassing the concrete class (this is _why_ beans intended for proxying should avoid `final` classes/methods — CGLIB can't override `final`).
    - This is how `@Transactional`, `@Async`, `@Cacheable`, and Spring Security method annotations work: the annotation triggers proxy generation, and the generated proxy is what actually runs the pre/post logic (transaction begin/commit, async dispatch, cache check) around the real bean — precisely the "pre-processing, post-processing" the video described, just machine-generated instead of hand-written.
    
- **Hibernate/[[JPA Lazy Loading | JPA lazy-loaded entities]]** — a classic Virtual Proxy; the entity returned by `getReference()` is a bytecode-generated proxy that only hits the database when a real field is accessed.

- **[[RMI & gRPC|RMI / gRPC stubs]]** — textbook Remote Proxy: the stub implements the same interface as the remote service and marshals the call over the network.

## 10. Proxy vs. Decorator vs. Adapter

These three structural patterns are the most commonly confused in interviews because all three "wrap" another object behind a shared-looking interface.

| Aspect | Proxy | [[Decorator Pattern\|Decorator]] | Adapter |
| --- | --- | --- | --- |
| Intent | Control access to an object | Add responsibilities dynamically | Translate one interface into another |
| Interface vs. wrapped object | **Identical** — client can't tell it's a proxy | **Identical** — client can't tell how many decorators are stacked | **Different** — the whole point is bridging incompatible interfaces |
| Typical cardinality | 1 proxy : 1 real subject | Designed to be **stacked** (N decorators) | 1 adapter : 1 adaptee |
| Owns/manages the wrapped object's lifecycle? | Often yes (may construct it lazily) | No — usually handed an existing instance | No — wraps a pre-existing incompatible object |
| Primary motivation | Access control, caching, lazy loading, remoting | Extending behavior without subclass explosion | Legacy/third-party interface compatibility |

**Proxy vs. [[Chain of Responsibility]]** is worth a line too: Proxy is a _fixed single hop_ that either short-circuits or forwards to exactly one RealSubject. Chain of Responsibility is an _open-ended chain_ where any handler may consume the request, and no handler is guaranteed to be "the real one" underneath.

## 11. Engineering critique — what the video didn't cover

> [!danger] Hand-written proxies don't scale past a handful of Subjects The video only shows a **static, hand-written proxy class**. In a real system with dozens of services × multiple cross-cutting concerns (auth, caching, logging, metrics), hand-writing `XProxy`, `YProxy`, `ZProxy` per interface is combinatorial pain. This is exactly why Spring AOP, AspectJ, and dynamic proxy generation (JDK `Proxy` / CGLIB / ByteBuddy) exist — they synthesize the proxy class at runtime from an interceptor + the target interface, so the cross-cutting logic is written **once** as an `Advice`/`Interceptor`, not once per Subject.

> [!warning] The self-invocation gotcha (classic Spring interview trap) If a method inside the RealSubject calls another `@Transactional`/`@Async`-annotated method on **itself** (`this.otherMethod()`), the call **bypasses the proxy entirely** — `this` refers to the raw target object, not the proxy wrapping it. The cross-cutting concern silently doesn't apply. A disproportionate number of "why isn't my transaction rolling back" production bugs trace back to this, and it's a direct, unavoidable consequence of _how_ Proxy is implemented: the proxy intercepts _incoming_ calls, not calls the real object makes to itself.

- **Thread-safety of the caching variant** — the video's "check cache before hitting the real object" glosses over concurrency entirely. A naive `if (!cache.contains(key)) { cache.put(key, real.get(key)); }` under concurrent load is a classic **thundering herd**: N threads can all miss the cache simultaneously and all hit the RealSubject. Production caching proxies need atomic load-or-compute semantics (`ConcurrentHashMap.computeIfAbsent`, or a library like Caffeine with built-in loader coalescing), not a naive get-then-put.
- **Exception transparency** — when a Proxy translates a failure (e.g. wraps a low-level failure into `AccessDeniedException`), the original cause should be preserved (`new AccessDeniedException(msg, cause)`), or the proxy becomes a debugging black hole where the client only ever sees a synthetic exception and loses the real stack trace.
- **Object-identity pitfalls** — a proxy instance is _not_ `==` the real subject, and `proxyInstance.getClass()` will not equal `EmployeeTableImpl.class` (it may be a JDK/CGLIB-generated class). Code relying on reference equality, `getClass()` checks, or `instanceof ConcreteImpl` instead of `instanceof SubjectInterface` will behave unexpectedly once a proxy is introduced — a common real-world Spring bug source.
- **Interface Segregation risk** — a single Proxy implementing access-control _and_ caching _and_ logging for every method of a wide interface starts accumulating multiple reasons to change, quietly violating SRP at the class level even though it looks clean at the method level. Consider composing narrower, single-purpose proxies (a pure `ProtectionProxy` wrapping a pure `CachingProxy` wrapping the RealSubject) instead of one proxy that does everything — effectively Proxy instances chained the way [[Chain of Responsibility]] chains handlers.

## 12. Interview heuristic — when to reach for Proxy

> [!success] Reach for Proxy when...
> 
> - A **centralized** gate is needed in front of an object's operations — the same concern applied consistently across every call, without editing the object itself.
> - The concern is **access control** → Protection Proxy.
> - The concern is **expensive construction or expensive calls** → Virtual/Caching Proxy.
> - The concern is **pre/post hooks** (audit logging, metrics, notifying observers) → Smart Proxy.
> - The real object lives **somewhere else** (different process, different machine) → Remote Proxy.
> 
> If the goal is instead "add new behavior that callers explicitly opt into and can stack," that's [[Decorator Pattern|Decorator]], not Proxy.
