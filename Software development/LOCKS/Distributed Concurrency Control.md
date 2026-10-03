
#Concurrency #Database #Transactions #Lock


> [!tldr] `synchronized` only protects threads **inside one JVM**. The moment your service runs on 2+ machines, the critical section is no longer protected, and two users can both "successfully" book seat 10. The fix is to move the lock/validation into the **shared medium everyone talks to — the database**. Two families: **Pessimistic Concurrency Control (PCC)** — *"conflicts are likely, block them up front"* with locks held to the end of the transaction (Repeatable Read / Serializable); **Optimistic Concurrency Control (OCC)** — *"conflicts are rare, detect them at write time"* using a **version column** (usually Read Committed). To choose between them you must first understand three prerequisites: **transactions, DB locks (S/X), isolation levels**. Pick the isolation level the problem needs first — half your answer follows from it.

> [!info] Why this note exists
> Interviewers ask this in **both** rounds. HLD: *"Explain distributed concurrency control."* LLD: you finish BookMyShow / Parking Lot and they follow up with *"how do you handle concurrency?"* A one-word answer ("synchronized" or "optimistic locking") is a junior answer. A senior answer explains **what is being protected, where the lock lives, what anomaly is being prevented, and what it costs.**


## Table of contents
1. [[#1. The problem — a shared resource and a race]]
2. [[#2. Why `synchronized` is not enough]]
3. [[#3. Terminology — what "optimistic locking" really means]]
4. [[#4. Prerequisite 1 — Transactions]]
5. [[#5. Prerequisite 2 — DB locks (Shared vs Exclusive)]]
6. [[#6. Prerequisite 3 — Isolation levels and the three anomalies]]
7. [[#7. Optimistic Concurrency Control (OCC)]]
8. [[#8. Pessimistic Concurrency Control (PCC)]]
9. [[#9. Deadlock — the PCC tax]]
10. [[#10. OCC vs PCC — side by side]]
11. [[#11. How to choose — decision framework]]
12. [[#12. Applying it to BookMyShow (LLD view)]]
13. [[#13. Cross-references to vault heuristics]]
14. [[#14. Transcript corrections & engineering critique]]
15. [[#15. Interview Q&A cheat sheet]]
16. [[#16. Further reading]]

---

## 1. The problem — a shared resource and a race

**Critical section** = the piece of code where you touch a **shared resource** (a resource more than one user/thread can reach — here, a seat row).

The naive booking logic is a **check-then-act**:

```java
Seat seat = repo.findById(10);          // READ  (check)
if (seat.getStatus() == FREE) {         // decide
    seat.setStatus(BOOKED);             // WRITE (act)
    repo.save(seat);
}
```

The gap between *check* and *act* is a **[[TOCTOU]]** window. If three requests all read `FREE` inside that window, all three write `BOOKED` and all three get `success`.

```mermaid
sequenceDiagram
    autonumber
    participant U1 as User 1
    participant U2 as User 2
    participant U3 as User 3
    participant DB as DB (seat 10 = FREE)
    U1->>DB: READ seat 10
    U2->>DB: READ seat 10
    U3->>DB: READ seat 10
    DB-->>U1: FREE
    DB-->>U2: FREE
    DB-->>U3: FREE
    U1->>DB: UPDATE status = BOOKED
    U2->>DB: UPDATE status = BOOKED
    U3->>DB: UPDATE status = BOOKED
    DB-->>U1: success
    DB-->>U2: success
    DB-->>U3: success
    Note over U1,U3: One seat, three owners. This is a LOST UPDATE / double booking.
```

> [!danger] WHY this is the root of everything
> Every concurrency fix in this note is, at heart, a way to make **check + act atomic** (or to *detect* that the check went stale before the act). Keep that sentence in mind — it is the "thought process" behind both OCC and PCC.

---

## 2. Why `synchronized` is not enough

Putting `synchronized` on the critical section **does** work inside **one** process: only one thread enters; the second sees `BOOKED` and does nothing.

```java
public synchronized BookingResult book(long seatId, long userId) { ... }
```

**But the lock is an object monitor living in one JVM's heap.** Process/JVM A cannot see JVM B's monitor.

```mermaid
flowchart LR
    U1([User 1]) --> LB{{Load Balancer}}
    U2([User 2]) --> LB
    U3([User 3]) --> LB
    LB --> M1["Machine 1<br/>JVM monitor A"]
    LB --> M2["Machine 2<br/>JVM monitor B"]
    LB --> M3["Machine 3<br/>JVM monitor C"]
    M1 --> DB[("Shared DB<br/>seat 10")]
    M2 --> DB
    M3 --> DB
```

Each machine happily "locks" **its own** monitor, and all three still hit the same row.

> [!question] Why does this matter, really?
> **Process vs thread**: threads of one process share memory → a language-level lock works. Different processes (or machines) share **nothing** except external systems (DB, Redis, ZooKeeper, queue). So the lock — or the conflict detection — must live in a **shared medium**. For us, the cheapest shared medium that's already there is the **database**.

> [!tip] Link to vault heuristics
> `synchronized` gives **mutual exclusion + visibility**; `volatile` gives only **visibility** (see [[#13. Cross-references to vault heuristics]]). Neither crosses a JVM boundary. Also: a `final ConcurrentMap<Long, Seat>` cache guarantees *reference* immutability and thread-safe *operations* **per JVM** — it is not a distributed lock either.

---

## 3. Terminology — what "optimistic locking" really means

- Colloquially everybody says **"optimistic locking / pessimistic locking"** — fine in interviews and daily work.
- Precise terms: **Optimistic Concurrency Control (OCC)** and **Pessimistic Concurrency Control (PCC)**.
- WHY the distinction matters: OCC isn't a keyword or a DB feature — it's a **strategy**. In OCC you may take *no lock at all* while reading and only *detect* conflict later. Calling it "locking" misleads people into thinking some `LOCK` statement is involved.

> [!info] Mnemonic
> **Pessimist** = "someone will conflict with me → *prevent* it (block others)."
> **Optimist** = "nobody will conflict with me → *go ahead*, check at the end, retry if wrong."

---

## 4. Prerequisite 1 — Transactions

**Purpose:** a transaction groups multiple DB statements so they succeed **together or not at all** → protects **integrity / consistency** (the *A* and *C* in ACID).

**Example:** transfer ₹20 from A to B. A = 100, B = 50.

```mermaid
sequenceDiagram
    autonumber
    participant App
    participant DB
    App->>DB: BEGIN
    App->>DB: A = A - 20  (A: 100 to 80)
    DB-->>App: ok
    App->>DB: B = B + 20
    DB--xApp: FAILURE
    App->>DB: ROLLBACK
    Note over DB: A restored to 100, B stays 50 → total 150 (consistent)
```

| Scenario | A | B | Total | Consistent? |
|---|---|---|---|---|
| Initial | 100 | 50 | 150 | ✅ |
| Both succeed (commit) | 80 | 70 | 150 | ✅ |
| Failure **with** transaction (rollback) | 100 | 50 | 150 | ✅ |
| Failure **without** transaction | 80 | 50 | **130** | ❌ ₹20 vanished |

> [!success] Only two consistent end-states
> **All statements applied** (commit) **or none** (rollback to the state at transaction start).

> [!warning] WHY this matters for concurrency
> A transaction gives atomicity of *failure*, **not** automatic protection from *other* transactions. That second job is **isolation**. Beginners conflate the two; seniors keep them separate.

---

## 5. Prerequisite 2 — DB locks (Shared vs Exclusive)


**DB lock** = a guarantee that other transactions cannot modify (or even access) a locked row in conflicting ways.

| Lock                       | Symbol | Intent                                         | How many holders?                                                     |
| -------------------------- | ------ | ---------------------------------------------- | --------------------------------------------------------------------- |
| **Shared** (read lock)     | `S`    | "I'm reading; nobody may change this under me" | Many transactions can hold `S` on the same row                        |
| **Exclusive** (write lock) | `X`    | "I'm writing; stay away"                       | Only **one** holder; blocks everybody else (even readers needing `S`) |
|                            |        |                                                |                                                                       |

### Compatibility matrix (memorise this — everything else derives from it)

| Already held ↓ / Requested → | `S` requested | `X` requested |
|---|---|---|
| **`S` held** | ✅ granted | ❌ must wait |
| **`X` held** | ❌ must wait | ❌ must wait |
| **none** | ✅ | ✅ |

```
   S + S  → OK     (many readers)
   S + X  → WAIT   (writer waits for readers)
   X + S  → WAIT   (reader waits for writer)
   X + X  → WAIT   (writer waits for writer)
```

> [!question] WHY two types instead of one?
> If every access took an exclusive lock, readers would block readers for no reason. `S` lets reads run in parallel while still blocking writers. That asymmetry is the entire basis for tuning concurrency.

> [!warning] Waiting is not free
> A waiting transaction may hit a **lock-wait timeout** and be rolled back. Long-held locks ⇒ timeouts, throughput collapse, and deadlocks.

---

## 6. Prerequisite 3 — Isolation levels and the three anomalies


**Isolation** (the *I* in ACID): even when many transactions run in parallel, each should *feel* as if it runs alone. Perfect isolation is expensive (it serialises work), so databases offer **levels** that trade **safety ↔ concurrency (throughput)**.

```
 CONCURRENCY (throughput)                          SAFETY (isolation)
 ████████████████  Read Uncommitted     (level 0)  ██
 ████████████      Read Committed       (level 1)  ██████
 ████████          Repeatable Read      (level 2)  ██████████
 ████              Serializable         (level 3)  ████████████████
```

### 6.1 The three anomalies (problems to be solved)

#### (a) Dirty read — reading **uncommitted** data
T2 reads a value T1 wrote but hasn't committed; T1 then **rolls back**, so T2 acted on data that never existed.

```mermaid
sequenceDiagram
    autonumber
    participant T1 as T1 (writer)
    participant DB as DB (row 1 = FREE)
    participant T2 as T2 (reader)
    T1->>DB: UPDATE row 1 SET status = BOOKED (not committed)
    T2->>DB: SELECT row 1
    DB-->>T2: BOOKED  (dirty!)
    T1->>DB: ROLLBACK
    Note over DB: row 1 back to FREE
    Note over T2: T2 computed on a value that never officially existed
```

#### (b) Non-repeatable read — same **row**, different value
Within **one** transaction you read the same row twice and get **different values** because another transaction **committed** an update in between.

```mermaid
sequenceDiagram
    autonumber
    participant T1
    participant DB as DB (row 1 = FREE)
    participant T2
    T1->>DB: BEGIN, SELECT row 1
    DB-->>T1: FREE
    T2->>DB: UPDATE row 1 = BOOKED, COMMIT
    T1->>DB: SELECT row 1 (again)
    DB-->>T1: BOOKED
    Note over T1: Same row, same txn, two different answers
```

#### (c) Phantom read — same **query**, different set of rows
Within one transaction a range query returns **different rows** the second time because another transaction **inserted** (or deleted) a matching row.

```mermaid
sequenceDiagram
    autonumber
    participant T1
    participant DB as DB (id 1 and id 3)
    participant T2
    T1->>DB: SELECT * WHERE id > 0 AND id < 5
    DB-->>T1: 2 rows (id 1, id 3)
    T2->>DB: INSERT id 2, COMMIT
    T1->>DB: SELECT * WHERE id > 0 AND id < 5 (again)
    DB-->>T1: 3 rows (id 1, id 2, id 3)
    Note over T1: A "phantom" row appeared
```

> [!tip] Easy way to remember
> **Dirty** = read someone's *uncommitted write*. **Non-repeatable** = a *row you already read* got **updated**. **Phantom** = a *new row* appeared (or vanished) in your **range**. Row-level locks can protect rows that exist; only **range/gap locks** can protect rows that *don't exist yet* — that is why phantoms are the hardest.

### 6.2 The four isolation levels (lock-based mental model used in the video)

| Level                    | Read locking                       | Write locking                 | Dirty read  | Non-repeatable read | Phantom read |
| ------------------------ | ---------------------------------- | ----------------------------- | ----------- | ------------------- | ------------ |
| **0 – Read Uncommitted** | none                               | none                          | ⚠️ possible | ⚠️ possible         | ⚠️ possible  |
| **1 – Read Committed**   | `S`, released **right after read** | `X`, held **till end of txn** | ✅ prevented | ⚠️ possible         | ⚠️ possible  |
| **2 – Repeatable Read**  | `S`, held **till end of txn**      | `X`, held till end            | ✅           | ✅ prevented         | ⚠️ possible  |
| **3 – Serializable**     | `S` till end **+ range lock**      | `X` till end                  | ✅           | ✅                   | ✅ prevented  |

> [!info] The pattern to notice
> Each step up **holds locks longer** (or locks a wider area). Longer/wider locks ⇒ more safety ⇒ more waiting ⇒ lower concurrency. That one sentence explains the whole table.

#### How each level works (and WHY)

**Read Uncommitted** — *no locks at all.*
- Reads don't take `S`, so they see uncommitted `X`-locked data → dirty read. Anyone can change anything between your reads → non-repeatable + phantom.
- **When to use:** **read-only** workloads where approximate data is acceptable (dashboards, analytics). **Never** for read-modify-write logic like booking — you'd be deciding on data that may be rolled back.

**Read Committed** — *short `S`, long `X`.*
- `T2` writes row `a` → takes `X` and keeps it until commit. `T1` wants to read `a` → needs `S` → **blocked** until `T2` finishes. If `T2` commits, T1 sees the committed value; if `T2` rolls back, T1 sees the old value. ⇒ **no dirty read**.
- But `S` is released the instant T1 finishes reading. So between T1's two reads, T2 can take `X`, update, commit → T1's 2nd read differs ⇒ **non-repeatable read still possible**. Range queries are also unprotected ⇒ **phantoms possible**.

```mermaid
sequenceDiagram
    autonumber
    participant T1
    participant Row as Row a = 10
    participant T2
    T2->>Row: take X lock, update 10 to 11
    T1->>Row: request S lock (to read)
    Note over T1,Row: BLOCKED (X held by T2) → no dirty read
    T2->>Row: COMMIT (X released)
    Row-->>T1: S granted, reads 11
    Note over T1,Row: T1 releases S immediately
    T2->>Row: (another txn) X, update 11 to 12, COMMIT
    T1->>Row: read again
    Row-->>T1: 12  ← non-repeatable read
```

**Repeatable Read** — *`S` held to end of transaction.*
- T1 reads `a` → `S` stays. T2 wants to update `a` → needs `X` → **can't be granted while any `S` exists** → T2 waits. So T1's repeated reads always return the same value ⇒ **non-repeatable read prevented**.
- T2 may still *read* `a` (`S`+`S` OK) — only writes are blocked.
- Phantoms remain: locks cover rows that **exist**; a brand-new row in the range isn't locked by anyone.

**Serializable** — *RR + range lock.*
- Locks the matching rows **and the gaps around them** (the video's example: query `id >= 1 AND id <= 3` locks rows 1 and 3 *plus* the neighbouring range, e.g. the empty slot 2 and the edges up to 4/5) so **no insert can land inside the range**.
- Result: transactions behave as if executed one after another. Safest, slowest.

```
 id:   0     1      2     3      4     5
       |     [A]    ░░░   [B]    ░░░   |
             ▲ locked   ▲ gap    ▲ locked  ▲ gap
 Range lock = rows matching the query + the gaps next to them.
 INSERT id=2 → blocked.   → phantom impossible.
```

### 6.3 Setting the isolation level

```sql
SET TRANSACTION ISOLATION LEVEL REPEATABLE READ;
BEGIN;
-- ...
COMMIT;
```

```java
@Transactional(isolation = Isolation.REPEATABLE_READ)
public void book(...) { ... }
```

If you don't set it, the **DB default** applies (e.g. PostgreSQL / Oracle / SQL Server: **Read Committed**; MySQL InnoDB: Repeatable Read). Because defaults differ, **never rely on the default for correctness** — state it.

### 6.4 Choosing an isolation level (the video's thought process)

```mermaid
flowchart TD
    A["Analyse the requirement"] --> B{"Only reads,<br/>staleness acceptable?"}
    B -->|Yes| RU["Read Uncommitted<br/>(max concurrency)"]
    B -->|No: writes involved| C{"Dirty read<br/>acceptable?"}
    C -->|"Never for writes"| D{"Must the same row<br/>stay stable inside a txn?"}
    D -->|No| RC["Read Committed<br/>→ pair with OCC"]
    D -->|Yes| E{"Must the same range/query<br/>stay stable?"}
    E -->|No| RR["Repeatable Read<br/>→ PCC"]
    E -->|Yes| SER["Serializable<br/>→ PCC (strictest)"]
```

> [!success] Key takeaway
> **Decide the isolation level from the requirement first. Half the OCC-vs-PCC decision falls out of it.**

---

## 7. Optimistic Concurrency Control (OCC)

**Assumption:** conflicts are **rare**. So: read without holding locks, compute, and only at write time **validate that nobody changed the row**. If someone did → abort and retry.

- Typical isolation level: **Read Committed** (readers don't hold locks → high concurrency).
- Mechanism: a **version** column per row, incremented on every update.
  - Some DB/ORM stacks maintain it for you; otherwise you add a `version` column and do `version = version + 1` on every update (ORMs: JPA `@Version`).

### 7.1 Step-by-step

1. **Begin** transaction.
2. **Read** the row (`S` taken and released immediately under RC) → remember `version = v`.
3. **Compute** the change (e.g. `FREE → BOOKED`) in application memory.
4. **Write phase:** take `X` lock (`SELECT … FOR UPDATE`).
5. **Validate:** is the row's current `version` still `v`?
   - **Yes** → update data, `version = v+1`, **commit** (X released).
   - **No** → someone else won → **rollback** (X released) → **retry** / report conflict.

```mermaid
sequenceDiagram
    autonumber
    participant TA as Txn A
    participant DB as DB row id=1, FREE, v1
    participant TB as Txn B
    TA->>DB: read (S taken then released)
    DB-->>TA: FREE, version 1
    TB->>DB: read (S taken then released)
    DB-->>TB: FREE, version 1
    Note over TA,TB: Both think they can book. No locks held, so no waiting.
    TA->>DB: SELECT FOR UPDATE (X lock)
    TA->>DB: validate: db version 1 equals my read 1 → OK
    TA->>DB: UPDATE status = BOOKED, version = 2
    TA->>DB: COMMIT (X released)
    TB->>DB: SELECT FOR UPDATE (X lock)
    TB->>DB: validate: db version 2 differs from my read 1 → FAIL
    TB->>DB: ROLLBACK
    Note over TB: Retry from step 1 (or tell the user the seat is gone)
```

```mermaid
flowchart TD
    S([Begin txn]) --> R["Read row and remember version v<br/>(no lock kept)"]
    R --> C["Compute new state in memory"]
    C --> X["Take X lock<br/>(SELECT ... FOR UPDATE)"]
    X --> V{"db.version == v ?"}
    V -->|Yes| U["UPDATE data, version = v + 1"]
    U --> CM(["COMMIT, release X"])
    V -->|No| RB["ROLLBACK, release X"]
    RB --> RT{"Retry sensible?"}
    RT -->|Yes| S
    RT -->|No| ER(["Return conflict to caller"])
```

### 7.2 WHY it is designed this way

| Design choice | WHY |
|---|---|
| Read Committed | Readers keep no `S` locks → many readers/computers proceed in parallel; high concurrency. |
| Version column | Cheap, row-level "has this changed since I looked?" check. Works even though we released our read lock. |
| Take `X` **before** validating | Validation is itself a check-then-act. If we validated *without* a lock, someone could sneak in between validation and update — **the same TOCTOU bug again**. Lock → validate → write makes that window atomic. |
| `X` held until commit/abort | Prevents anyone else reading/writing a half-applied change. |
| Rollback on mismatch | Releases the lock fast and leaves the DB untouched. |

> [!warning] Cost of OCC
> Under **high contention**, many transactions do the whole read+compute and then **fail validation** → wasted work + retry storms. OCC is cheap only when conflicts are genuinely rare. (Quote of the video's rule: *"on a single resource, if there's very little chance concurrency suddenly arrives, OCC is the best fit."*)

> [!info] Production-grade variant (see §14)
> The two-step "lock then validate" can be collapsed into **one atomic statement** — a compare-and-set:
> ```sql
> UPDATE seat
>    SET status = 'BOOKED', version = version + 1
>  WHERE id = 10 AND version = 1;     -- 0 rows affected ⇒ you lost the race
> ```
> The database acquires the `X` lock *and* evaluates the `WHERE` as one indivisible step, so no explicit `SELECT … FOR UPDATE` round-trip is needed.

---

## 8. Pessimistic Concurrency Control (PCC)
*(video ≈ 53:30–56:30)*

**Assumption:** conflicts are **likely**. So: **block them up front**. Take locks as you touch data and **don't release until the transaction ends** — this is exactly the **Repeatable Read / Serializable** locking behaviour from §6.

```mermaid
sequenceDiagram
    autonumber
    participant T1
    participant DB as Rows a=FREE, b
    participant T2
    T1->>DB: read a  → S lock on a (held till end)
    T2->>DB: read a  → S lock on a (S+S ok)
    Note over T1,T2: Both can read. Neither lock is released early.
    T1->>DB: update b → X lock on b (held till end)
    T2->>DB: update a → needs X on a
    Note over T2,DB: BLOCKED — T1 still holds S on a
    T1->>DB: COMMIT (all locks released)
    DB-->>T2: X on a granted, proceeds
```

**Effect:** work gets effectively **serialised** — whoever locks first finishes first; others wait. That is the *point*: correctness by exclusion, not by retry.

> [!question] WHY would you ever choose this?
> When conflicts are **frequent** or **retrying is expensive/impossible** (payments, inventory of a hot item, side-effects that can't be re-run), it's cheaper to make people **wait in line** than to let them all do the work and throw most of it away.

> [!tip] What it looks like in code
> ```sql
> BEGIN;
> SELECT * FROM seat WHERE id = 10 FOR UPDATE;   -- X lock now, held to COMMIT
> -- check status, update status
> COMMIT;
> ```
> Taking `X` at the *first read* (instead of `S` first and `X` later) avoids the lock-upgrade deadlock described next.

---

## 9. Deadlock — the PCC tax
*(video ≈ 56:30–1:01:10)*

Use-case: `T1: read a → write b` and `T2: read b → write a`, both started in parallel.

```mermaid
sequenceDiagram
    autonumber
    participant T1
    participant A as Row a
    participant B as Row b
    participant T2
    T1->>A: read a → S lock (held)
    T2->>B: read b → S lock (held)
    T1->>B: write b → needs X
    Note over T1,B: WAIT — T2 holds S on b
    T2->>A: write a → needs X
    Note over T2,A: WAIT — T1 holds S on a
    Note over T1,T2: Each waits for the other forever → DEADLOCK
```

Wait-for graph (a **cycle** = deadlock):

```mermaid
flowchart LR
    T1(("T1")) -- "waits for X on b" --> T2(("T2"))
    T2 -- "waits for X on a" --> T1
```

**What the database does:** detects the cycle (wait-for-graph) or times the waits out, picks a **victim**, **aborts** it (releasing its locks) so the other can proceed. The aborted transaction must be **retried by the application**.

> [!warning] Ways to reduce deadlocks in PCC
> 1. **Consistent lock ordering** — always lock rows in the same order (e.g. sort seat IDs ascending when booking several seats).
> 2. **Take `X` up front** when you know you'll write (`SELECT … FOR UPDATE`) rather than `S` first and upgrade later.
> 3. **Keep transactions short** — no network calls, user think-time, or payment gateway calls while holding locks.
> 4. Set sensible **lock-wait timeouts**.

### OCC "no deadlock" — true, with a caveat
The video re-runs the same scenario under OCC/Read Committed: reads take and release `S` instantly, so each transaction ends up holding `X` on **different** rows and both commit — **no deadlock**.

> [!danger] Caveat (senior-level nuance)
> OCC removes the *read-lock* deadlocks, but any transaction still takes `X` locks during its write phase and holds them to commit. If `T1` writes `a` then `b`, while `T2` writes `b` then `a`, they can **still deadlock**. "OCC has no deadlocks" is true for the video's example, **not as a universal law**. Same cure: consistent write ordering + short write phase.

---

## 10. OCC vs PCC — side by side

| Dimension | **Optimistic (OCC)** | **Pessimistic (PCC)** |
|---|---|---|
| Core assumption | Conflicts are **rare** | Conflicts are **likely** |
| Strategy | **Detect** at write time, then retry | **Prevent** by locking up front |
| Typical isolation (video's model) | Read Committed (below RR) | Repeatable Read or Serializable |
| Read locks | Released immediately | Held to end of txn |
| Write locks | `X` only briefly in write/validate phase | `X` from the write, till end |
| Conflict detection | **Version** compare | Lock wait (blocking) |
| Concurrency / throughput | **High** | Lower (waiting, serialisation) |
| Deadlock | Much less likely (not impossible) | **Real risk** |
| Cost on conflict | Wasted work + rollback + retry | Waiting, timeouts, victim aborts |
| Long-running txns | Friendly | Hurts: long-held locks → timeouts/rollbacks |
| Best when | Low contention, retries cheap, read-heavy | High contention, retries costly, strong correctness needed |
| Failure mode under overload | **Retry storm** | **Lock queue / convoy / deadlock** |

---

## 11. How to choose — decision framework


> [!quote] The video's closing advice
> *"Never hold the opinion that optimistic is always best."* Check what isolation your problem needs → that largely decides OCC vs PCC → then apply the matching technique. A popular PCC implementation protocol is **Two-Phase Locking (2PL)** (teased for the next video → [[Two-Phase Locking (2PL)]]).

```mermaid
flowchart TD
    Q["Shared mutable resource"] --> I{"Required isolation?"}
    I -->|"RC is enough"| K{"Contention on one row?"}
    I -->|"Need RR / Serializable<br/>(stable reads, no phantoms)"| P["PCC<br/>(2PL-style locking)"]
    K -->|"Low"| O["OCC with version column<br/>+ bounded retry"]
    K -->|"High / hot row"| P2["PCC: SELECT FOR UPDATE<br/>short txn, ordered locks"]
    O --> Z{"Retry meaningful?"}
    Z -->|"No (e.g. seat gone)"| F["Fail fast: return 'unavailable'"]
    Z -->|"Yes (e.g. counter)"| R["Retry with backoff + jitter"]
```

> [!info] Rules of thumb a senior would say out loud
> - **Booking a unique seat/slot** → conflict outcome is final ("someone else got it"); OCC compare-and-set (or a conditional `UPDATE … WHERE status='FREE'`) is ideal. **Don't retry** — report unavailable.
> - **Incrementing a hot counter / decrementing flash-sale stock** → either PCC with a short `FOR UPDATE`, or an atomic `UPDATE stock = stock - 1 WHERE stock > 0`.
> - **Money transfers touching two accounts** → PCC with **ordered locking** (lock lower account id first).
> - **Read-heavy, rarely-edited content (profile, config)** → OCC.

---

## 12. Applying it to BookMyShow (LLD view)

Connect to [[Movie Ticket Booking System LLD]]: the follow-up *"how do you handle two users booking the same seat across multiple servers?"*

### 12.1 Design — concurrency as a pluggable strategy

```mermaid
classDiagram
    class SeatBookingService {
        -SeatRepository seatRepository
        -BookingConcurrencyStrategy strategy
        +bookSeat(long seatId, long userId) BookingResult
    }
    class BookingConcurrencyStrategy {
        <<interface>>
        +reserve(long seatId, long userId) BookingResult
    }
    class OptimisticBookingStrategy {
        -SeatRepository seatRepository
        +reserve(long seatId, long userId) BookingResult
    }
    class PessimisticBookingStrategy {
        -SeatRepository seatRepository
        +reserve(long seatId, long userId) BookingResult
    }
    class SeatRepository {
        <<interface>>
        +findById(long id) Optional~Seat~
        +findByIdForUpdate(long id) Optional~Seat~
        +markBookedIfVersion(long id, long version) int
    }
    class Seat {
        -long id
        -SeatStatus status
        -long version
    }
    SeatBookingService --> BookingConcurrencyStrategy
    OptimisticBookingStrategy ..|> BookingConcurrencyStrategy
    PessimisticBookingStrategy ..|> BookingConcurrencyStrategy
    OptimisticBookingStrategy --> SeatRepository
    PessimisticBookingStrategy --> SeatRepository
    note for Seat "Invariant: version >= 0, only increases on update"
```

**WHY this shape**
- **Strategy instead of `if (useOptimistic)`**: the two techniques differ in *algorithm*, not data. Composition avoids a combinatorial mess when you later add "Redis hold" or "queue-based" strategies (same instinct as `AssignmentStrategy` in [[Elevator System LLD]]).
- **Concurrency lives in the persistence boundary**, not in controllers/entities: the repository/strategy owns the locking contract; callers never think about it (Manager/Repository heuristic from [[Parking Lot LLD]]).
- Service depends on **interfaces**; `SeatStatus` is typed inline (an enum, no has-a arrow).

### 12.2 Optimistic (JPA `@Version`)

```java
@Entity
public class Seat {
    @Id private Long id;
    @Enumerated(EnumType.STRING) private SeatStatus status;   // FREE, HELD, BOOKED
    @Version private long version;                            // JPA bumps & checks it
    // getters/setters
}

@Service
public class OptimisticBookingStrategy implements BookingConcurrencyStrategy {
    private final SeatRepository seatRepository;
    // ctor omitted

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingResult reserve(long seatId, long userId) {
        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new SeatNotFoundException(seatId));
        if (seat.getStatus() != SeatStatus.FREE) {
            return BookingResult.unavailable(seatId);
        }
        seat.setStatus(SeatStatus.BOOKED);
        seatRepository.save(seat);   // UPDATE ... WHERE id=? AND version=?
        return BookingResult.success(seatId, userId);
        // loser gets ObjectOptimisticLockingFailureException at flush/commit
    }
}
```

The caller maps the exception to a business answer — **not** a blind retry:

```java
try {
    return strategy.reserve(seatId, userId);
} catch (ObjectOptimisticLockingFailureException e) {
    return BookingResult.unavailable(seatId);   // someone else won; seat is gone
}
```

> [!tip] WHY not retry here?
> Retrying re-reads the row, sees `BOOKED`, and fails anyway. Retry only helps when the **business outcome can still succeed** (e.g. incrementing a counter). Also: a retry must **re-run the whole transaction** (new transaction, fresh read), never loop *inside* the failed one.

### 12.3 Pessimistic (`SELECT … FOR UPDATE`)

```java
public interface SeatRepository extends JpaRepository<Seat, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)               // emits SELECT ... FOR UPDATE
    @Query("select s from Seat s where s.id = :id")
    Optional<Seat> findByIdForUpdate(@Param("id") long id);
}

@Transactional(isolation = Isolation.READ_COMMITTED)  // FOR UPDATE already gives the X lock
public BookingResult reserve(long seatId, long userId) {
    Seat seat = seatRepository.findByIdForUpdate(seatId)   // others WAIT here
            .orElseThrow(() -> new SeatNotFoundException(seatId));
    if (seat.getStatus() != SeatStatus.FREE) {
        return BookingResult.unavailable(seatId);
    }
    seat.setStatus(SeatStatus.BOOKED);
    return BookingResult.success(seatId, userId);
}   // commit releases the X lock
```

- Returns `Optional<Seat>` (vault `Optional` preference) instead of a nullable.
- **Multiple seats?** Sort IDs ascending and lock in that order → eliminates the cross-order deadlock from §9.

### 12.4 The catch — you can't hold a DB lock while the user pays

Payment takes minutes; a DB lock held that long kills throughput and times out. Production flow = **short-lived hold + TTL**, each step guarded by a CAS:

```mermaid
stateDiagram-v2
    [*] --> FREE
    FREE --> HELD: hold() with CAS on status and version
    HELD --> BOOKED: payment success, confirm()
    HELD --> FREE: TTL expiry or payment failure
    BOOKED --> [*]
```

```sql
-- hold: only one caller can flip FREE -> HELD
UPDATE seat
   SET status='HELD', held_by=:user, hold_expires_at=:now_plus_5m, version=version+1
 WHERE id=:id AND status='FREE';          -- rows affected = 1 → you got the hold
```

A scheduler (or a lazy check `hold_expires_at < now`) returns expired holds to `FREE`.

---

## 13. Cross-references to vault heuristics

> [!abstract] Established principles this note leans on
> - **TOCTOU / check-then-act** — the root cause in §1 and the reason the OCC validate step must be atomic with the write (§7.2).
> - **`synchronized` vs `volatile`** — `synchronized` = mutual exclusion **+** visibility; `volatile` = visibility only. Neither is distributed (§2).
> - **`final` on a collection reference** (e.g. a `ConcurrentMap` of seat holds) = reference immutability only; and it's per-JVM, so it cannot replace DB-level control.
> - **Strategy / composition over inheritance** — `BookingConcurrencyStrategy` (cf. `AssignmentStrategy` in [[Elevator System LLD]], pricing strategies in [[Parking Lot LLD]] & [[Car Rental System LLD]]).
> - **Manager/Repository heuristic** — shared seat inventory + cross-instance state ⇒ one owner (repository/manager) enforces concurrency, callers don't (from [[Parking Lot LLD]]).
> - **`Optional<T>` over nullable** for lookups — `findByIdForUpdate` (from [[Car Rental System LLD]]).
> - **Interface typing / client arrows to the interface** — if you add a `RetryingSeatBookingService` that wraps the real service (Decorator/Proxy), it implements the same interface and the client points at the **interface**, never the concrete wrapper (see [[Proxy Design Pattern]]).
> - **Mermaid invariants as `note for`** — `version >= 0` is a construction-time/scalar invariant, shown as a note, not as multiplicity.

---

## 14. Transcript corrections & engineering critique

### 14.1 Corrections to what was said in the video (already fixed inline)

> [!danger] Corrections
> 1. **"Consistency" → "Concurrency"** when describing isolation levels (RU has *highest concurrency*, *lowest* safety). *(Flagged by you.)*
> 2. **"Read committed is only used for read-only scenarios"** is a slip — the speaker means **Read Uncommitted**. Read Committed is the workhorse for **writes** too.
> 3. **Level numbering** — the speaker garbles it; correct: `0 = Read Uncommitted, 1 = Read Committed, 2 = Repeatable Read, 3 = Serializable`.
> 4. The dirty-read walkthrough **swaps transaction names mid-example** (A/B). Normalised to T1 (writer) / T2 (reader).
> 5. **"OCC has no deadlock"** — true for the demo, not universally (§9 caveat).
> 6. **"Pessimistic = RR/Serializable, Optimistic = RC"** is a *mental-model mapping*, not a law. OCC is an **application-level pattern** that can run at any isolation level, and PCC (`SELECT FOR UPDATE`) works fine at RC. Treat the mapping as a useful interview heuristic.

### 14.2 Simplifications in the video that production engineers must know

> [!warning] Reality check — lock model vs MVCC
> The video explains levels with a **pure lock-based (2PL) model**. Most modern engines (PostgreSQL, Oracle, MySQL InnoDB) implement Read Committed / Repeatable Read with **MVCC snapshots**: **readers don't block writers and writers don't block readers** for plain `SELECT`s. Consequences:
> - Plain reads under RC do **not** actually take/release `S` locks; they read the latest committed snapshot.
> - **Repeatable Read** in InnoDB/PostgreSQL uses a **transaction snapshot**, so phantoms are largely prevented there (InnoDB also uses gap/next-key locks for locking reads) — even though the SQL standard says RR *may* allow phantoms. PostgreSQL's RR is snapshot isolation, which still permits **write skew**.
> - PostgreSQL's **Serializable** is **SSI** — an *optimistic* detection technique — so "Serializable ⇒ always pessimistic" isn't strictly true.
> - Takeaway: the video's model is the right **mental model for reasoning**; verify exact behaviour per engine before relying on it.

### 14.3 Production-readiness gaps not covered in the video

| Gap | Why it bites | What a senior does |
|---|---|---|
| **Version "built-in" claim** | Engines don't expose a ready-to-use per-row app version (MySQL doesn't give you one) | Add an explicit `version BIGINT` column / JPA `@Version` |
| **Lock-then-validate = 2 round-trips** | Extra latency + lock window | Single atomic `UPDATE … WHERE id=? AND version=?` and check affected rows |
| **State-as-guard** | Often no version needed | `UPDATE seat SET status='BOOKED' WHERE id=? AND status='FREE'` |
| **Unique constraint** | Simplest correct guard for "one booking per seat" | `UNIQUE(show_id, seat_id)` on a bookings table — DB rejects the duplicate regardless of app bugs |
| **Retry policy** | Naive instant retries → retry storms | Bounded attempts, exponential backoff + **jitter**; fail fast when retry is pointless |
| **Idempotency** | Client/network retries can double-book or double-charge | Idempotency key per booking request |
| **Holding locks across payment** | Timeouts, convoy | Hold-with-TTL state machine (§12.4) |
| **Lock ordering** | Multi-seat deadlocks | Sort IDs; lock in a global order |
| **Hot row contention** | One blockbuster seat map ⇒ queue | Shard by show/screen; fine-grained rows; queue-based admission |
| **Deadlock handling** | DB aborts victim with an error | Catch deadlock/serialization errors and retry the *whole* transaction |
| **Isolation not stated** | Default differs across DBs | Declare `isolation` explicitly in `@Transactional` |
| **Non-DB shared state** | Redis holds / caches also race | Distributed lock with TTL + **fencing token**, or Redis `SET NX PX`; still keep the DB as the source of truth |
| **Observability** | You can't tune what you can't see | Metrics: lock wait time, conflict rate, retry count, deadlock count |

> [!example] Where the video stops — and what to say next in an interview
> "I'd protect the seat row with an **atomic conditional update** (compare-and-set on status/version) so it works across N instances. Booking uses a **short TTL hold** so payment doesn't hold DB locks. For hot shows I'd consider **pessimistic `FOR UPDATE` with ordered locks**; otherwise OCC. I'd also add a **unique constraint** as a last line of defence and an **idempotency key** for retries."

---

## 15. Interview Q&A cheat sheet

> [!question]- Why doesn't `synchronized` work in a distributed system?
> Its monitor lives in a single JVM's memory. Different instances/machines are different processes with separate memory, so none can see the others' lock. The lock/validation must live in a shared system (DB, Redis, ZooKeeper).

> [!question]- OCC vs PCC in one line each?
> **OCC:** assume no conflict → read freely, validate version at write, retry on conflict. **PCC:** assume conflict → take locks up front and hold them till the transaction ends.

> [!question]- What does a transaction give you that locks alone don't?
> Atomicity — all-or-nothing across multiple statements (rollback). Locks give isolation; transactions give atomic grouping; together with the isolation level they form ACID.

> [!question]- Explain Shared vs Exclusive locks and their compatibility.
> `S`+`S` compatible; `S`+`X`, `X`+`S`, `X`+`X` conflict. Many readers or one writer.

> [!question]- Dirty vs non-repeatable vs phantom read?
> Dirty = reading uncommitted data. Non-repeatable = same row changes between two reads in one txn (committed update). Phantom = same range query returns different *rows* (committed insert/delete).

> [!question]- Which isolation level prevents what?
> RU: nothing. RC: dirty. RR: dirty + non-repeatable (phantoms per standard). Serializable: all three.

> [!question]- Why does OCC take an exclusive lock before validating?
> Validation is itself check-then-act; without a lock someone could change the row between validate and write. In practice, one atomic `UPDATE … WHERE version=?` does both.

> [!question]- How can PCC deadlock? How do you prevent it?
> Circular wait (T1 holds a wants b; T2 holds b wants a). Prevent with consistent lock ordering, taking `X` up front, short transactions, timeouts; DB breaks cycles by aborting a victim.

> [!question]- Is optimistic always better because it has more concurrency?
> No. Under high contention OCC wastes work and causes retry storms; PCC's waiting can be cheaper. Choose from the required isolation, contention level and cost of retry.

> [!question]- How would you design seat booking across multiple servers?
> Atomic conditional update (status/version CAS) + short-TTL hold state machine + unique constraint + idempotency key; pessimistic `FOR UPDATE` with ordered locks for very hot rows; retries only where the business outcome can still succeed.

---

## 16. Further reading

- Pradyumna Chippigiri — *Concurrency Controls: Pessimistic vs Optimistic* (how isolation levels are implemented by OCC/PCC; when to prefer which): https://pradyumnachippigiri.substack.com/p/concurrency-controls-pessimistic
- FreeCodeCamp — *How databases guarantee isolation* (PCC vs OCC, library analogy, dirty-write prevention): https://www.freecodecamp.org/news/how-databases-guarantee-isolation/
- Vlad Mihalcea — Phantom Read & Write Skew articles; 2PL vs MVCC differences across engines: https://vladmihalcea.com/tag/serializable/
- InfoQ — *Eight Isolation Levels Every Web Developer Should Know*: https://www.infoq.com/articles/eight-isolation-levels
- McObject / Embedded Computing — *Comparing Optimistic and Pessimistic Concurrency* (OCC typically implemented via MVCC): https://embeddedcomputing.com/technology/storage/pessimistic-optimistic-generic-ref-to-images

> [!todo] Next in the series
> [[Two-Phase Locking (2PL)]] — the canonical PCC protocol (growing phase → shrinking phase; strict/rigorous 2PL), plus MVCC internals and distributed locks (Redis / ZooKeeper, fencing tokens).