

> [!tldr] TL;DR
> 
> - **Flow before classes.** Walk the user journey with the interviewer _first_ — it silently hands you your object list and lets you catch a misaligned mental model before you've sunk 40 minutes into the wrong hierarchy.
> - **Ownership dictates controllers, not "can I imagine a CRUD for it."** `Seat`, `Screen`, `Show` never get their own controller because their existence is _entirely_ owned by a parent (`Theater`). This is the contrapositive of the [[Parking Lot|Manager/Repository heuristic]] already in [[design-principles|the vault's heuristics]].
> - **The concurrency bar is seat-level locking done correctly** — not just "add a lock." The interesting engineering is: avoiding coarse-grained show-level locks, preventing deadlock via a total lock-ordering, and re-validating state _after_ acquiring a lock (a TOCTOU concern).
> - **The transcript deliberately under-builds** `User`, `Payment`, and persistence — a good candidate states _why_ those are out of scope rather than silently skipping them.

---

## 1. Problem Framing

A classic LLD interview prompt: design the core booking flow for a BookMyShow-style app. The transcript scopes it deliberately narrow — no cancellation/refund, no coupons, no notifications, no persistence layer — and explicitly calls that scoping decision out rather than pretending it's a complete system. That restraint is itself a signal worth internalizing: **an LLD interview rewards a correctly-scoped subsystem over a sprawling, half-finished one.**

Implicit functional scope (from the walkthrough):

- Browse movies by city + date → theaters → shows → seats.
- Select one or more seats, pay, get a confirmed booking.
- No two users may successfully book the same seat.

Explicitly out of scope for this pass: user account lifecycle, payment lifecycle/strategy detail, cancellation/refund, discount coupons, notifications, and any database — all in-memory.

---

## 2. Why Flow Comes Before Classes

> [!info] Design instinct Don't reach for class diagrams first. Narrate the user's journey out loud with the interviewer and get explicit buy-in on it. If the interviewer's mental model diverges from yours, you want to discover that in minute 5, not minute 40 — reworking a class hierarchy that late in an interview is expensive and reads as a lack of upfront design discipline.

```mermaid
flowchart TD
    A[User opens app] --> B[Select City + Date]
    B --> C[List movies running in that city/date]
    C --> D[User selects a Movie]
    D --> E[List Theaters screening that movie]
    E --> F[User selects a Theater]
    F --> G[List Shows across all Screens in the theater]
    G --> H[User selects a Show]
    H --> I[Display live seat availability]
    I --> J[User selects one or more Seats]
    J --> K[Lock selected seats]
    K --> L[Process Payment]
    L -->|Success| M[Confirm booking]
    L -->|Failure| N[Release locked seats]
```

The flow alone hands you your entity list for free: `City`, `Theater`, `Screen`, `Seat`, `Show`, `Booking`, `Payment` — you haven't opened an IDE and you already know the nouns.

---

## 3. Domain Ownership Hierarchy — The Real Design Driver

This is the load-bearing insight of the whole session: **the containment hierarchy is not just a data model — it determines which objects are allowed to have independent lifecycles, and which don't.**

```mermaid
graph TD
    City --> Theater
    Theater -->|owns many, composition| Screen
    Screen -->|owns many, composition| Seat
    Screen -->|hosts many, date-indexed| Show
    Show -.->|maintains a status map keyed by seatId<br/>does NOT own the Seat objects| Seat
```

> [!warning] The subtle modeling decision `Show` does **not** hold `List<Seat>`. A screen's 100 physical seats are a fixed, shared resource; each `Show` running on that screen only needs to track a **`Map<seatId, SeatStatus>`** — its own view of which of those same 100 seats are booked _for that showtime_. Two shows on the same screen have completely independent seat-status maps over the _same underlying seats_. Modeling `Show` as owning `Seat` objects would be wrong — it would either duplicate seat entities per show (data integrity nightmare — the physical seat category, ID, etc. now exist N times) or force awkward back-references. The status map is the correct level of indirection.

**Construction-time invariant** (per the vault's [[design-principles|documented convention]] of expressing scalar constraints as diagram notes, not multiplicity arrows):

```mermaid
classDiagram
    class Show
    note for Show "seatStatusMap.size() == screen.seats.size()\nat show-creation time (every seat starts AVAILABLE)"
```

---

## 4. Entity-by-Entity, Bottom-Up

The transcript deliberately builds bottom-up (`Seat → Screen → Theater → Show → Booking`) rather than top-down. Either direction is defensible — state your choice and move on — but bottom-up has a nice property here: by the time you reach `Theater`, you already know exactly what it needs to hold, because you've built the things it contains.

### 4.1 `Seat`

Just `seatId` and `category` (`SILVER` / `GOLD` / `PLATINUM`). Deliberately anemic — it's a value-ish entity with no behavior of its own.

### 4.2 `Screen`

`screenId`, `List<Seat>`, and a `Map<LocalDate, List<Show>>`.

**Why date-indexed, not a flat `List<Show>`?** Because the dominant query pattern from the user flow is _"what's running on this date"_. A flat list forces an O(n) scan-and-filter on every request; the date map turns that into an O(1) bucket lookup. This is a read-path optimization chosen _because the flow told us what the hot query looks like_ — another payoff of doing the flow walkthrough first.

### 4.3 `Theater`

`name`, `city` (enum), `List<Screen>`.

Kept intentionally shallow — `city` instead of a full postal address. That's a scope call, not laziness: state it explicitly to the interviewer and let them push back if they want more (e.g. geo-coordinates for "nearest theater" ranking).

### 4.4 `Show` — the concurrency-critical entity

`movie`, `date`, `startTime`, `seatStatusMap` (`seatId → SeatStatus`), and — this is the piece most candidates skip — a **`seatLocks` map** (`seatId → Lock`), one lock object per seat, created at show-construction time. This is where the concurrency design (§9) actually lives.

### 4.5 `Booking`

`bookingId`, `User`, `Show`, `List<seatId>`, `PaymentInfo`. A flat aggregate — everything needed to answer "what did this user book" without a join.

### 4.6 `User` and `Payment` — actors, not managed entities (for now)

Both are modeled as pass-through actors with no owned lifecycle, and the transcript is explicit about _why_: unlike `Seat`/`Screen`/`Show`, neither is existence-dependent on `Theater` — so if the interviewer asks for full user account management or a payment lifecycle, they can be promoted to independently controller-backed entities _without restructuring anything else_. The transcript also name-drops a `PaymentMethodStrategy` (UPI vs. card) — this is exactly the composition-over-inheritance instinct already established in [[Elevator System|the vault]] via `AssignmentStrategy`; formalizing it as a `PaymentStrategy` interface with `UpiPayment`/`CardPayment` implementations would be the natural extension. See [[Strategy Pattern]].

---

## 5. Why Some Entities Get a Controller and Others Don't

This is the heuristic most candidates either skip entirely or apply inconsistently.

> [!success] Existence-dependency rule An entity earns its own controller only when it has an **independently shared, parent-detached lifecycle** — a collection that multiple callers need to query or mutate on its own terms. `Seat` cannot exist without a `Screen`; `Screen` cannot exist without a `Theater`; `Show` cannot exist without a `Screen`. Because each one's membership is entirely dictated by its parent, none of them gets a standalone controller — the parent (`Theater`) owns that responsibility by construction.
> 
> `Theater` and `Booking`, by contrast, _do_ get controllers: there can be many theaters with no shared parent to hang a collection off of, and bookings likewise form their own independently-managed collection with its own lifecycle (create, cancel).

This is the direct contrapositive of the **Manager/Repository heuristic already established in [[Parking Lot]]**: _"a manager class is warranted when a shared collection needs multiple callers, operations depend on cross-instance state, or membership changes independently of individual instance state."_ Here the negative case is just as instructive as the positive one — `Seat`/`Screen`/`Show` membership _never_ changes independently of their owning instance, so no manager is warranted for them.

- `TheaterController` → `TheaterService`, holding `Map<City, List<Theater>>` — a second, city-keyed index over the same theaters, purely for the "list theaters/movies in this city" read path. Same read-optimization logic as the `Screen`'s date-indexed shows.
- `BookingController` → `BookingService`, holding `Map<bookingId, Booking>`, and acting as the orchestrator for the whole lock → pay → confirm sequence (§9).

---

## 6. MVC Layering

```mermaid
flowchart LR
    V[View / Client] --> C[Controller]
    C --> S[Service — business logic]
    S --> M[Model — Entities + Repository]
```

> [!info] Controllers expose endpoints and delegate; they hold **no business logic**. That lives in the service layer. Model = entities, plus a repository that would talk to a DB — currently absent because everything is in-memory, which the transcript flags explicitly rather than pretending a `Repository` layer exists. This absence is the single biggest "you'd redo this for production" gap — see §12.

---

## 7. Class Diagram

```mermaid
classDiagram
    class SeatCategory {
        <<enumeration>>
        SILVER
        GOLD
        PLATINUM
    }
    class City {
        <<enumeration>>
        BANGALORE
        DELHI
        MUMBAI
    }
    class SeatStatus {
        <<enumeration>>
        AVAILABLE
        LOCKED
        BOOKED
    }
    class Seat {
        -String seatId
        -SeatCategory category
    }
    class Screen {
        -String screenId
        -List~Seat~ seats
        -Map~LocalDate, List~Show~~ showsByDate
        +addShow(Show)
        +getShows(LocalDate) List~Show~
    }
    class Theater {
        -String name
        -City city
        -List~Screen~ screens
    }
    class Movie {
        -String movieId
        -String title
        -String genre
        -String language
    }
    class Show {
        -String showId
        -Movie movie
        -LocalDate date
        -LocalTime startTime
        -Map~String, SeatStatus~ seatStatusMap
        -Map~String, Lock~ seatLocks
        +lockSeats(List~String~) boolean
        +confirmSeats(List~String~)
        +releaseSeats(List~String~)
    }
    class Booking {
        -String bookingId
        -User user
        -Show show
        -List~String~ seatIds
        -PaymentInfo payment
    }
    class User {
        -String userId
        -String name
    }
    class PaymentInfo {
        -String paymentId
        -String status
    }
    class TheaterController {
        -TheaterService theaterService
        +getMovies(City, LocalDate) List~Movie~
        +getTheaters(City, LocalDate, Movie) List~Theater~
        +getShows(Theater, Movie, LocalDate) List~Show~
        +addTheater(Theater)
    }
    class TheaterService {
        -Map~City, List~Theater~~ theatersByCity
    }
    class BookingController {
        -BookingService bookingService
        +createBooking(User, Show, List~String~) Booking
        +cancelBooking(String)
    }
    class BookingService {
        -Map~String, Booking~ bookings
        +book(User, Show, List~String~) Booking
    }

    Theater "1" *-- "many" Screen : owns
    Screen "1" *-- "many" Seat : owns
    Screen "1" o-- "many" Show : hosts
    Show ..> Seat : status-map reference only\n(no ownership)
    Show --> Movie
    Booking --> User
    Booking --> Show
    Booking --> PaymentInfo
    TheaterController --> TheaterService
    TheaterService --> "many" Theater
    BookingController --> BookingService
    BookingService --> "many" Booking
    Seat ..> SeatCategory
    Theater ..> City
    Show ..> SeatStatus
```

> [!info] Cross-referencing an existing vault correction `SeatCategory`, `City`, and `SeatStatus` are shown with **dashed dependency arrows (`..>`), not has-a associations** — consistent with the vault's standing rule that enums don't receive has-a arrows, since the field is already inline-typed on the owning class. Same fix that was applied when this came up before.

---

## 8. Booking Sequence — Happy Path

```mermaid
sequenceDiagram
    actor U as User
    participant BC as BookingController
    participant BS as BookingService
    participant SH as Show
    participant PG as PaymentGateway

    U->>BC: createBooking(user, show, seatIds)
    BC->>BS: book(user, show, seatIds)
    BS->>SH: lockSeats(sort(seatIds))
    Note over SH: seatIds sorted first —<br/>prevents circular wait (see §9)
    SH-->>BS: acquiredAll? (true/false)
    alt all locks acquired
        BS->>SH: areAllAvailable(seatIds)?
        alt still AVAILABLE
            SH-->>BS: true
            BS->>SH: markLocked(seatIds)
            BS->>PG: charge(paymentInfo)
            alt payment success
                PG-->>BS: success
                BS->>SH: confirmSeats(seatIds)
                BS->>BS: create Booking, store in bookings map
                BS-->>BC: Booking
                BC-->>U: booking confirmed
            else payment failure
                PG-->>BS: failure
                BS->>SH: releaseSeats(seatIds)
                BS-->>BC: booking failed
            end
        else some seat no longer AVAILABLE
            BS->>SH: releaseSeats(acquiredLocks)
            BS-->>BC: booking failed
        end
    else could not acquire every lock in time
        BS->>SH: releaseSeats(acquiredLocks)
        BS-->>BC: booking failed
    end
```

---

## 9. Concurrency — Where the Interview Actually Gets Decided

Two users must never successfully book the same seat. This is the section where "I put a `synchronized` somewhere" gets separated from an actual design.

### 9.1 Why show-level locking is the wrong instinct

Lock the entire `Show` object during any seat operation, and correctness is trivially guaranteed — but two users booking _entirely disjoint_ seats (`{S1,S2}` vs `{S4,S5}`) now serialize behind each other for no reason. That's a throughput cliff on a popular show, which is exactly the scenario a ticket-booking system needs to survive.

### 9.2 Seat-level locking

One `Lock` per seat, held in the `Show`. Two users booking disjoint seats now genuinely run in parallel. Higher concurrency — but it opens the door to deadlock.

### 9.3 The deadlock trap

```mermaid
sequenceDiagram
    participant U1 as User 1 (wants S1, then S5)
    participant U2 as User 2 (wants S5, then S1)
    participant L1 as Lock(S1)
    participant L5 as Lock(S5)

    U1->>L1: acquire() — success
    U2->>L5: acquire() — success
    U1->>L5: acquire() — BLOCKS (held by User 2)
    U2->>L1: acquire() — BLOCKS (held by User 1)
    Note over U1,U2: Circular wait — neither can proceed. Deadlock.
```

Two users pick the same two seats in opposite order. Each grabs one lock and then blocks forever waiting for the other's lock. This is a textbook instance of **circular wait**, one of the four classic conditions required for deadlock — a related breakdown of deadlock avoidance vs. detection is on [Glasp's DBMS transaction-management notes](https://glasp.co/youtube/p/deadlock-handling-transaction-management-in-dbms-database-management-system), and the circular-wait condition specifically (along with the Banker's-algorithm alternative of avoidance rather than prevention) is covered in [this Glasp OS summary](https://glasp.co/youtube/pPM9Ajqmy_4).

### 9.4 The fix: total ordering, not cleverness

**Sort the requested seat IDs before acquiring any lock.** Both users now attempt `S1` before `S5`, no matter what order the UI sent them in. One of them wins `S1` and proceeds to `S5` uncontested; the other blocks cleanly on `S1` — waits, gets it after the first user finishes, then proceeds. No cycle is possible, because every thread in the system acquires resources in the same global order.

> [!success] The transferable principle This is the standard **deadlock-prevention-by-resource-ordering** technique: impose a fixed total order over any set of resources a single operation needs, and always acquire in that order. It shows up identically in DB transaction design (always lock accounts in ID order for a transfer) and here (always lock seats in ID order for a booking). It's cheap — one `Collections.sort()` — and it eliminates an entire deadlock class by construction rather than by detection/recovery.

### 9.5 Partial-acquisition bookkeeping — a compensating release

Requesting 10 seats but only getting 7 locks before timing out is a real failure mode. The fix is to track **`acquiredLocks` separately from `requestedLocks`**: only release what you actually hold. Releasing a lock you never acquired would either throw (`IllegalMonitorStateException` for a `ReentrantLock`) or, worse, silently release a lock some _other_ thread is legitimately holding.

This is a small-scale instance of a **compensating-action / rollback-what-you-actually-did pattern** — the same shape as a saga's compensating transaction, just scoped to in-memory locks instead of distributed service calls.

### 9.6 Re-validate after acquiring — a [[TOCTOU]] concern

Acquiring the lock only buys mutual exclusion — it does **not** guarantee the seat is still `AVAILABLE`. Consider: User A holds the lock, marks the seat `BOOKED`, releases the lock. User B — who was blocked waiting — now acquires the lock, but must not assume the seat is bookable just because it got the lock. **Check `status == AVAILABLE` after acquiring, before mutating.** Skipping this check is a textbook time-of-check-to-time-of-use bug: the "check" (seat looked available in the UI) and the "use" (attempting to book it) are separated by a window where the state can change.

### 9.7 Seat lifecycle

```mermaid
stateDiagram-v2
    [*] --> AVAILABLE
    AVAILABLE --> LOCKED : lockSeats() acquires lock AND status re-check passes
    LOCKED --> BOOKED : payment success -> confirmSeats()
    LOCKED --> AVAILABLE : payment failure -> releaseSeats()
    BOOKED --> [*]
    note right of BOOKED
        Terminal in this transcript's scope.
        A real system needs BOOKED -> AVAILABLE
        via a cancellation/refund flow — not
        covered here. See critique, S12.
    end note
```

### 9.8 Where this design stops being production-grade

The transcript is honest that this in-JVM `Lock`-per-seat approach is a single-process simulation, and explicitly defers optimistic-vs-pessimistic DB locking to a separate video. That deferral is the right instinct for an interview's time budget — but a senior candidate should be ready to name what breaks it at scale. See §12 for the full list.

---

## 10. Illustrative Lock-Acquisition Skeleton

```java
public boolean lockSeats(List<String> seatIds) {
    List<String> sorted = new ArrayList<>(seatIds);
    Collections.sort(sorted); // total ordering — prevents circular wait, see §9.4

    List<String> acquiredLocks = new ArrayList<>(); // only what we actually got, see §9.5
    try {
        for (String seatId : sorted) {
            Lock lock = seatLocks.get(seatId);
            if (!lock.tryLock(WAIT_TIMEOUT, TimeUnit.SECONDS)) {
                return false; // bail — finally block below releases only acquiredLocks
            }
            acquiredLocks.add(seatId);
        }

        // Re-validate AFTER acquiring — TOCTOU check, see §9.6
        for (String seatId : sorted) {
            if (seatStatusMap.get(seatId) != SeatStatus.AVAILABLE) {
                return false;
            }
        }

        for (String seatId : sorted) {
            seatStatusMap.put(seatId, SeatStatus.LOCKED);
        }
        return true;
    } finally {
        // Caller releases on payment failure; on success, confirmSeats() releases.
        // Only ever release what's in acquiredLocks, never the full requested set.
    }
}
```

---

## 11. Cross-References to Established Vault Heuristics

- **Manager/Repository heuristic** ([[Parking Lot]]): applied here in its _negative_ form — `Seat`/`Screen`/`Show` don't get controllers precisely because their membership never changes independently of their owning parent. See §5.
- **Strategy Pattern composition** ([[Elevator System]], [[Car Rental System]]): the transcript's own `PaymentMethodStrategy` mention (UPI vs. card) is the same instinct as `AssignmentStrategy` — formalize as an interface once the interviewer wants payment method detail. See §4.6.
- **TOCTOU**: the seat re-validation-after-lock-acquisition step (§9.6) is a direct instance of this vault's standing TOCTOU vocabulary.
- **`volatile` vs. `synchronized`** (design-principles): the seat-lock design only guarantees mutual exclusion for _writers_ going through `lockSeats()`. A separate read path (e.g., rendering the live seat map to other browsing users) that reads `seatStatusMap` _without_ going through a lock has no visibility guarantee unless the map itself is a `ConcurrentHashMap` or the values are otherwise published safely — `synchronized`/`Lock` alone doesn't fix that for non-locking readers. Flagged as a gap in §12.
- **Enum relationships in diagrams**: `SeatCategory`, `City`, `SeatStatus` drawn with dashed `..>` dependencies, not has-a arrows — per §7.

---

## 12. Senior Engineer's Critique — Production-Readiness Gaps

> [!danger] Correctness risks
> 
> - **No `ConcurrentHashMap`/visibility guarantee specified** for `seatStatusMap`. If a non-booking thread (e.g. a "show live seat map" endpoint) reads this map without synchronization, it has no happens-before relationship with the booking thread's writes and can observe stale data indefinitely on some JVMs/architectures. Minimum fix: back it with `ConcurrentHashMap`, or make reads go through the same lock.
> - **In-JVM `Lock` objects don't survive horizontal scaling.** The moment this runs on more than one application instance behind a load balancer, two different JVMs each hold their _own_ `Lock` object for "seat S1" — mutual exclusion is only enforced within a single process. Production needs either DB row-level locking (`SELECT ... FOR UPDATE`) or a distributed lock (Redis `SETNX`/Redlock, or a DB-backed optimistic-version check) — exactly the optimistic-vs-pessimistic follow-up the transcript defers.
> - **No lock TTL / reaper.** If a user locks seats and abandons the tab mid-payment, those seats stay `LOCKED` forever — the transcript's own closing remarks acknowledge this ("hold the lock for 5–10 minutes... release it") but never design it. Needs a scheduled background sweep or a TTL-backed store (Redis `EXPIRE`) rather than an indefinitely-held in-memory lock.

> [!warning] Missing flows entirely
> 
> - **Cancellation/refund** is not designed at all — no `BOOKED → AVAILABLE` transition exists in the state model. Any real ticketing system needs this on day one.
> - **Notifications** (booking/cancellation confirmation) are absent — a natural extension point for [[Observer Pattern]], observing `Booking` state transitions.
> - **Idempotency** isn't addressed: a double-submitted `createBooking` request (retry after a timeout, or a impatient double-click) has no dedupe key and could create two bookings for a user who only meant to book once.
> - **Search/filter by title, language, genre, release date** — named as a requirement in the broader problem space (and echoed in outside write-ups of this exact problem) but never modeled here; `TheaterService` as designed can't answer "movies matching genre=Action" without a linear scan.

> [!warning] Design-quality gaps against this vault's own conventions
> 
> - Lookup methods (`getTheater`, `getShow`) are shown returning raw values, not `Optional<T>` — inconsistent with [[Car Rental System|the vault's established Optional preference]] for lookup methods.
> - No `Repository` abstraction exists — entities live in bare `List`/`Map` fields inside `TheaterService`/`BookingService`. Fine for an interview's time budget, but flag it explicitly as the single largest "this doesn't ship" gap rather than let it pass unremarked, per the MVC diagram in §6.
> - The `Map<City, List<Theater>>` in `TheaterService` is a **hand-maintained secondary index** — every `addTheater`/`removeTheater` must keep it in sync with the source of truth. That's a real dual-write consistency risk the transcript doesn't call out; worth naming as a trade-off (denormalized index for read speed, at the cost of write-path complexity) rather than treating it as free.
> - On payment failure, seats are unlocked immediately back to `AVAILABLE`. The transcript itself notes this could instead be "hold the lock/LOCKED status for N minutes even after a failed payment, in case of retry" — a real product decision, not an implementation detail, worth surfacing to the interviewer rather than picking silently.

---

## 13. Open Questions to Raise With the Interviewer

- Full address vs. city-only for `Theater` — does "nearest theater" ranking matter?
- What's the seat-lock TTL, and is it configurable per show (e.g. shorter for a high-demand premiere)?
- Is a `Repository`/persistence layer in scope, or is in-memory acceptable for this session?
- Single-node or must the design account for horizontal scaling from the outset? (Directly changes the locking strategy — §12.)
- Does the interviewer want full `User`/`Payment` lifecycle management, or should they stay actors? (Directly changes whether they get their own controllers — §4.6.)
- Is cancellation/refund in scope for this session, or a deliberately deferred follow-up?

