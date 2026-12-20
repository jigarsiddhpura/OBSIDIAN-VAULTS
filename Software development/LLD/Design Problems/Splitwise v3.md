

> [!tldr] One-minute summary
> 
> - **Problem:** users add friends, form groups, record expenses (inside a group or directly between friends), split them (**Equal / Exact / Percentage**), settle up, and see a per-user **balance sheet**.
> - **Video's core insight (kept):** design backwards from two data shapes: what the client **sends** on "create expense" and what the balance sheet must **show**.
> - **v3 in one line:** a **single `ExpenseService`** (no group routing in the facade) + an **append-only `LedgerEntry` log as the source of truth** (balance sheets are rebuildable **projections**) + **typed `SplitSpec` inputs** (no overloaded `value` field) + **one naming convention** (`*Service` = behaviour, `*Repository` = storage).
> - **Patterns:** `SplitStrategy` (**Strategy**) behind a registry; `GroupPolicy` (**policy interface**) injected into `ExpenseService`; event-log + projection for balances.
> - **Concurrency:** appends and projection updates happen under **per-user locks in sorted userId order** (kept from v2); the log itself makes reversal, edit, settlement and audit natural.
> - **Interview framing:** a 45-minute time-box and a **10-box core diagram** are in §1.

> [!warning] Source reliability The transcript is a noisy auto-caption of Hinglish speech. The app name is rendered "Splitvoyage" (it is **Splitwise**), "retirement gathering" means _requirement_ gathering, and several stretches are fragments. Where the audio was garbled I **reconstructed** the intent from context. The author's code is in his GitHub repo (link in the video description), so verify names against it.

> [!info] This is a new file, not an edit [[Splitwise LLD]] (v2.1) is left untouched. This note applies a **second review round** on top of it. Everything the review agreed with is kept; the five disagreements are resolved in §0.

---

## 0. Review round 2: what was challenged and what changed

|#|Review point|Decision|What changed in v3|
|---|---|---|---|
|1|Mixed naming: `ExpenseService` / `LedgerService` next to `UserController` / `GroupController`|**Adopted**|One convention everywhere: **`*Service` = behaviour, `*Repository` = storage and lookup.** "Controller" and "Manager" are gone. `UserController` became `UserService` + `UserRepository`; `GroupController` became `GroupService` + `GroupRepository`.|
|2|`Splitwise` facade branches on `groupId == null`; `GroupController` acts as a mini-facade for group expenses|**Adopted**|**One `ExpenseService.createExpense`** for every expense. For a group expense it calls an injected **`GroupPolicy`** (membership checker), implemented by `GroupService`. `createExpenseInGroup` is deleted; the facade only delegates.|
|3|`Bootstrap` as a diagram box eats interview time|**Adopted for the diagram**|`Bootstrap` is **removed from the class diagram**. Wiring is a short `main()` snippet (§8.6) and a `note` on the registry. See the callout below for how this interacts with a vault heuristic.|
|4|Mutating balance maps in place under locks is a compromise; an append-only entry log is the cleaner model once reversals, edits, settlements and audit exist|**Adopted**|`LedgerEntry` + append-only `LedgerEntryRepository` are the **source of truth**. `UserExpenseBalanceSheet` is a **projection** rebuilt by replaying entries. Reversal = **compensating entries**; edit = void + create; settlement = an entry. The locks stay, but now only guard "append + update the cache".|
|5|`SplitInput(userId, BigDecimal value)` is a smell: `value` means "ignore", "rupees" or "percent"|**Adopted**|A **sealed `SplitSpec`** with three typed records (`EqualSplitSpec`, `ExactSplitSpec`, `PercentageSplitSpec`). Strategies are generic over their spec type. The old `null` vs `requireNonNull` mismatch (Equal ignored `value`, Exact required it, Percentage never checked it) cannot occur because there is no nullable `value`.|

> [!success] Kept, because the review agreed `Money` as a long count of paise · **server-side** split resolution · `ExpenseRepository` as the single source of truth for group and non-group expenses · **deadlock-free sorted lock ordering**.

> [!important] Deliberate narrowing of a vault heuristic (not a silent reversion) The vault heuristic from the Proxy note says: _the code that constructs concrete types (factory, DI container, composition root) is a distinct role from the Client and must not be the same diagram box._ That rule is **still true in the code**: `ExpenseService` receives its `SplitStrategyRegistry` and never constructs strategies; `Splitwise` never constructs services. What v3 changes is only that the construction role is **not drawn as its own box**, because in a 45-minute round it costs time better spent elsewhere. It is shown as a `main()` snippet and a diagram note. If an interviewer asks about DI or factories, draw the box then.

---

## 1. How to run this in an interview

### 1.1 The 4-step recipe (from the video)

|Step|What you do|Output|
|---|---|---|
|1|**Requirement gathering**: happy flow, then capabilities|Requirement list|
|2|**Object identification**: nouns from the flow|Candidate classes|
|3|**UML / class diagram**|One diagram|
|4|**Code**: bottom-up|Working Java|

> [!info] Why bottom-up? Define leaf data (`Money` → `Split` → `Expense`) first, then the services that orchestrate them. Every higher-level class is drawn against types that already exist, and it mirrors how you narrate: "here is the data, now here is who manipulates it."

### 1.2 A 45-minute time-box

|Minutes|Do|Say or draw|
|---|---|---|
|0 to 5|Requirements and the **two data shapes** (§3)|Ask the clarifying questions in §2.3|
|5 to 10|Object identification (§4)|Nouns, then roles: data / service / repository|
|10 to 20|**Core class diagram** (below)|Roughly 10 boxes, add the rest only if asked|
|20 to 35|Code: `ExpenseService.createExpense`, `EqualSplitStrategy`, ledger posting|The money path, end to end|
|35 to 45|**Extensions**|Settle-up, Simplify Debts, concurrency, why a ledger log|

> [!tip] The 10-box core to draw first `Splitwise`, `ExpenseService`, `LedgerService`, `SplitStrategy` (with `EqualSplitStrategy` and `PercentageSplitStrategy`), `SplitSpec`, `Expense`, `Split`, `LedgerEntry`, `UserExpenseBalanceSheet`, `User`/`Group`. Add `UserService`, `GroupService`, `GroupPolicy` and the four repositories only when the interviewer asks about membership, persistence or testing. The full diagram in §5.1 is the **reference**, not what you are expected to draw from scratch.

---

## 2. Requirements

### 2.1 The happy flow (as narrated)

1. Install the app, so I am a user.
2. **Add friends**.
3. **Create groups** (e.g. "College group", "Outing group") and add friends to a group.
4. **Add an expense**, **inside a group** or **directly** (non-group).
5. Choose **how to split** it among participants.
6. The app maintains a **balance sheet**: how much I owe each friend, how much each friend owes me.

### 2.2 Functional requirements

- Add / manage **users (friends)**.
- Create / manage **groups**; add and remove members (remove from the _group_, not from Splitwise).
- Create **expenses** inside a group _or_ standalone.
- **Split types:** Equal, Exact (called "unequal" in the video), Percentage.
    - Equal: ₹200 across 4 friends → ₹50 each.
    - Percentage: e.g. 10% / 20% / 5% / 5% …
    - Exact: the amounts must add up to the total (a split of 300 + 200 + 200 is rejected if the total is not 700).
- Maintain a **balance sheet per user** (totals and per-friend drill-down).
- **Void** an expense and **settle up**. _Not in the video; added by the reviews._

### 2.3 Out of scope (flag these in an interview)

**Simplify Debts**, multiple payers, multi-currency, notifications, a real persistence/API layer.

> [!tip] Clarifying questions worth asking
> 
> - Does the client send final **amounts** or just **intent**? _(v3: intent, typed per split kind.)_
> - One payer or several?
> - Are balances **per group** or **global**? _(v3: both, via `BalanceKey`.)_
> - Do we need an **audit trail** and reversals? _(v3: yes, which is why the ledger is an append-only log.)_

---

## 3. The two data shapes that drive the design

> [!important] The part the author stresses as "very, very important" Before drawing any UML, understand **what data comes in** and **what data must be shown**.

### 3.1 Input shape: what the client sends on "Create Expense"

```
description : "Lunch"
total       : ₹400.00
paidBy      : userA
splitSpec   : EqualSplitSpec { participantUserIds = {A, B, C, D} }
groupId     : null                      // null = non-group expense
```

The three typed specs:

|Spec|Carries|Example|
|---|---|---|
|`EqualSplitSpec`|`Set<String>` of participant ids|`{A, B, C, D}`|
|`ExactSplitSpec`|`Map<String, Money>` userId → amount|`{A: 300.00, B: 100.00}`|
|`PercentageSplitSpec`|`Map<String, BigDecimal>` userId → percent|`{A: 50, B: 25, C: 25}`|

> [!info] WHY three typed specs instead of one `SplitInput(userId, value)` One class with a `value` whose meaning depends on the split type is a **code smell**: `value` is ignored for Equal, rupees for Exact, percent for Percentage. That invites unit-confusion bugs and inconsistent null handling, and the compiler cannot help. Typed specs make **illegal states unrepresentable**:
> 
> - **No nullable meaning-by-context field.** Each spec carries exactly what its split needs.
> - **No duplicate participants.** A `Set` or a `Map` key cannot repeat, so the "no duplicates" validation disappears.
> - **No unit confusion.** Rupees are `Money`, percentages are `BigDecimal`; they are different types.
> - **Exhaustiveness.** `SplitSpec` is `sealed`, so adding a fourth kind forces the compiler to flag every place that must handle it.

> [!info] WHY the server resolves amounts (kept from v2) The video's reason for client-computes is one uniform downstream shape. v3 keeps that benefit: everything after resolution (`Expense`, `LedgerEntry`, repositories) only ever sees resolved `Split`s. What changes is **where resolution happens**: inside the server's strategy, which removes the trust boundary problem and centralises the rounding rule.

### 3.2 Output shape: what the balance sheet shows

```
┌───────────────────────── My Balance Sheet (Luffy) ──────────────────────────┐
│  Total expense (my share) : 250.00     Total payment I made : 500.00        │
│  Total I get back         : 250.00     Total I owe          :   0.00        │
├──────────────────────────────────────────────────────────────────────────────┤
│  Scope            │  Friend    │  Net  (+ they owe me, − I owe them)        │
│  non-group        │  Shubham   │  +250.00                                   │
│  "Goa trip"       │  Riya      │   −80.00                                   │
└──────────────────────────────────────────────────────────────────────────────┘
```

Everything in this view is a **projection of the ledger entries** (§7).

---

## 4. Object identification

|Noun in the flow|Becomes|Role|
|---|---|---|
|user / friend / member|`User`|immutable data|
|group|`Group`|data (membership by id)|
|expense|`Expense`|immutable data|
|"split between friends"|`Split` (userId + `Money`)|immutable data|
|rupees|`Money`|value type (long paise)|
|how an expense is split|`SplitSpec` (sealed) + `EqualSplitSpec`, `ExactSplitSpec`, `PercentageSplitSpec`|typed input|
|split rules|`SplitStrategy` + 3 concretes, `SplitStrategyRegistry`|**strategy**|
|paying back|`Settlement`|immutable data|
|"a fact about who owes whom"|`LedgerEntry`|**immutable, append-only**|
|balance sheet|`UserExpenseBalanceSheet`, `BalanceKey`|**projection** of entries|
|business operations|`UserService`, `GroupService`, `ExpenseService`, `LedgerService`|**services**|
|group-expense membership rule|`GroupPolicy`|policy interface|
|storage and lookup|`UserRepository`, `GroupRepository`, `ExpenseRepository`, `LedgerEntryRepository`|**repositories**|
|public API|`Splitwise`|facade|
|request / response shapes|`CreateExpenseRequest`, `BalanceSheetView`|DTOs|

---

## 5. Class diagram

### 5.0 Naming map (video → v3), for translating in an interview

|Video|v3|Why|
|---|---|---|
|`Splitwise`|`Splitwise` (facade, pure delegation)|no routing, no wiring|
|`UserController`|`UserService` + `UserRepository`|behaviour and storage separated|
|`GroupController`|`GroupService` + `GroupRepository` (+ `GroupPolicy`)|same; membership rule behind an interface|
|`ExpenseController`|`ExpenseService`|one creation path for every expense|
|`BalanceSheetController`|`LedgerService`|owns the log append, projection and locks|
|`SplitFactory`|`SplitStrategyRegistry`|injected lookup, not a static creator|
|`ExpenseSplit`|`SplitStrategy` (generic over its `SplitSpec`)|the strategy, not "a split"|
|`Balance` (get back + owe)|signed `Money` per `BalanceKey`, derived from `LedgerEntry`|net, not two sides|
|mutable balance maps|`LedgerEntry` log + `UserExpenseBalanceSheet` projection|audit and replay|
|`UNEQUAL` split|`EXACT` (`ExactSplitSpec`)|the name says what it carries|

### 5.1 Class diagram (single)

One diagram covers data, behaviour and storage. Reading order, top to bottom: facade and services, strategies and specs, repositories, then the data they move.

```mermaid
classDiagram
    %% ===== facade =====
    class Splitwise {
        <<facade>>
        +addUser(String userName) User
        +createGroup(String groupName, String creatorUserId) Group
        +addGroupMember(String groupId, String userId) void
        +removeGroupMember(String groupId, String userId) void
        +createExpense(CreateExpenseRequest expenseRequest) Expense
        +voidExpense(String expenseId) void
        +settleUp(Settlement settlement) void
        +showBalanceSheet(String userId) BalanceSheetView
    }

    %% ===== services: behaviour =====
    class UserService {
        <<service>>
        +createUser(String userName) User
        +renameUser(String userId, String newUserName) void
        +removeUser(String userId) void
        +findUser(String userId) Optional~User~
        +requireUser(String userId) User
    }

    class GroupService {
        <<service>>
        +createGroup(String groupName, String creatorUserId) Group
        +addMember(String groupId, String userId) void
        +removeMember(String groupId, String userId) void
        +requireAllMembers(String groupId, Collection~String~ userIds) void
    }

    class ExpenseService {
        <<service>>
        +createExpense(CreateExpenseRequest expenseRequest) Expense
        +voidExpense(String expenseId) void
    }

    class LedgerService {
        <<service>>
        -Map~String,UserExpenseBalanceSheet~ projections
        -ConcurrentMap~String,ReentrantLock~ locks
        -AtomicLong nextSequence
        +postExpense(Expense expense) void
        +reverseExpense(Expense expense) void
        +recordSettlement(Settlement settlement) void
        +hasOutstandingBalance(String userId, String groupId) boolean
        +viewBalanceSheet(String userId) BalanceSheetView
        +rebuildProjections() void
    }

    class GroupPolicy {
        <<interface>>
        +requireAllMembers(String groupId, Collection~String~ userIds) void
    }

    %% ===== split strategies and typed specs =====
    class SplitStrategyRegistry {
        -Map~SplitType,SplitStrategy~ strategies
        +resolve(Money totalAmount, SplitSpec splitSpec) List~Split~
    }

    class SplitStrategy {
        <<interface>>
        +type() SplitType
        +specType() Class~S~
        +resolve(Money totalAmount, S splitSpec) List~Split~
    }
    class EqualSplitStrategy
    class ExactSplitStrategy
    class PercentageSplitStrategy

    class SplitSpec {
        <<sealed interface>>
        +type() SplitType
        +participantUserIds() Set~String~
    }

    class EqualSplitSpec {
        <<immutable>>
        -Set~String~ participantUserIds
    }

    class ExactSplitSpec {
        <<immutable>>
        -Map~String,Money~ amountByUserId
    }

    class PercentageSplitSpec {
        <<immutable>>
        -Map~String,BigDecimal~ percentByUserId
    }

    %% ===== repositories: storage =====
    class UserRepository {
        <<interface>>
        +save(User user) void
        +findById(String userId) Optional~User~
        +delete(String userId) void
    }

    class GroupRepository {
        <<interface>>
        +save(Group group) void
        +findById(String groupId) Optional~Group~
    }

    class ExpenseRepository {
        <<interface>>
        +save(Expense expense) void
        +findById(String expenseId) Optional~Expense~
        +findByGroupId(String groupId) List~Expense~
        +markVoided(String expenseId) void
    }

    class LedgerEntryRepository {
        <<interface>>
        +append(LedgerEntry entry) void
        +findBySourceId(String sourceId) List~LedgerEntry~
        +findAllInOrder() List~LedgerEntry~
    }

    %% ===== request and response shapes =====
    class CreateExpenseRequest {
        <<immutable>>
        -String description
        -Money total
        -String paidByUserId
        -SplitSpec splitSpec
        -String groupId
    }

    class BalanceSheetView {
        <<immutable>>
        -Money totalYourExpense
        -Money totalPaymentMade
        -Money totalYouGetBack
        -Money totalYouOwe
        -Map~BalanceKey,Money~ lines
    }

    %% ===== domain data =====
    class User {
        <<immutable>>
        -String userId
        -String userName
    }

    class Group {
        -String groupId
        -String name
        -Set~String~ memberIds
        +addMember(String userId) void
        +removeMember(String userId) void
        +hasMember(String userId) boolean
    }

    class Expense {
        <<immutable>>
        -String expenseId
        -String description
        -Money amount
        -String paidByUserId
        -SplitType splitType
        -List~Split~ splits
        -String groupId
    }

    class Split {
        <<immutable>>
        -String userId
        -Money amount
    }

    class Settlement {
        <<immutable>>
        -String fromUserId
        -String toUserId
        -Money amount
        -String groupId
    }

    class LedgerEntry {
        <<immutable>>
        -String entryId
        -long sequence
        -EntryKind kind
        -String sourceId
        -String groupId
        -String debtorUserId
        -String creditorUserId
        -Money amount
    }

    class BalanceKey {
        <<immutable>>
        -String groupId
        -String counterpartyId
    }

    class UserExpenseBalanceSheet {
        -String ownerUserId
        -Map~BalanceKey,Money~ nets
        -Money totalYourExpense
        -Money totalPaymentMade
        +apply(LedgerEntry entry) void
    }

    %% ----- facade to services -----
    Splitwise --> UserService
    Splitwise --> GroupService
    Splitwise --> ExpenseService
    Splitwise --> LedgerService

    %% ----- service collaboration -----
    UserService --> UserRepository
    GroupService --> GroupRepository
    GroupService --> UserService
    GroupService --> LedgerService
    GroupService ..|> GroupPolicy

    ExpenseService --> UserService
    ExpenseService --> GroupPolicy
    ExpenseService --> SplitStrategyRegistry
    ExpenseService --> ExpenseRepository
    ExpenseService --> LedgerService
    ExpenseService ..> CreateExpenseRequest : accepts
    ExpenseService ..> Expense : creates

    LedgerService --> LedgerEntryRepository
    LedgerService ..> LedgerEntry : appends
    LedgerService "1" o-- "0..*" UserExpenseBalanceSheet : projection cache
    LedgerService ..> BalanceSheetView : returns

    %% ----- strategies and specs -----
    SplitStrategyRegistry o-- SplitStrategy : keyed by SplitType
    EqualSplitStrategy ..|> SplitStrategy
    ExactSplitStrategy ..|> SplitStrategy
    PercentageSplitStrategy ..|> SplitStrategy
    EqualSplitStrategy ..> EqualSplitSpec : resolves
    ExactSplitStrategy ..> ExactSplitSpec : resolves
    PercentageSplitStrategy ..> PercentageSplitSpec : resolves
    SplitStrategy ..> Split : produces

    EqualSplitSpec ..|> SplitSpec
    ExactSplitSpec ..|> SplitSpec
    PercentageSplitSpec ..|> SplitSpec
    CreateExpenseRequest "1" *-- "1" SplitSpec

    %% ----- what the repositories store -----
    UserRepository ..> User : stores
    GroupRepository ..> Group : stores
    ExpenseRepository ..> Expense : stores
    LedgerEntryRepository ..> LedgerEntry : stores append only

    %% ----- domain data relationships -----
    Group "0..*" ..> "0..*" User : member ids
    Expense "1" *-- "1..*" Split
    Expense "0..*" ..> "1" User : paid by id
    Expense "0..*" ..> "0..1" Group : optional group id
    Split "0..*" ..> "1" User : by id
    Settlement "0..*" ..> "2" User : from and to ids
    LedgerEntry "0..*" ..> "1..2" User : debtor and creditor ids
    UserExpenseBalanceSheet "1" ..> "0..*" BalanceKey : keys its nets
    User "1" .. "1" UserExpenseBalanceSheet : one projection per user

    %% ----- notes: invariants and roles -----
    note for Expense "Invariants. Amount is positive. At least one split. Sum of split amounts equals amount exactly. Participants are unique because the spec holds them in a Set or Map. A null group id means a non-group expense. When a group id is set the payer and every participant are group members. Voiding is recorded in ExpenseRepository and by reversal entries, never by editing the Expense."
    note for Split "Amount is zero or positive. Shares are resolved by the server, never trusted from the client."
    note for Group "Pure data. The membership policy and the settle-up-before-leaving rule live in GroupService."
    note for LedgerEntry "Append only. Never updated or deleted. Amount is signed: negative only for EXPENSE_REVERSAL. Kind is EXPENSE, EXPENSE_REVERSAL or SETTLEMENT. Debtor equal to creditor is allowed and records a payer's own share. A settlement is stored as the receiver now owing the payer, which cancels the older debt."
    note for UserExpenseBalanceSheet "Projection, not a source of truth. Rebuilt by replaying LedgerEntry in sequence order. Positive net means the counterparty owes me. Negative net means I owe them. Zero entries are removed. Mutated only by LedgerService under the owner's lock."
    note for LedgerEntryRepository "The interface has no update and no delete method, so append-only is enforced by the type."
    note for ExpenseService "One creation path for every expense. Validate. Check users exist. When a group id is present call GroupPolicy. Resolve shares through the registry. Build an immutable Expense. Post it to the ledger. Save it."
    note for LedgerService "Appends entries and updates projections while holding per-user locks acquired in sorted userId order. Totals owed and owing are derived on read. Reversal appends compensating entries."
    note for GroupPolicy "Membership rule for group expenses, implemented by GroupService. ExpenseService depends on this interface only, so the facade never routes by group id."
    note for SplitStrategy "Generic in S, where S extends SplitSpec. Each concrete strategy binds S to exactly one spec record, so strategy code has no casts."
    note for SplitStrategyRegistry "Strategies are constructed in main and passed in. ExpenseService never sees a concrete strategy."
    note "Money, SplitType and EntryKind are value types shown inline as attribute types with no arrows. Money is a long count of paise."
```

### 5.2 WHY each structural decision

> [!info] One naming convention: `*Service` = behaviour, `*Repository` = storage The same word must mean the same role everywhere on the diagram. A **repository** answers "where is X stored and how do I look it up", with no business rules. A **service** answers "what does the system do", with no storage of its own beyond a cache. The earlier mix (a `Controller` that was really a collection owner next to a `Service` that was a stateless coordinator) forced the reader to remember which "kind" each name was. The cost of a clean convention is more boxes (`UserRepository`, `GroupRepository`), which is why §1.2 lets you skip them in a 45-minute round. This still satisfies the vault's Manager/Repository heuristic: every **repository** exists because a collection has multiple callers and its membership changes independently of any instance.

> [!info] Why the facade does not route, and what `GroupPolicy` is `Splitwise.createExpense` simply calls `ExpenseService.createExpense`. The rule "if this is a group expense, the payer and every participant must be members" is **domain policy**, not routing, so it lives behind the `GroupPolicy` interface. `ExpenseService` asks the policy; `GroupService` implements it from its `GroupRepository`. Two consequences: the facade stays a pure delegator (no knowledge of groups), and a different policy (for example "creator may add non-members") is a new implementation, not a change to the service. There is **no dependency cycle**: `ExpenseService → GroupPolicy ← GroupService → LedgerService`, and `GroupService` does not depend on `ExpenseService`.

> [!info] Why an append-only ledger log is the source of truth v2 kept balances as mutable maps and, to support reversal, had to remember to apply the exact inverse of the original update. Once you add **reversals, edits, settlements and auditability**, mutating state in place is the wrong mental model: you lose the _why_ behind a balance. In v3:
> 
> - Every change to who-owes-whom is a **`LedgerEntry` fact** that is never updated or deleted.
> - The balance sheet is a **projection**: a fold over the entries. It can be thrown away and rebuilt with `rebuildProjections()`.
> - **Reversal** appends entries with negated amounts; **edit** is void plus create; **settlement** is an entry. The audit trail is the data structure itself.
> - Replay gives you a free **consistency test**: the live projection must equal the replayed one. The locks do not disappear: they now guard only "append the entries and update the cache" as one unit. Honest framing: the log makes the _model_ cleaner and reversible; it does not by itself make a single-process in-memory cache thread-safe.

> [!info] Why `UserExpenseBalanceSheet` has no repository It is a derived cache rebuildable from the log, so it is not a source of truth and does not need its own storage abstraction. `LedgerService` holds the projections privately. In production the cache would live in Redis or a table, populated by a projector that consumes entries (see R9 and R10).

> [!info] Data is immutable and id-based `Expense`, `Split`, `Settlement`, `LedgerEntry`, `User` and the specs are records. An expense or a ledger entry is a historical fact; making it mutable would let "reverse this" trust data that may have changed. Ids instead of object references let an immutable record never observe a mutable `User`, make persistence trivial, and give O(1) membership checks with a `Set<String>`.

> [!info] Why `Group` and the specs do not depend on services Arrows only point from services to data, never back. `Group` is pure data; the membership policy is in `GroupService`. A spec carries only its inputs; the algorithm that resolves it is in the strategy. This is the rule that was violated by `Group.createExpense()` in the video's design.

---

## 6. Split resolution: typed specs + Registry + Strategy

### 6.1 Flow

1. `ExpenseService.createExpense(expenseRequest)` validates the request shape (positive total, at least one participant).
2. It checks every user exists, and, when `groupId` is present, asks `GroupPolicy.requireAllMembers`.
3. It calls `strategyRegistry.resolve(total, splitSpec)`. The registry finds the strategy for `splitSpec.type()` and hands it the spec **already narrowed to the right type**.
4. The strategy returns the resolved `List<Split>`, with Σ shares == total guaranteed or an exception thrown.
5. Only then is the immutable `Expense` built, posted to the ledger, and saved.

### 6.2 Rules per spec

|Spec|Resolution rule|Rejects when|
|---|---|---|
|**`EqualSplitSpec`**|participant ids **sorted**; `total / n` in paise; the first `total % n` users in sorted order get **+1 paisa**|empty participant set (checked by `ExpenseService`)|
|**`ExactSplitSpec`**|amounts used as given|a negative share, or Σ amounts ≠ total|
|**`PercentageSplitSpec`**|`floor(total × pct / 100)` per user in paise; leftover paise (always `< n`) go **one each to the first users in sorted order**|a negative percent, or Σ percent ≠ 100|

> [!info] WHY sorted order for the remainder In v2 "the first participants" meant input order, so the same expense could resolve differently depending on how the client listed people. Sorting by `userId` makes the remainder rule **deterministic and independent of input order**. It is still biased toward the lexicographically first user; see R6.

> [!info] WHY the strategy is generic over its spec `SplitStrategy<S extends SplitSpec>` binds each concrete strategy to exactly one spec type, so `EqualSplitStrategy.resolve(Money, EqualSplitSpec)` receives an `EqualSplitSpec` with **no cast and no `instanceof`**. The single narrowing step lives in the registry, using `Class.cast`, which fails fast at runtime if a strategy is registered for the wrong type. Adding "Shares" means: one new spec record (the sealed `permits` list makes the compiler show you what else to update), one new strategy, one `SplitType` constant, one registration in `main`.

> [!tip] Connection to prior notes Same shape as `AssignmentStrategy` in [[Elevator System]]: a named strategy interface with concrete implementations. Selection by **request data** (the spec's type) goes through a registry; selection by **configuration** would be a plain injected strategy.

---

## 7. Ledger: an append-only log and its projection

### 7.1 Data model

```
LedgerEntry   (immutable, append-only, totally ordered by `sequence`)
 ├─ entryId, sequence
 ├─ kind            : EXPENSE | EXPENSE_REVERSAL | SETTLEMENT
 ├─ sourceId        : the expenseId (or a generated id for a settlement)
 ├─ groupId         : nullable, null = non-group scope
 ├─ debtorUserId    : who owes
 ├─ creditorUserId  : who is owed
 └─ amount          : signed Money (negative only for EXPENSE_REVERSAL)

UserExpenseBalanceSheet (a projection, one per user, rebuildable)
 ├─ totalYourExpense   // sum of EXPENSE / EXPENSE_REVERSAL amounts where I am the debtor (includes my own share)
 ├─ totalPaymentMade   // sum of EXPENSE / EXPENSE_REVERSAL amounts where I am the creditor (includes my own share)
 └─ nets : Map<BalanceKey(groupId?, counterpartyId), Money>
        positive = counterparty owes me, negative = I owe them, zero = removed

Derived on read (never stored):
   per counterparty c = Σ nets over all scopes for c
   totalYouGetBack = Σ positive c      totalYouOwe = Σ |negative c|
```

> [!info] WHY one entry per split, including the payer's own share When P pays ₹500 and splits it P ₹250 / U2 ₹250, two entries are written: `(debtor P, creditor P, 250)` and `(debtor U2, creditor P, 250)`. The self-entry carries no pairwise debt, but it is what makes `totalYourExpense` and `totalPaymentMade` **derivable from the log alone**: P's payment total is the sum of every entry where P is the creditor (250 + 250 = 500), and P's share is the sum where P is the debtor (250). No side counters are needed.

> [!info] WHY a settlement is stored as the receiver now owing the payer If F pays T ₹X to clear F's debt, the entry is `(debtor T, creditor F, X)`. Read it as "T now owes F X", which exactly cancels the older "F owes T X". Settlements are excluded from the expense and payment totals (they are not spending) but count in the nets, so the projection logic is one rule for all entry kinds.

> [!info] WHY signed amounts for reversal A reversal is the same debtor and creditor with a **negated amount** and kind `EXPENSE_REVERSAL`. The projection then needs no special case: the same `+=` that applied the expense undoes it. The original entries are never touched.

### 7.2 The projection fold (what `UserExpenseBalanceSheet.apply` does)

```
apply(entry):                       // called once per user involved in the entry
    iAmDebtor   = owner == entry.debtor
    iAmCreditor = owner == entry.creditor

    if entry.kind != SETTLEMENT:
        if iAmDebtor:   totalYourExpense += entry.amount
        if iAmCreditor: totalPaymentMade += entry.amount

    if iAmDebtor and iAmCreditor: return          // paying for yourself creates no pairwise debt
    if iAmCreditor: nets[(group, entry.debtor)]   += entry.amount     // they owe me more
    if iAmDebtor:   nets[(group, entry.creditor)] -= entry.amount     // I owe them more
```

### 7.3 Posting, reversing, settling

```
postExpense(expense):
    lock every involved user (payer + participants) in sorted userId order
        for each split (userId, share):
            append LedgerEntry(EXPENSE, expense.id, group, debtor = userId, creditor = payer, +share)
    unlock

reverseExpense(expense):
    lock the same set
        if an EXPENSE_REVERSAL for this source already exists: reject      // idempotent void
        for each split: append LedgerEntry(EXPENSE_REVERSAL, ..., -share)
    unlock

recordSettlement(from, to, amount, group):
    lock {from, to} sorted
        append LedgerEntry(SETTLEMENT, newId, group, debtor = to, creditor = from, +amount)

append(entry):  entryRepository.append(entry)   // 1. the fact is recorded
                project(entry)                  // 2. the cache follows
```

### 7.4 Worked example A (from the video)

**₹500 paid by User1, equal split between User1 and User2 (₹250 each).**

|Entry|kind|debtor|creditor|amount|
|---|---|---|---|---|
|1|EXPENSE|U1|U1|250|
|2|EXPENSE|U2|U1|250|

|Projection|totalYourExpense|totalPaymentMade|nets|get back|owe|
|---|---|---|---|---|---|
|**User1**|250|**500**|`(null, U2): +250`|**250**|0|
|**User2**|250|0|`(null, U1): −250`|0|**250**|

### 7.5 More worked examples

**B. ₹400 lunch, paid by A, equal across A, B, C, D (₹100 each).** Four entries (A→A, B→A, C→A, D→A at 100 each).

||expense|payment|nets|get back|owe|
|---|---|---|---|---|---|
|A|100|400|`B:+100, C:+100, D:+100`|300|0|
|B|100|0|`A:−100`|0|100|
|C|100|0|`A:−100`|0|100|
|D|100|0|`A:−100`|0|100|

**C. Netting.** A pays ₹200 split equally with B (`B owes A 100`), then B pays ₹80 split equally with A (`A owes B 40`). Nets: **A: `B: +60`, B: `A: −60`**. One line in the UI: "B owes you ₹60". The log still shows both expenses.

**D. Remainder.** ₹100 equal across A, B, C: sorted ids A, B, C → **33.34, 33.33, 33.33**. Σ = ₹100.00 exactly.

**E. Percentage.** ₹400 at 50 / 25 / 25 → **200 / 100 / 100**.

**F. Void.** Void the lunch in example B. Four `EXPENSE_REVERSAL` entries are appended with amounts −100. Replaying the log gives every net back to zero and `totalYourExpense` / `totalPaymentMade` back to zero, **while the original four entries remain in the log** for audit.

**G. Settlement.** After example A, U2 pays U1 ₹250. One `SETTLEMENT` entry: `(debtor U1, creditor U2, 250)`. U1's net with U2 goes `+250 → 0`; U2's net with U1 goes `−250 → 0`. `totalYourExpense` and `totalPaymentMade` are unchanged (a settlement is not spending).

### 7.6 Self-check invariants (use as tests)

> [!success] Invariants that must always hold
> 
> 1. **Replay equals cache:** `rebuildProjections()` produces exactly the live projections. This is the key test for the new model.
> 2. **Append-only:** entries are never changed or removed; `sequence` is strictly increasing; the repository interface exposes no update or delete.
> 3. **Per source:** for an expense, Σ EXPENSE entry amounts == expense amount; after a void, Σ (EXPENSE + EXPENSE_REVERSAL) == 0.
> 4. **Per pair (mirror):** `nets[u1][(g, u2)] == − nets[u2][(g, u1)]`. This holds by construction because both come from the same entries; the test guards the projection code.
> 5. **Global:** Σ over all users of Σ nets == **0**.
> 6. **Per user:** `Σ nets == totalPaymentMade − totalYourExpense + (settlements paid) − (settlements received)`, where the last two terms are read straight off the SETTLEMENT entries.

### 7.7 Sequence diagram

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant S as Splitwise
    participant ES as ExpenseService
    participant US as UserService
    participant GP as GroupPolicy
    participant SR as SplitStrategyRegistry
    participant SS as SplitStrategy
    participant LS as LedgerService
    participant LR as LedgerEntryRepository
    participant ER as ExpenseRepository

    C->>S: createExpense(expenseRequest)
    S->>ES: createExpense(expenseRequest)
    ES->>ES: validate total and participants
    ES->>US: requireUser for payer and each participant
    opt request has a group id
        ES->>GP: requireAllMembers(groupId, userIds)
        GP-->>ES: ok or throws
    end
    ES->>SR: resolve(totalAmount, splitSpec)
    SR->>SS: resolve(totalAmount, narrowed splitSpec)
    SS-->>SR: resolved List of Split
    SR-->>ES: resolved List of Split
    ES->>ES: build immutable Expense with generated id
    ES->>LS: postExpense(expense)
    LS->>LS: lock involved users in sorted id order
    loop one entry per split
        LS->>LR: append(entry)
        LS->>LS: update projections of debtor and creditor
    end
    LS->>LS: unlock
    ES->>ER: save(expense)
    ES-->>S: Expense
    S-->>C: Expense
```

---

## 8. Java implementation (v3, condensed)

### 8.1 Value types, specs and DTOs

```java
public enum SplitType { EQUAL, EXACT, PERCENTAGE }
public enum EntryKind { EXPENSE, EXPENSE_REVERSAL, SETTLEMENT }

public record Money(long paise) {
    public static final Money ZERO = new Money(0);

    /** Throws ArithmeticException when more than 2 decimal places are supplied. */
    public static Money ofRupees(BigDecimal rupees) {
        return new Money(rupees.setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact());
    }
    public Money plus(Money other)  { return new Money(Math.addExact(paise, other.paise)); }
    public Money minus(Money other) { return new Money(Math.subtractExact(paise, other.paise)); }
    public Money negate()           { return new Money(-paise); }
    public boolean isPositive()     { return paise > 0; }
    public boolean isNegative()     { return paise < 0; }
    public boolean isZero()         { return paise == 0; }
}

public record User(String userId, String userName) {}
public record Split(String userId, Money amount) {}
public record Settlement(String fromUserId, String toUserId, Money amount, String groupId) {}
public record BalanceKey(String groupId, String counterpartyId) {}     // groupId null = non-group scope

public record Expense(String expenseId, String description, Money amount, String paidByUserId,
                      SplitType splitType, List<Split> splits, String groupId) {
    public Expense { splits = List.copyOf(splits); }                   // defensive copy, truly immutable
}

public record LedgerEntry(String entryId, long sequence, EntryKind kind, String sourceId, String groupId,
                          String debtorUserId, String creditorUserId, Money amount) {}

public record BalanceSheetView(Money totalYourExpense, Money totalPaymentMade,
                               Money totalYouGetBack, Money totalYouOwe,
                               Map<BalanceKey, Money> lines) {}
```

```java
public sealed interface SplitSpec permits EqualSplitSpec, ExactSplitSpec, PercentageSplitSpec {
    SplitType type();
    Set<String> participantUserIds();
}

public record EqualSplitSpec(Set<String> participantUserIds) implements SplitSpec {
    public EqualSplitSpec { participantUserIds = Set.copyOf(participantUserIds); }
    @Override public SplitType type() { return SplitType.EQUAL; }
}

public record ExactSplitSpec(Map<String, Money> amountByUserId) implements SplitSpec {
    public ExactSplitSpec { amountByUserId = Map.copyOf(amountByUserId); }
    @Override public SplitType type() { return SplitType.EXACT; }
    @Override public Set<String> participantUserIds() { return amountByUserId.keySet(); }
}

public record PercentageSplitSpec(Map<String, BigDecimal> percentByUserId) implements SplitSpec {
    public PercentageSplitSpec { percentByUserId = Map.copyOf(percentByUserId); }
    @Override public SplitType type() { return SplitType.PERCENTAGE; }
    @Override public Set<String> participantUserIds() { return percentByUserId.keySet(); }
}

public record CreateExpenseRequest(String description, Money total, String paidByUserId,
                                   SplitSpec splitSpec, String groupId) {}      // groupId null = non-group
```

### 8.2 Strategies and registry

```java
public interface SplitStrategy<S extends SplitSpec> {
    SplitType type();
    Class<S> specType();
    List<Split> resolve(Money totalAmount, S splitSpec);
}

public class EqualSplitStrategy implements SplitStrategy<EqualSplitSpec> {
    @Override public SplitType type() { return SplitType.EQUAL; }
    @Override public Class<EqualSplitSpec> specType() { return EqualSplitSpec.class; }

    @Override
    public List<Split> resolve(Money totalAmount, EqualSplitSpec splitSpec) {
        List<String> userIds = new ArrayList<>(new TreeSet<>(splitSpec.participantUserIds()));  // sorted => deterministic
        int n = userIds.size();
        long base = totalAmount.paise() / n;
        long remainder = totalAmount.paise() % n;                      // 0 <= remainder < n
        List<Split> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++)
            out.add(new Split(userIds.get(i), new Money(base + (i < remainder ? 1 : 0))));
        return out;
    }
}

public class ExactSplitStrategy implements SplitStrategy<ExactSplitSpec> {
    @Override public SplitType type() { return SplitType.EXACT; }
    @Override public Class<ExactSplitSpec> specType() { return ExactSplitSpec.class; }

    @Override
    public List<Split> resolve(Money totalAmount, ExactSplitSpec splitSpec) {
        List<Split> out = new ArrayList<>();
        new TreeMap<>(splitSpec.amountByUserId()).forEach((userId, amount) -> {
            if (amount.isNegative()) throw new IllegalArgumentException("Negative share for " + userId);
            out.add(new Split(userId, amount));
        });
        Money sum = out.stream().map(Split::amount).reduce(Money.ZERO, Money::plus);
        if (!sum.equals(totalAmount))
            throw new IllegalArgumentException("Shares must add up to the total");
        return out;
    }
}

public class PercentageSplitStrategy implements SplitStrategy<PercentageSplitSpec> {
    @Override public SplitType type() { return SplitType.PERCENTAGE; }
    @Override public Class<PercentageSplitSpec> specType() { return PercentageSplitSpec.class; }

    @Override
    public List<Split> resolve(Money totalAmount, PercentageSplitSpec splitSpec) {
        TreeMap<String, BigDecimal> percents = new TreeMap<>(splitSpec.percentByUserId());   // sorted => deterministic
        if (percents.values().stream().anyMatch(p -> p.signum() < 0))
            throw new IllegalArgumentException("Percentages cannot be negative");
        BigDecimal pctSum = percents.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (pctSum.compareTo(BigDecimal.valueOf(100)) != 0)
            throw new IllegalArgumentException("Percentages must add up to 100");

        List<String> userIds = new ArrayList<>(percents.keySet());
        long[] shares = new long[userIds.size()];
        long allocated = 0;
        for (int i = 0; i < shares.length; i++) {
            shares[i] = BigDecimal.valueOf(totalAmount.paise())
                .multiply(percents.get(userIds.get(i)))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN)
                .longValueExact();
            allocated += shares[i];
        }
        long leftover = totalAmount.paise() - allocated;               // 0 <= leftover < n
        for (int i = 0; i < leftover; i++) shares[i]++;

        List<Split> out = new ArrayList<>(shares.length);
        for (int i = 0; i < shares.length; i++) out.add(new Split(userIds.get(i), new Money(shares[i])));
        return out;
    }
}

public class SplitStrategyRegistry {
    private final Map<SplitType, SplitStrategy<?>> strategies = new EnumMap<>(SplitType.class);

    public SplitStrategyRegistry(List<SplitStrategy<?>> allStrategies) {
        for (SplitStrategy<?> strategy : allStrategies) strategies.put(strategy.type(), strategy);
    }

    public List<Split> resolve(Money totalAmount, SplitSpec splitSpec) {
        SplitStrategy<?> strategy = strategies.get(splitSpec.type());
        if (strategy == null) throw new IllegalArgumentException("Unsupported split type: " + splitSpec.type());
        return resolveWith(strategy, totalAmount, splitSpec);
    }

    // The single narrowing step: Class.cast fails fast if a strategy was registered for the wrong spec type.
    private <S extends SplitSpec> List<Split> resolveWith(SplitStrategy<S> strategy, Money totalAmount, SplitSpec splitSpec) {
        return strategy.resolve(totalAmount, strategy.specType().cast(splitSpec));
    }
}
```

### 8.3 Repositories

```java
public interface UserRepository {
    void save(User user);
    Optional<User> findById(String userId);
    void delete(String userId);
}

public interface GroupRepository {
    void save(Group group);
    Optional<Group> findById(String groupId);
}

public interface ExpenseRepository {
    void save(Expense expense);
    Optional<Expense> findById(String expenseId);
    List<Expense> findByGroupId(String groupId);          // excludes voided expenses
    void markVoided(String expenseId);
}

/** Append-only by construction: there is no update and no delete. */
public interface LedgerEntryRepository {
    void append(LedgerEntry entry);
    List<LedgerEntry> findBySourceId(String sourceId);
    List<LedgerEntry> findAllInOrder();                   // ascending by sequence
}

public class InMemoryLedgerEntryRepository implements LedgerEntryRepository {
    private final List<LedgerEntry> entries = new CopyOnWriteArrayList<>();

    @Override public void append(LedgerEntry entry) { entries.add(entry); }
    @Override public List<LedgerEntry> findBySourceId(String sourceId) {
        return entries.stream().filter(e -> e.sourceId().equals(sourceId)).toList();
    }
    @Override public List<LedgerEntry> findAllInOrder() {
        return entries.stream().sorted(Comparator.comparingLong(LedgerEntry::sequence)).toList();
    }
}
```

### 8.4 Ledger: projection and service

```java
public class UserExpenseBalanceSheet {                           // a projection, rebuildable from the log
    private final String ownerUserId;
    private final Map<BalanceKey, Money> nets = new HashMap<>();
    private Money totalYourExpense = Money.ZERO;
    private Money totalPaymentMade = Money.ZERO;

    UserExpenseBalanceSheet(String ownerUserId) { this.ownerUserId = ownerUserId; }

    // package-private: only LedgerService (same package) calls this, under the owner's lock
    void apply(LedgerEntry entry) {
        boolean iAmDebtor   = ownerUserId.equals(entry.debtorUserId());
        boolean iAmCreditor = ownerUserId.equals(entry.creditorUserId());

        if (entry.kind() != EntryKind.SETTLEMENT) {             // settlements are not spending
            if (iAmDebtor)   totalYourExpense = totalYourExpense.plus(entry.amount());
            if (iAmCreditor) totalPaymentMade = totalPaymentMade.plus(entry.amount());
        }
        if (iAmDebtor && iAmCreditor) return;                    // paying for yourself: no pairwise debt

        if (iAmCreditor) adjust(new BalanceKey(entry.groupId(), entry.debtorUserId()),   entry.amount());
        if (iAmDebtor)   adjust(new BalanceKey(entry.groupId(), entry.creditorUserId()), entry.amount().negate());
    }

    private void adjust(BalanceKey key, Money delta) {
        Money updated = nets.getOrDefault(key, Money.ZERO).plus(delta);
        if (updated.isZero()) nets.remove(key); else nets.put(key, updated);
    }

    Map<BalanceKey, Money> netsSnapshot() { return Map.copyOf(nets); }
    Money totalYourExpense() { return totalYourExpense; }
    Money totalPaymentMade() { return totalPaymentMade; }
}
```

```java
public class LedgerService {
    private final LedgerEntryRepository ledgerEntries;
    private final Map<String, UserExpenseBalanceSheet> projections = new ConcurrentHashMap<>();   // rebuildable cache
    private final ConcurrentMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final AtomicLong nextSequence = new AtomicLong();

    public LedgerService(LedgerEntryRepository ledgerEntries) { this.ledgerEntries = ledgerEntries; }

    public void postExpense(Expense expense) {
        locked(involvedUsers(expense), () -> {
            for (Split split : expense.splits()) {
                append(EntryKind.EXPENSE, expense.expenseId(), expense.groupId(),
                       split.userId(), expense.paidByUserId(), split.amount());
            }
        });
    }

    public void reverseExpense(Expense expense) {
        locked(involvedUsers(expense), () -> {
            boolean alreadyReversed = ledgerEntries.findBySourceId(expense.expenseId()).stream()
                    .anyMatch(entry -> entry.kind() == EntryKind.EXPENSE_REVERSAL);
            if (alreadyReversed) throw new IllegalStateException("Expense already voided");
            for (Split split : expense.splits()) {
                append(EntryKind.EXPENSE_REVERSAL, expense.expenseId(), expense.groupId(),
                       split.userId(), expense.paidByUserId(), split.amount().negate());
            }
        });
    }

    /** F pays T: stored as "T now owes F", which cancels the older "F owes T". */
    public void recordSettlement(Settlement settlement) {
        if (!settlement.amount().isPositive() || settlement.fromUserId().equals(settlement.toUserId()))
            throw new IllegalArgumentException("Invalid settlement");
        SortedSet<String> involved = new TreeSet<>(List.of(settlement.fromUserId(), settlement.toUserId()));
        locked(involved, () -> append(EntryKind.SETTLEMENT, UUID.randomUUID().toString(), settlement.groupId(),
                                      settlement.toUserId(), settlement.fromUserId(), settlement.amount()));
    }

    public boolean hasOutstandingBalance(String userId, String groupId) {
        return locked(new TreeSet<>(List.of(userId)), () ->
            sheetOf(userId).netsSnapshot().keySet().stream()
                           .anyMatch(key -> Objects.equals(key.groupId(), groupId)));    // zero nets are removed
    }

    public BalanceSheetView viewBalanceSheet(String userId) {
        return locked(new TreeSet<>(List.of(userId)), () -> {
            UserExpenseBalanceSheet sheet = sheetOf(userId);
            Map<BalanceKey, Money> nets = sheet.netsSnapshot();

            Map<String, Money> perFriend = new HashMap<>();
            nets.forEach((key, net) -> perFriend.merge(key.counterpartyId(), net, Money::plus));

            Money getBack = Money.ZERO, owe = Money.ZERO;
            for (Money net : perFriend.values()) {
                if (net.isPositive()) getBack = getBack.plus(net);
                else if (net.isNegative()) owe = owe.plus(net.negate());
            }
            return new BalanceSheetView(sheet.totalYourExpense(), sheet.totalPaymentMade(), getBack, owe, nets);
        });
    }

    /** Replays the log into fresh projections. Run during a quiet period (see R9). */
    public void rebuildProjections() {
        List<LedgerEntry> all = ledgerEntries.findAllInOrder();
        SortedSet<String> everyone = new TreeSet<>();
        all.forEach(entry -> { everyone.add(entry.debtorUserId()); everyone.add(entry.creditorUserId()); });
        locked(everyone, () -> {
            projections.clear();
            all.forEach(this::project);
        });
    }

    // ---- internals ----
    private void append(EntryKind kind, String sourceId, String groupId,
                        String debtorUserId, String creditorUserId, Money signedAmount) {
        LedgerEntry entry = new LedgerEntry(UUID.randomUUID().toString(), nextSequence.incrementAndGet(),
                                            kind, sourceId, groupId, debtorUserId, creditorUserId, signedAmount);
        ledgerEntries.append(entry);        // 1. the fact is recorded (source of truth)
        project(entry);                     // 2. the cache follows
    }

    private void project(LedgerEntry entry) {
        sheetOf(entry.debtorUserId()).apply(entry);
        if (!entry.creditorUserId().equals(entry.debtorUserId()))
            sheetOf(entry.creditorUserId()).apply(entry);
    }

    private UserExpenseBalanceSheet sheetOf(String userId) {
        return projections.computeIfAbsent(userId, UserExpenseBalanceSheet::new);
    }

    private SortedSet<String> involvedUsers(Expense expense) {
        SortedSet<String> involved = new TreeSet<>();             // sorted => one global lock order => no deadlock
        involved.add(expense.paidByUserId());
        expense.splits().forEach(split -> involved.add(split.userId()));
        return involved;
    }

    private <T> T locked(SortedSet<String> sortedUserIds, Supplier<T> action) {
        List<ReentrantLock> held = new ArrayList<>();
        try {
            for (String userId : sortedUserIds) {
                ReentrantLock lock = locks.computeIfAbsent(userId, id -> new ReentrantLock());
                lock.lock();
                held.add(lock);
            }
            return action.get();
        } finally {
            for (int i = held.size() - 1; i >= 0; i--) held.get(i).unlock();
        }
    }

    private void locked(SortedSet<String> sortedUserIds, Runnable action) {
        locked(sortedUserIds, () -> { action.run(); return null; });
    }
}
```

### 8.5 Services and facade

```java
public interface GroupPolicy {
    void requireAllMembers(String groupId, Collection<String> userIds);
}

public class ExpenseService {
    private final UserService userService;
    private final GroupPolicy groupPolicy;
    private final SplitStrategyRegistry strategyRegistry;
    private final ExpenseRepository expenses;
    private final LedgerService ledger;

    public ExpenseService(UserService userService, GroupPolicy groupPolicy, SplitStrategyRegistry strategyRegistry,
                          ExpenseRepository expenses, LedgerService ledger) {
        this.userService = userService; this.groupPolicy = groupPolicy;
        this.strategyRegistry = strategyRegistry; this.expenses = expenses; this.ledger = ledger;
    }

    public Expense createExpense(CreateExpenseRequest expenseRequest) {
        SplitSpec splitSpec = expenseRequest.splitSpec();
        if (!expenseRequest.total().isPositive())
            throw new IllegalArgumentException("Total must be positive");
        if (splitSpec.participantUserIds().isEmpty())
            throw new IllegalArgumentException("At least one participant required");

        Set<String> everyone = new HashSet<>(splitSpec.participantUserIds());
        everyone.add(expenseRequest.paidByUserId());
        everyone.forEach(userService::requireUser);                              // every user exists
        if (expenseRequest.groupId() != null)
            groupPolicy.requireAllMembers(expenseRequest.groupId(), everyone);   // domain rule, not routing

        List<Split> splits = strategyRegistry.resolve(expenseRequest.total(), splitSpec);   // server is the source of truth
        Expense expense = new Expense(UUID.randomUUID().toString(), expenseRequest.description(),
                                      expenseRequest.total(), expenseRequest.paidByUserId(),
                                      splitSpec.type(), splits, expenseRequest.groupId());
        ledger.postExpense(expense);       // in production: log append + save in ONE transaction (see R1)
        expenses.save(expense);
        return expense;
    }

    /** Edit = voidExpense(old) then createExpense(new). */
    public void voidExpense(String expenseId) {
        Expense expense = expenses.findById(expenseId)
            .orElseThrow(() -> new NoSuchElementException("Unknown expense " + expenseId));
        ledger.reverseExpense(expense);    // compensating entries, the original entries stay in the log
        expenses.markVoided(expenseId);
    }
}
```

```java
public class GroupService implements GroupPolicy {
    private final GroupRepository groups;
    private final UserService userService;
    private final LedgerService ledger;

    public GroupService(GroupRepository groups, UserService userService, LedgerService ledger) {
        this.groups = groups; this.userService = userService; this.ledger = ledger;
    }

    public Group createGroup(String groupName, String creatorUserId) {
        userService.requireUser(creatorUserId);
        Group group = new Group(UUID.randomUUID().toString(), groupName);
        group.addMember(creatorUserId);
        groups.save(group);
        return group;
    }

    public void addMember(String groupId, String userId) {
        userService.requireUser(userId);
        requireGroup(groupId).addMember(userId);
    }

    public void removeMember(String groupId, String userId) {
        Group group = requireGroup(groupId);
        if (ledger.hasOutstandingBalance(userId, groupId))
            throw new IllegalStateException("Settle up before leaving the group");   // see R5 for the race
        group.removeMember(userId);
    }

    @Override
    public void requireAllMembers(String groupId, Collection<String> userIds) {
        Group group = requireGroup(groupId);
        for (String userId : userIds)
            if (!group.hasMember(userId)) throw new IllegalArgumentException(userId + " is not a member of " + groupId);
    }

    private Group requireGroup(String groupId) {
        return groups.findById(groupId).orElseThrow(() -> new NoSuchElementException("Unknown group " + groupId));
    }
}

public class Splitwise {                                          // facade: pure delegation, no routing, no wiring
    private final UserService userService;
    private final GroupService groupService;
    private final ExpenseService expenseService;
    private final LedgerService ledgerService;
    // constructor omitted

    public User addUser(String userName)                          { return userService.createUser(userName); }
    public Group createGroup(String groupName, String creatorUserId) { return groupService.createGroup(groupName, creatorUserId); }
    public void addGroupMember(String groupId, String userId)    { groupService.addMember(groupId, userId); }
    public void removeGroupMember(String groupId, String userId) { groupService.removeMember(groupId, userId); }
    public Expense createExpense(CreateExpenseRequest expenseRequest) { return expenseService.createExpense(expenseRequest); }
    public void voidExpense(String expenseId)                    { expenseService.voidExpense(expenseId); }
    public void settleUp(Settlement settlement)                  { ledgerService.recordSettlement(settlement); }
    public BalanceSheetView showBalanceSheet(String userId)      { return ledgerService.viewBalanceSheet(userId); }
}
```

> [!note] Not shown: `UserService` (`createUser` generates the id and saves through `UserRepository`; `requireUser` throws `NoSuchElementException`), `Group` (a `Set<String>` built with `ConcurrentHashMap.newKeySet()`), and the in-memory repositories for users, groups and expenses (maps behind the interfaces).

### 8.6 Wiring (the 30-second version, replaces the `Bootstrap` box)

```java
public static void main(String[] args) {
    UserService userService = new UserService(new InMemoryUserRepository());
    LedgerService ledgerService = new LedgerService(new InMemoryLedgerEntryRepository());
    GroupService groupService = new GroupService(new InMemoryGroupRepository(), userService, ledgerService);

    SplitStrategyRegistry registry = new SplitStrategyRegistry(List.of(
        new EqualSplitStrategy(), new ExactSplitStrategy(), new PercentageSplitStrategy()));

    ExpenseService expenseService = new ExpenseService(userService, groupService, registry,
                                                       new InMemoryExpenseRepository(), ledgerService);
    Splitwise splitwise = new Splitwise(userService, groupService, expenseService, ledgerService);

    User alice = splitwise.addUser("Alice");
    User bob   = splitwise.addUser("Bob");
    splitwise.createExpense(new CreateExpenseRequest(
        "Lunch", Money.ofRupees(new BigDecimal("400")), alice.userId(),
        new EqualSplitSpec(Set.of(alice.userId(), bob.userId())), null));
    System.out.println(splitwise.showBalanceSheet(alice.userId()));
}
```

---

## 9. Cross-references to established vault heuristics

> [!success] Heuristics applied here
> 
> - **Manager/Repository heuristic ([[Parking Lot]]):** each `*Repository` exists because a collection has multiple callers and its membership changes independently of any instance. v3 names that role consistently (`*Repository`) and keeps behaviour in `*Service`.
> - **Composition over inheritance / Strategy ([[Parking Lot]], [[Car Rental System]], [[Elevator System]]):** split rules are strategies behind `SplitStrategy`, not an expense subclass tree.
> - **`AssignmentStrategy` precedent ([[Elevator System]]):** the same "named strategy interface plus concretes" move, now with a typed input per strategy.
> - **`Optional` over null ([[Car Rental System]]):** `findUser`, `findById` return `Optional<T>`. The one deliberate nullable is `groupId` on `Expense`, `CreateExpenseRequest` and `LedgerEntry`, where null means the non-group scope.
> - **Abstract class vs interface:** `SplitStrategy`, `SplitSpec`, `GroupPolicy` and the repositories hold **no per-instance state**, so they are interfaces. `Group` and `UserExpenseBalanceSheet` hold state, so they are classes.
> - **Enum and value types in UML:** `SplitType`, `EntryKind` and `Money` appear as inline attribute types with **no has-a arrows**.
> - **Scalar constraints as `note for`:** positive amount, at least one split, Σ shares == total, append-only and the projection rules are Mermaid notes, not multiplicity arrows.
> - **Client arrows point to the interface:** `ExpenseService` depends on `GroupPolicy` and on `SplitStrategyRegistry` (which hands out the `SplitStrategy` interface), never on a concrete strategy or on `GroupService`.
> - **Construction role (narrowed, see §0):** still distinct from the client **in code** (`main()` wires everything, services never construct their collaborators), but not drawn as a diagram box in this interview-prep note.
> - **Named parameters in UML signatures:** every method in the class diagram lists parameter names with types (`resolve(Money totalAmount, S splitSpec)`).
> - **One class diagram per note:** data, behaviour and storage are in the single diagram in §5.1.
> - **One naming convention per diagram:** `*Service` = behaviour, `*Repository` = storage.
> - **`@Override` discipline:** every implementing method in §8 carries `@Override`.
> - **`final` on a collection reference:** `locks` and `projections` are `final` fields holding concurrent maps; `final` guarantees only the **reference**.
> - **`volatile` vs `synchronized`:** a `volatile` field would give visibility but not atomic read-modify-write on a projection. The ledger needs **mutual exclusion**, so it uses `ReentrantLock`, which also gives the happens-before edge.
> - **Fail-fast ordering:** validate and resolve **before** appending; a rejected request leaves the log untouched (same instinct as [[Distributed Concurrency Control]]).

---

## 10. Critique

### 10.1 What v3 fixed relative to v2.1

|v2.1 weakness|v3|
|---|---|
|Mixed Controller / Service naming|One convention, `*Service` and `*Repository`|
|Facade branched on `groupId`; `GroupController` was a mini-facade|Single `ExpenseService` + injected `GroupPolicy`|
|`Bootstrap` box cost interview time|Removed from the diagram; `main()` snippet|
|Balances mutated in place; reversal needed the exact inverse|Append-only log + rebuildable projection; reversal by compensating entries|
|Overloaded `SplitInput.value`|Sealed typed specs; duplicates and null-meaning impossible|
|Remainder depended on input order|Sorted by `userId`|
|Settlement counters on the sheet|Settlement is just an entry; no side counters|

### 10.2 Residual risks in v3

> [!danger] R1: appending to the log and saving the expense are not atomic `ledger.postExpense` succeeds, then `expenses.save` throws: entries exist for an expense with no record. In memory, compensate by calling `reverseExpense` in a `catch`. In production put both in **one transaction**, or write the expense record and its entries via a transactional outbox. Because the log is the truth, prefer to make the _expense record_ the thing that can be reconstructed from entries, not the reverse.

> [!danger] R2: no idempotency A client retry after a timeout appends the same entries twice. Add a client-supplied `requestId` to `CreateExpenseRequest` and make `createExpense` return the original result for a repeated id.

> [!warning] R3: lock map grows without bound One `ReentrantLock` per user id is never evicted. Use **striped locks** (hash the id into a fixed array, still acquiring in sorted stripe order) or evict idle entries.

> [!warning] R4: sequence is not tied to commit order across processes `AtomicLong` gives a total order inside one JVM. Across processes you need a database sequence, a log offset, or a hybrid logical clock, otherwise replay order is ambiguous.

> [!warning] R5: leave-group check-then-act race `hasOutstandingBalance` then `removeMember` is a TOCTOU window: an expense can be posted between the two calls. Hold a per-group lock across both, or mark the member "leaving" and reject new expenses for them.

> [!info] R6: rounding bias Sorted order makes the remainder deterministic but still favours the lexicographically first user. Alternatives: rotate by `expenseId` hash, let the payer absorb it, or use **largest-remainder** allocation for percentages. This is a product decision; state it in the API docs.

> [!info] R7: currency `Money` has no currency. Multi-currency needs `Money(long minor, Currency currency)` and a rule that entries only combine equal currencies.

> [!warning] R8: settlements cannot be reversed and are not user-validated `recordSettlement` appends a fact but offers no void, and it does not check that both users exist (the expense path does via `UserService`). Add a `SETTLEMENT_REVERSAL` kind and a `SettlementService` (or reuse `UserService.requireUser`) when needed.

> [!warning] R9: projection drift and rebuild A bug in `apply` silently desynchronises the cache. Run a periodic **verify job** (rebuild into a scratch map and compare) and expose `rebuildProjections()` for repair. In this implementation it must run in a quiet period, because it locks only the users already present in the log.

> [!info] R10: unbounded log growth The log only grows. Take **snapshots** of each projection at a known `sequence` and replay only entries after it; archive old entries. The entry `sequence` is what makes that checkpoint safe.

> [!info] R11: projection updates inline Updating the cache inside `append` couples the write path to the read model. Once there is a second consumer (notifications, analytics), publish a `LedgerEntryAppended` event and let the projector be a subscriber ([[Observer Pattern]]). Only do this when a second consumer exists, because it makes atomicity harder to reason about.

> [!info] R12: multiple payers Still open. Generalise `paidByUserId` to a payer-to-amount map; an expense then emits entries for each `(debtor, creditor)` pairing of net contributions.

---

## 11. Extension: Simplify Debts (teased at the end of the video)

The author says Splitwise's CEO describes "simplify expenses" as a **graph problem** and promises a later video. It is not in the transcript; this is my outline.

- People are **nodes**, debts are **directed weighted edges** (debtor → creditor).
- With v3's data it is almost free: each user's **net per counterparty** is already in the projection. Collapse across scopes (or run it **within one group scope** to match the product's "simplify within group"), compute each person's overall net, and split into creditors (net > 0) and debtors (net < 0).
- **Greedy min-cash-flow:** repeatedly match the largest debtor with the largest creditor (two heaps), settle `min(|debt|, credit)`, push the remainder back. This reduces the number of transfers; finding the _absolute_ minimum is NP-hard in general, so greedy is the standard interview answer.
- Output is a list of suggested `Settlement`s the user can accept, which feed straight into `LedgerService.recordSettlement`.

---

## 12. Likely interviewer follow-ups

|Question|Strong answer|
|---|---|
|Why a ledger log instead of updating balances?|Reversal, edit, settlement and audit all become "append a fact". The balance sheet is a rebuildable projection, and replay-equals-cache is a built-in test. The locks remain only to keep append and cache update atomic.|
|Add a "Shares" split (2:1:1)?|One new `SharesSplitSpec` record (the sealed `permits` list guides the compiler), one `SharesSplitStrategy`, one `SplitType` constant, one registration in `main`. Service, ledger and repositories untouched.|
|Why typed specs, not one input class with `value`?|`value` would mean "ignore", "rupees" or "percent" depending on type, which invites unit and null bugs. Typed specs make illegal states unrepresentable and remove duplicate-participant validation.|
|Where does the group-membership rule live?|Behind `GroupPolicy`, implemented by `GroupService`. `ExpenseService` stays the single creation path and the facade does no routing.|
|How do you void or edit an expense?|Void appends compensating entries (negated amounts) and marks the expense voided; edit is void plus create. Original entries are never touched.|
|How is it thread-safe?|Entries are appended and projections updated under per-user locks acquired in sorted `userId` order (no deadlock). In production, a transaction or a single-writer log.|
|What is the balance-sheet data structure?|Signed net `Money` per `BalanceKey(groupId, counterpartyId)`, projected from the entries. Get-back and owe are derived on read.|
|How do you test it?|Property tests on the six invariants in §7.6, especially "replay equals live projection" and "apply then void returns to zero".|
|How do you scale it?|Partition the log by `userId` or `groupId`, keep snapshots of projections at a known sequence, rebuild only the tail.|
|Where would notifications go?|A `LedgerEntryAppended` event published after commit, with the projector and notifier as subscribers ([[Observer Pattern]]).|

---

## 13. Quick revision checklist

- [ ] Start with **requirements → objects → UML → code**; gather the happy flow first, then the two data shapes.
- [ ] **One naming convention:** `*Service` = behaviour, `*Repository` = storage. Data is immutable and id-based.
- [ ] **One `ExpenseService` creation path;** group rule behind `GroupPolicy`; the facade only delegates.
- [ ] **Typed `SplitSpec` + generic `SplitStrategy` + registry;** the server resolves amounts and Σ shares == total by construction.
- [ ] **Append-only `LedgerEntry` log is the truth;** balance sheet = projection; void = compensating entries; settle = an entry.
- [ ] Per-user locks in **sorted order**; state the six invariants (replay equals cache first).
- [ ] 45-minute plan: **10-box core diagram**, code the money path, spend the last 10 minutes on settlements, Simplify Debts and concurrency.
- [ ] Volunteer the residual gaps: atomic append + save, idempotency, cross-process sequence, leave-group race, rounding bias, currency, multiple payers.