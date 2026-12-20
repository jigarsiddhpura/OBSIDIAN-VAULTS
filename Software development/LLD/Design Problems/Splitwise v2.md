


> [!tldr] One-minute summary
> 
> - **Problem:** users add friends, form groups, record expenses (inside a group or directly between friends), split them (**Equal / Unequal / Percentage**), and see a per-user **balance sheet** (who owes me, whom do I owe).
> - **Video's core insight (kept):** design backwards from two data shapes: what the client **sends** on "create expense" and what the balance sheet must **show**. Everything else is plumbing between them.
> - **v2 design (this note):** immutable data (`User`, `Group`, `Expense`, `Split`, `Settlement`, `Money`) + **managers** that own collections (`UserController`, `GroupController`) + **stateless services** that coordinate (`ExpenseService`, `LedgerService`) + a thin **`Splitwise` facade** + a separate **`Bootstrap` composition root** that constructs and wires everything.
> - **Patterns:** `SplitStrategy` (**Strategy**) chosen through an **injected `SplitStrategyRegistry`**; the server **resolves** shares from client _intent_ instead of trusting client arithmetic.
> - **Balance sheet heart:** one **signed net `Money` per `BalanceKey(groupId, counterpartyId)`**. "Get back" and "owe" totals are **derived on read**, not stored.
> - **Concurrency:** `LedgerService` takes **per-user locks in sorted userId order**, then posts every delta for one expense as a unit.
> - **Teased in the video, outlined here:** Simplify Debts (graph / min cash flow).

---

## 0. What changed from the video's design (v1 → v2)

|#|Review finding|Resolution in v2|Where|
|---|---|---|---|
|1|`Group` depended on `ExpenseController` (entity → controller)|`Group` is pure data; `GroupController.createExpenseInGroup` checks membership then delegates|§5.1, §8|
|2 + 7|Factory pointed only at the interface; static factory + enum switch|**Injected `SplitStrategyRegistry`**; concrete strategies are constructed only by **`Bootstrap`** (the construction role is its own box)|§5.1, §6|
|3|`Balance` stored both get-back and owe|**Signed net `Money`** per `BalanceKey`; totals derived|§7|
|4|Standalone expenses had no owner|**`ExpenseRepository`** is the single source of truth; `Expense.groupId` is nullable|§5.1|
|5|Strategy only validated, trusting client arithmetic|Strategy **`resolve`s** shares from intent; `PercentageSplitStrategy` is now real|§6|
|6|`Expense` / `ExpenseSplit` / `Split` easy to confuse|`ExpenseSplit` → **`SplitStrategy`**|§5.1|
|8|"Controller" meant both manager and service|Managers keep _Controller_; stateless coordinators are **`ExpenseService`** and **`LedgerService`**|§5.2|
|9|Entities held by reference, `List` membership|Hold **ids**; `Set<String>` members; `Expense` and `Split` **immutable**|§5.1|
|10|Ledger lived inside `User`|**`BalanceSheetRepository`** keyed by `userId`|§5.1|
|11|No multiplicities, no invariants|Multiplicities and `note for` invariants on the class diagram|§5.1|
|13|6-argument `createExpense`, `double` money, `void` show|**`CreateExpenseRequest`**, **`Money`** (long paise), **`BalanceSheetView`**|§5.1, §8|
|14|Facade composed shared objects; clients built entities|**`Bootstrap`** wires; services build entities and generate ids|§5.1|
|15|No settlement|**`Settlement`** + `LedgerService.applySettlement`|§7|

> [!info] v2.1 (2026-12-20)
> 
> - **Every method signature in the diagram now names its parameters** (for example `addMember(String groupId, String userId)`, not `addMember(String, String)`), with names chosen to read correctly in context. The Java code, sequence diagram and prose use the same names.
> - **The two class diagrams were merged into one** (§5.1), so data, behaviour and wiring are read in a single place.

> [!note] Three refinements beyond the review list
> 
> - **Group holds no expense list.** With `Expense.groupId` plus `ExpenseRepository.findByGroupId`, a second list inside `Group` would be duplicated state that can drift. The repository is the single source of truth.
> - **`ExpenseController` became `ExpenseService`** by the same role-naming reasoning as `BalanceSheetController` → `LedgerService`: after the repository fix it owns no collection.
> - **Per-user settlement counters** (`totalSettledOut`, `totalSettledIn`) exist so the per-user invariant (§7.6) stays exact once settlements exist.

---

## 1. How the author frames the interview (the 4-step recipe)

|Step|What you do|Output|
|---|---|---|
|1|**Requirement gathering**: define the happy flow, then list capabilities|Functional requirement list|
|2|**Object identification**: nouns from the flow|Candidate classes|
|3|**UML / class diagram**: relationships + responsibilities|Diagram|
|4|**Code**: bottom-up|Working Java|

> [!info] Why bottom-up? Define leaf data objects first (`Money` → `Split` → `Expense`), then the services that orchestrate them. Every higher-level class is then drawn against types that already exist, and it mirrors how you narrate it: "here is the data, now here is who manipulates it."

---

## 2. Requirements

### 2.1 The happy flow (as narrated)

1. Install the app, so I am a user.
2. **Add friends**.
3. **Create groups** (e.g. "College group", "Outing group") and add friends to a group.
4. **Add an expense**, **inside a group** or **directly** (non-group, just between friends).
5. Choose **how to split** it among participants.
6. The app maintains a **balance sheet**: how much I owe each friend, how much each friend owes me.

### 2.2 Functional requirements

- Add / manage **users (friends)**.
- Create / manage **groups**; add and remove members (remove from the _group_, not from Splitwise).
- Create **expenses** inside a group _or_ standalone.
- **Split types:** Equal, Unequal (exact amounts), Percentage.
    - Equal: ₹200 across 4 friends → ₹50 each.
    - Percentage: e.g. 10% / 20% / 5% / 5% …
    - Unequal appears in the video's validation discussion (a split such as 300 + 200 + 200 = 700 must be rejected if the declared total differs).
- Maintain a **balance sheet per user** (totals and per-friend drill-down).
- **Settle up** (record a payment that clears debt). _Not in the video; promoted into scope by the review._

### 2.3 Out of scope (flag these in an interview)

**Simplify Debts**, multiple payers, multi-currency, notifications, expense _edit_ as a first-class API (it is reverse + re-apply, see §12), persistence/API layer.

> [!tip] Clarifying questions worth asking the interviewer
> 
> - Does the client send final **amounts** or just **intent** (equal / percentages / exact amounts)? _(v2 chooses intent, see §3.)_
> - One payer or several?
> - Are balances **per group** or **global** between two friends? _(v2: both, via `BalanceKey`.)_
> - Is settle-up and simplify-debts in scope?

---

## 3. The two data shapes that drive the whole design

> [!important] The part the author stresses as "very, very important" Before drawing any UML, understand **what data comes in** and **what data must be shown**. The classes fall out of these.

### 3.1 Input shape: what the client sends on "Create Expense"

Example: _Lunch, ₹400, paid by me, split Equal across 4 people._

```
description : "Lunch"
total       : ₹400.00
paidBy      : userA
splitType   : EQUAL
inputs      : [ (userA), (userB), (userC), (userD) ]      // EQUAL: no values needed
groupId     : null                                       // null = non-group expense
```

Percentage case: `inputs = [(A, 50), (B, 25), (C, 25)]`. Unequal: `[(A, 300.00), (B, 100.00)]`.

**The decision point the video discusses:** who computes rupee amounts from percentages?

|Option|Client sends|Server does|Verdict|
|---|---|---|---|
|**v1 (video)**|`(user, amount)` pairs|validates only|Uniform shape, but the server **trusts client arithmetic** and every rounding problem lands in validators|
|**v2 (this note)**|`(user, intent value)`|**resolves** amounts, guarantees Σ shares == total|Server is the source of truth; rounding policy lives in one place|

> [!info] WHY v2 flips the video's choice The video's reason for client-computes is real: one uniform downstream shape (`user → amount`). v2 **keeps that benefit** by making the _resolved_ `List<Split>` the uniform shape (everything after the strategy, including `Expense`, `LedgerService` and the repository, only ever sees resolved `Split`s). What changes is **where resolution happens**: inside the server's strategy, not in the caller. This removes the trust boundary problem and the Σ-equality epsilon checks entirely.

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

Per user the view needs: **2 stored totals, 2 derived totals, and a map `BalanceKey → signed net`**.

---

## 4. Object identification

|Noun in the flow|Becomes|Kind|
|---|---|---|
|user / friend / member|`User`|immutable data|
|group|`Group`|data (membership by id)|
|expense|`Expense`|**immutable data**|
|"split between friends"|`Split` (userId + `Money`)|immutable data|
|rupees|`Money`|value type (long paise)|
|split rules|`SplitStrategy` + 3 concretes|**strategy**|
|"which rule for this type?"|`SplitStrategyRegistry`|injected lookup|
|balance sheet|`UserExpenseBalanceSheet`, `BalanceKey`|data|
|paying back|`Settlement`|immutable data|
|collections of users / groups|`UserController`, `GroupController`|**managers**|
|coordinate expense creation|`ExpenseService`|**stateless service**|
|money movements|`LedgerService`|**stateless service** (owns locks)|
|storage of expenses / sheets|`ExpenseRepository`, `BalanceSheetRepository`|**repositories**|
|the app's public API|`Splitwise`|**facade**|
|constructing and wiring|`Bootstrap`|**composition root**|
|request / response shapes|`CreateExpenseRequest`, `SplitInput`, `BalanceSheetView`|DTOs|

---

## 5. Class diagram

### 5.0 Naming map (video → v2), for translating in an interview

|Video (v1)|v2|Why|
|---|---|---|
|`Splitwise` (driver + wiring)|`Splitwise` (facade only)|wiring moved to `Bootstrap`|
|`UserController`, `GroupController`|same|they own collections, so manager is the right role|
|`ExpenseController`|`ExpenseService`|owns no collection after the repository split|
|`BalanceSheetController`|`LedgerService`|stateless, and it now owns the locks|
|`SplitFactory`|`SplitStrategyRegistry`|injected lookup, not a static creator|
|`ExpenseSplit`|`SplitStrategy`|it is the strategy, not "a split"|
|`Balance` (getBack + owe)|signed `Money` per `BalanceKey`|net, not two sides|
|`double` amounts, `User` references|`Money` (paise), ids|exactness, immutability|

### 5.1 Class diagram

One diagram covers data, behaviour and wiring, so the whole design can be read (and drawn in an interview) in one place. Reading order, top to bottom: construction and entry points, managers and services, strategies, repositories, then the data they move.

```mermaid
classDiagram
    %% ===== construction and entry point =====
    class Bootstrap {
        <<bootstrap>>
        +build() Splitwise
    }

    class Splitwise {
        <<facade>>
        +addUser(String userName) User
        +createGroup(String groupName, String creatorUserId) Group
        +createExpense(CreateExpenseRequest expenseRequest) Expense
        +deleteExpense(String expenseId) void
        +settleUp(Settlement settlement) void
        +showBalanceSheet(String userId) BalanceSheetView
    }

    %% ===== managers: own a collection =====
    class UserController {
        <<manager>>
        -Map~String,User~ users
        +createUser(String userName) User
        +removeUser(String userId) void
        +updateUser(User updatedUser) void
        +getUser(String userId) Optional~User~
    }

    class GroupController {
        <<manager>>
        -Map~String,Group~ groups
        +createGroup(String groupName, String creatorUserId) Group
        +getGroup(String groupId) Optional~Group~
        +addMember(String groupId, String userId) void
        +removeMember(String groupId, String userId) void
        +createExpenseInGroup(CreateExpenseRequest expenseRequest) Expense
    }

    %% ===== services: stateless coordinators =====
    class ExpenseService {
        <<service>>
        +createExpense(CreateExpenseRequest expenseRequest) Expense
        +deleteExpense(String expenseId) void
    }

    class LedgerService {
        <<service>>
        -ConcurrentMap~String,ReentrantLock~ locks
        +apply(Expense expense) void
        +reverse(Expense expense) void
        +applySettlement(Settlement settlement) void
        +hasOutstandingBalance(String userId, String groupId) boolean
        +view(String userId) BalanceSheetView
    }

    %% ===== split strategies =====
    class SplitStrategyRegistry {
        -Map~SplitType,SplitStrategy~ strategies
        +get(SplitType splitType) SplitStrategy
    }

    class SplitStrategy {
        <<interface>>
        +type() SplitType
        +resolve(Money totalAmount, List~SplitInput~ splitInputs) List~Split~
    }
    class EqualSplitStrategy
    class UnequalSplitStrategy
    class PercentageSplitStrategy

    %% ===== repositories =====
    class ExpenseRepository {
        <<interface>>
        +save(Expense expense) void
        +findById(String expenseId) Optional~Expense~
        +findByGroupId(String groupId) List~Expense~
        +delete(String expenseId) void
    }

    class BalanceSheetRepository {
        <<interface>>
        +getOrCreate(String userId) UserExpenseBalanceSheet
    }

    %% ===== request and response shapes =====
    class CreateExpenseRequest {
        <<immutable>>
        -String description
        -Money total
        -String paidByUserId
        -SplitType splitType
        -List~SplitInput~ inputs
        -String groupId
    }

    class SplitInput {
        <<immutable>>
        -String userId
        -BigDecimal value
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

    class BalanceKey {
        <<immutable>>
        -String groupId
        -String counterpartyId
    }

    class UserExpenseBalanceSheet {
        -Map~BalanceKey,Money~ nets
        -Money totalYourExpense
        -Money totalPaymentMade
        -Money totalSettledOut
        -Money totalSettledIn
    }

    %% ----- construction -----
    Bootstrap ..> Splitwise : builds
    Bootstrap ..> EqualSplitStrategy : constructs
    Bootstrap ..> UnequalSplitStrategy : constructs
    Bootstrap ..> PercentageSplitStrategy : constructs

    %% ----- facade, managers, services -----
    Splitwise --> UserController
    Splitwise --> GroupController
    Splitwise --> ExpenseService
    Splitwise --> LedgerService

    GroupController --> UserController
    GroupController --> ExpenseService
    GroupController --> LedgerService

    ExpenseService --> UserController
    ExpenseService --> SplitStrategyRegistry
    ExpenseService --> ExpenseRepository
    ExpenseService --> LedgerService
    ExpenseService ..> SplitStrategy : resolves through
    ExpenseService ..> Expense : creates

    LedgerService --> BalanceSheetRepository
    LedgerService ..> BalanceSheetView : returns

    %% ----- strategies -----
    SplitStrategyRegistry o-- SplitStrategy : keyed by SplitType
    EqualSplitStrategy ..|> SplitStrategy
    UnequalSplitStrategy ..|> SplitStrategy
    PercentageSplitStrategy ..|> SplitStrategy
    SplitStrategy ..> Split : produces

    %% ----- what the managers and repositories hold -----
    UserController "1" o-- "0..*" User : holds
    GroupController "1" o-- "0..*" Group : holds
    ExpenseRepository ..> Expense : stores
    BalanceSheetRepository ..> UserExpenseBalanceSheet : stores

    %% ----- request shape -----
    CreateExpenseRequest "1" *-- "1..*" SplitInput

    %% ----- domain data relationships -----
    Group "0..*" ..> "0..*" User : member ids
    Expense "1" *-- "1..*" Split
    Expense "0..*" ..> "1" User : paid by id
    Expense "0..*" ..> "0..1" Group : optional group id
    Split "0..*" ..> "1" User : by id
    Settlement "0..*" ..> "2" User : from and to ids
    User "1" .. "1" UserExpenseBalanceSheet : keyed by userId
    UserExpenseBalanceSheet "1" ..> "0..*" BalanceKey : keys its nets

    %% ----- notes: invariants and roles -----
    note for Expense "Invariants. Amount is positive. At least one split. Sum of split amounts equals amount exactly. No duplicate user ids in splits. A null group id means a non-group expense. When a group id is set the payer and every participant are group members."
    note for Split "Amount is zero or positive. Shares are resolved by the server, never trusted from the client."
    note for Group "Pure data. Membership policy such as the settle-up-before-leaving rule lives in GroupController."
    note for UserExpenseBalanceSheet "Positive net means the counterparty owes me. Negative net means I owe them. Zero entries are removed. Mutated only by LedgerService under the owner's lock. Sum of nets equals totalPaymentMade minus totalYourExpense plus totalSettledOut minus totalSettledIn."
    note for Bootstrap "Composition root. The only place that constructs concrete classes and wires them, including the in-memory repository implementations. Distinct from the Splitwise facade, which is just a client of the services."
    note for ExpenseService "Flow. Validate the request shape. Resolve shares through the strategy. Build an immutable Expense. Ask LedgerService to apply it. Save it. Depends on the SplitStrategy interface only, never a concrete strategy."
    note for LedgerService "Acquires per-user locks in sorted userId order, then posts all deltas of one expense as a unit. Totals owed and owing are derived on read."
    note for GroupController "Owns the membership policy. Checks that payer and participants are members before delegating, and blocks removal of a member who still has a balance in that group."
    note for ExpenseRepository "Single source of truth for all expenses, group or not. Group expenses are found by findByGroupId."
    note "Money and SplitType are value types shown inline as attribute types with no arrows. Money is a long count of paise."
```

### 5.2 WHY each structural decision

> [!info] Data is passive and immutable; behaviour lives in managers and services `Expense`, `Split`, `Settlement` and `User` are records with `final` fields. **Why:** an expense is a historical fact. If it were mutable, "reverse this expense" would have to trust that nobody changed it since it was applied. Immutability also removes a whole class of aliasing bugs when the same `Split` list is read by the ledger and the repository.

> [!info] Why ids, not `User` references, inside `Split`, `Expense` and `Group` A reference lets an immutable record observe a _mutable_ user (renamed, removed). An id is a value: copying, serialising and persisting it is trivial, and it is exactly what a database row would store. It also makes membership checks O(1) with a `Set<String>` instead of a scan of `List<User>`.

> [!info] Why `Group` does not know about `ExpenseService` In v1 `Group.createExpense()` pushed behaviour into an entity and made a data object depend on an orchestrator, an **upward dependency**. In v2 the arrows only point from orchestrators to data. The group-expense entry point is `GroupController.createExpenseInGroup`, which owns the _membership policy_, then delegates to the same `ExpenseService` that standalone expenses use, so there is **one creation path**.

> [!info] Why `ExpenseRepository`: standalone expenses need a home In v1 a non-group expense was created and then referenced by nothing, which makes edit, delete and reversal impossible. The repository owns **every** expense. Under the Manager/Repository heuristic this collection is justified: it has multiple callers (group and non-group paths, delete, audit) and its membership changes independently of any `Expense`.

> [!info] Why the ledger is a repository-held sheet, not a field on `User` Identity and money state have different lifecycles and different concurrency needs. `User` stays an immutable identity record; the sheet is keyed by `userId` in `BalanceSheetRepository`, and `LedgerService` is the only writer.

> [!info] Why "Controller" is now split into manager vs service A **manager** owns a shared collection (`UserController`, `GroupController`). A **service** is a stateless coordinator (`ExpenseService`, `LedgerService`). Using one word for both hides which classes carry state, and therefore which ones need synchronisation.

> [!info] Why `Bootstrap` is a separate box from `Splitwise` The facade is a _client_ of the services. The code that **constructs concrete types** (strategies, in-memory repositories) and injects dependencies is a different role: the composition root. Keeping them separate means `Splitwise` and every service depend only on abstractions, and swapping `InMemoryExpenseRepository` for a database one touches only `Bootstrap`.

---

## 6. Split resolution: Registry + Strategy

### 6.1 Flow

1. `ExpenseService.createExpense(expenseRequest)` validates the **request shape** (positive total, non-empty inputs, no duplicate users, all users exist).
2. It asks the injected `SplitStrategyRegistry` for the `SplitStrategy` of `expenseRequest.splitType()`.
3. `strategy.resolve(totalAmount, splitInputs)` returns the **resolved `List<Split>`**, with Σ shares == total guaranteed or an exception thrown.
4. Only then is the immutable `Expense` built, applied to the ledger, and saved.

### 6.2 Rules per type

|Type|`SplitInput.value` means|Resolution rule|Rejects when|
|---|---|---|---|
|**Equal**|ignored|`total / n` in paise; the first `total % n` participants (input order) get **+1 paisa**|no participants|
|**Unequal**|exact rupee amount (max 2 decimals)|use as given|Σ amounts ≠ total|
|**Percentage**|percent|`floor(total × pct / 100)` per user in paise; leftover paise (always `< n`) go **one each to the first participants**|Σ percent ≠ 100|

> [!note] The transcript says "200%" in one place; that is an ASR slip for **100%**.

> [!info] WHY resolve instead of validate A validator that compares floating-point sums needs an epsilon, cannot decide _who absorbs a leftover paisa_, and lets the client define the numbers. A resolver makes the server the only author of amounts, so the sum invariant holds **by construction** for Equal and Percentage and is a single exact check for Unequal. It also makes `PercentageSplitStrategy` a genuinely different class instead of a copy of Unequal.

> [!info] WHY an injected registry rather than a static factory with a switch A static `SplitFactory.getSplitObject(type)` is hard to test (global state) and is not truly open for extension, because adding a type means editing the enum **and** the switch. With a registry built from `List<SplitStrategy>` (each strategy reports its `type()`), adding "Shares" means: one enum constant, one new class, one line in `Bootstrap`. The strategies are stateless **singletons**, so nothing is allocated per request.

> [!tip] Connection to prior notes Same shape as `AssignmentStrategy` in [[Elevator System]]: a named strategy interface with concrete implementations. Selection by **request data** (the split type) goes through a registry; selection by **configuration** would be a plain injected strategy. Compare [[Factory Method Pattern]]: here the registry is a _lookup_, not a creator, because creation moved to the composition root.

---

## 7. Ledger: the algorithm

### 7.1 Data model

```
UserExpenseBalanceSheet (one per user, held by BalanceSheetRepository)
 ├─ totalYourExpense   // my own share of everything I took part in
 ├─ totalPaymentMade   // cash I actually paid out for expenses
 ├─ totalSettledOut    // settlements I paid
 ├─ totalSettledIn     // settlements I received
 └─ nets : Map<BalanceKey(groupId?, counterpartyId), Money>
        positive = counterparty owes me, negative = I owe them, zero = removed

Derived on read (never stored):
   per counterparty c = Σ nets over all scopes for c
   totalYouGetBack = Σ positive c      totalYouOwe = Σ |negative c|
```

> [!info] WHY signed net per key (replaces the video's `Balance`) If A owes B ₹100 on one expense and B owes A ₹40 on another, the UI needs **one** figure (₹60), not two sides. A signed net makes that automatic, makes settle-up a plain adjustment, and makes Simplify Debts trivial (§11). Storing separate get-back and owe sides created a state the domain does not need.

> [!info] WHY `BalanceKey(groupId, counterpartyId)` The real app shows "in _this group_ you owe X". Keying by `(groupId or null, counterparty)` gives group-scoped balances for free, the global per-friend view is just a sum over scopes, and the group-leave rule ("settle up first") becomes "does this user have any key in this group".

> [!info] WHY totals are derived on read The video kept denormalised totals that had to be updated in lock-step with the per-friend map; a half-applied update left them inconsistent. Deriving `getBack` and `owe` from `nets` removes that failure mode. Only `totalYourExpense` and `totalPaymentMade` are stored, because they are **not** derivable from nets.

### 7.2 Who calls it?

`ExpenseService` calls `ledger.apply(expense)` after resolving shares. `LedgerService` is the only writer of sheets and the only owner of the locks, so concurrency policy lives in one place.

### 7.3 Pseudocode

```
post(expense, sign):            // sign = +1 to apply, -1 to reverse
    involved = sorted set of {payer} ∪ {every split.userId}
    lock each user in `involved` in sorted order
        payerSheet.totalPaymentMade += sign * expense.amount
        for each split (debtor, share):
            debtorSheet.totalYourExpense += sign * share
            if debtor == payer: continue                     // paying for yourself creates no debt
            payerSheet.nets[(group, debtor)]  += sign * share
            debtorSheet.nets[(group, payer)]  -= sign * share      // mirrored entry
    unlock in reverse order

applySettlement(from, to, amount, group):
    lock both users in sorted order
        fromSheet.nets[(group, to)]   += amount ; fromSheet.totalSettledOut += amount
        toSheet.nets[(group, from)]   -= amount ; toSheet.totalSettledIn   += amount
```

### 7.4 Worked example A (from the video)

**₹500 paid by User1, equal split between User1 and User2 (₹250 each).**

||totalYourExpense|totalPaymentMade|nets|derived get back|derived owe|
|---|---|---|---|---|---|
|**User1 (payer)**|250|**500**|`(null, U2): +250`|**250**|0|
|**User2**|250|0|`(null, U1): −250`|0|**250**|

### 7.5 More worked examples

**B. ₹400 lunch, paid by A, equal across A, B, C, D (₹100 each).**

||expense|payment|nets|get back|owe|
|---|---|---|---|---|---|
|A|100|400|`B:+100, C:+100, D:+100`|300|0|
|B|100|0|`A:−100`|0|100|
|C|100|0|`A:−100`|0|100|
|D|100|0|`A:−100`|0|100|

**C. Netting (the case the video's two-sided `Balance` mishandled).** A pays ₹200 split equally with B, so `A→B: +100`. Later B pays ₹80 split equally with A, so A owes B 40. Net: **A: `B: +60`, B: `A: −60`**. One line in the UI: "B owes you ₹60".

**D. Remainder.** ₹100 equal across 3 → **33.34, 33.33, 33.33** (first participant gets the extra paisa). Σ = ₹100.00 exactly.

**E. Percentage.** ₹400 at 50 / 25 / 25 → **200 / 100 / 100**.

### 7.6 Self-check invariants (use as tests)

> [!success] Invariants that must always hold
> 
> 1. **Per user:** `Σ nets == totalPaymentMade − totalYourExpense + totalSettledOut − totalSettledIn` (A in example B: 300 = 400 − 100 ✔; B: −100 = 0 − 100 ✔)
> 2. **Per pair (mirror):** `nets[u1][(g, u2)] == − nets[u2][(g, u1)]`. This is stronger than global zero-sum and pinpoints which side was half-applied.
> 3. **Global:** Σ over all users of Σ nets == **0**.
> 4. **Per expense:** Σ split amounts == expense amount, exactly.
> 5. **Reversibility:** `apply(expense)` followed by `reverse(expense)` returns every sheet to its previous state.

### 7.7 Sequence diagram

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant S as Splitwise
    participant GC as GroupController
    participant ES as ExpenseService
    participant UC as UserController
    participant SR as SplitStrategyRegistry
    participant SS as SplitStrategy
    participant LS as LedgerService
    participant BR as BalanceSheetRepository
    participant ER as ExpenseRepository

    C->>S: createExpense(expenseRequest)
    alt request has a group id
        S->>GC: createExpenseInGroup(expenseRequest)
        GC->>GC: check payer and participants are members
        GC->>ES: createExpense(expenseRequest)
    else no group id
        S->>ES: createExpense(expenseRequest)
    end
    ES->>UC: getUser for payer and each participant
    ES->>ES: validate request shape
    ES->>SR: get(splitType)
    SR-->>ES: SplitStrategy
    ES->>SS: resolve(totalAmount, splitInputs)
    SS-->>ES: resolved List of Split
    ES->>ES: build immutable Expense with generated id
    ES->>LS: apply(expense)
    LS->>LS: lock involved users in sorted id order
    LS->>BR: getOrCreate sheets
    LS->>LS: post payer and debtor deltas then unlock
    ES->>ER: save(expense)
    ES-->>S: Expense
    S-->>C: Expense
```

---

## 8. Java implementation (v2, condensed)

### 8.1 Value types and DTOs

```java
public enum SplitType { EQUAL, UNEQUAL, PERCENTAGE }

public record Money(long paise) {
    public static final Money ZERO = new Money(0);

    /** Throws ArithmeticException when more than 2 decimal places are supplied. */
    public static Money ofRupees(BigDecimal rupees) {
        return new Money(rupees.setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact());
    }
    public Money plus(Money other)  { return new Money(Math.addExact(paise, other.paise)); }
    public Money minus(Money other) { return new Money(Math.subtractExact(paise, other.paise)); }
    public Money negate()       { return new Money(-paise); }
    public Money times(int k)   { return new Money(Math.multiplyExact(paise, k)); }
    public boolean isPositive() { return paise > 0; }
    public boolean isNegative() { return paise < 0; }
    public boolean isZero()     { return paise == 0; }
}

public record User(String userId, String userName) {}
public record Split(String userId, Money amount) {}
public record SplitInput(String userId, BigDecimal value) {}           // meaning depends on SplitType
public record Settlement(String fromUserId, String toUserId, Money amount, String groupId) {}
public record BalanceKey(String groupId, String counterpartyId) {}     // groupId null = non-group scope

public record Expense(String expenseId, String description, Money amount, String paidByUserId,
                      SplitType splitType, List<Split> splits, String groupId) {
    public Expense { splits = List.copyOf(splits); }                   // defensive copy, truly immutable
    public Optional<String> group() { return Optional.ofNullable(groupId); }
}

public record CreateExpenseRequest(String description, Money total, String paidByUserId,
                                   SplitType splitType, List<SplitInput> inputs, String groupId) {}

public record BalanceSheetView(Money totalYourExpense, Money totalPaymentMade,
                               Money totalYouGetBack, Money totalYouOwe,
                               Map<BalanceKey, Money> lines) {}
```

### 8.2 Strategies and registry

```java
public interface SplitStrategy {
    SplitType type();
    List<Split> resolve(Money totalAmount, List<SplitInput> splitInputs);
}

public class EqualSplitStrategy implements SplitStrategy {
    @Override public SplitType type() { return SplitType.EQUAL; }

    @Override
    public List<Split> resolve(Money totalAmount, List<SplitInput> splitInputs) {
        int n = splitInputs.size();
        long base = totalAmount.paise() / n;
        long remainder = totalAmount.paise() % n;                    // 0 <= remainder < n
        List<Split> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            long share = base + (i < remainder ? 1 : 0);       // deterministic: first participants absorb
            out.add(new Split(splitInputs.get(i).userId(), new Money(share)));
        }
        return out;
    }
}

public class UnequalSplitStrategy implements SplitStrategy {
    @Override public SplitType type() { return SplitType.UNEQUAL; }

    @Override
    public List<Split> resolve(Money totalAmount, List<SplitInput> splitInputs) {
        List<Split> out = splitInputs.stream()
            .map(in -> new Split(in.userId(), Money.ofRupees(Objects.requireNonNull(in.value()))))
            .toList();
        Money sum = out.stream().map(Split::amount).reduce(Money.ZERO, Money::plus);
        if (!sum.equals(totalAmount))
            throw new IllegalArgumentException("Shares must add up to the total");
        return out;
    }
}

public class PercentageSplitStrategy implements SplitStrategy {
    @Override public SplitType type() { return SplitType.PERCENTAGE; }

    @Override
    public List<Split> resolve(Money totalAmount, List<SplitInput> splitInputs) {
        BigDecimal pctSum = splitInputs.stream().map(SplitInput::value).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (pctSum.compareTo(BigDecimal.valueOf(100)) != 0)
            throw new IllegalArgumentException("Percentages must add up to 100");

        int n = splitInputs.size();
        long[] shares = new long[n];
        long allocated = 0;
        for (int i = 0; i < n; i++) {
            shares[i] = BigDecimal.valueOf(totalAmount.paise())
                .multiply(splitInputs.get(i).value())
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN)
                .longValueExact();
            allocated += shares[i];
        }
        long leftover = totalAmount.paise() - allocated;             // 0 <= leftover < n
        for (int i = 0; i < leftover; i++) shares[i]++;

        List<Split> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(new Split(splitInputs.get(i).userId(), new Money(shares[i])));
        return out;
    }
}

public class SplitStrategyRegistry {
    private final Map<SplitType, SplitStrategy> strategies = new EnumMap<>(SplitType.class);

    public SplitStrategyRegistry(List<SplitStrategy> all) {
        for (SplitStrategy s : all) strategies.put(s.type(), s);
    }
    public SplitStrategy get(SplitType splitType) {
        SplitStrategy s = strategies.get(splitType);
        if (s == null) throw new IllegalArgumentException("Unsupported split type: " + splitType);
        return s;
    }
}
```

### 8.3 Ledger

```java
public class UserExpenseBalanceSheet {
    private final Map<BalanceKey, Money> nets = new HashMap<>();
    private Money totalYourExpense = Money.ZERO;
    private Money totalPaymentMade = Money.ZERO;
    private Money totalSettledOut  = Money.ZERO;
    private Money totalSettledIn   = Money.ZERO;

    // package-private: only LedgerService (same package) mutates, always under this user's lock
    void adjust(BalanceKey key, Money delta) {
        Money updated = nets.getOrDefault(key, Money.ZERO).plus(delta);
        if (updated.isZero()) nets.remove(key); else nets.put(key, updated);
    }
    void addExpense(Money m)    { totalYourExpense = totalYourExpense.plus(m); }
    void addPayment(Money m)    { totalPaymentMade = totalPaymentMade.plus(m); }
    void addSettledOut(Money m) { totalSettledOut  = totalSettledOut.plus(m); }
    void addSettledIn(Money m)  { totalSettledIn   = totalSettledIn.plus(m); }

    Map<BalanceKey, Money> netsSnapshot() { return Map.copyOf(nets); }
    Money totalYourExpense() { return totalYourExpense; }
    Money totalPaymentMade() { return totalPaymentMade; }
}

public class LedgerService {
    private final BalanceSheetRepository sheets;
    private final ConcurrentMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    public LedgerService(BalanceSheetRepository sheets) { this.sheets = sheets; }

    public void apply(Expense expense)   { post(expense, 1); }
    public void reverse(Expense expense) { post(expense, -1); }

    private void post(Expense expense, int sign) {
        SortedSet<String> involved = new TreeSet<>();          // sorted => one global lock order => no deadlock
        involved.add(expense.paidByUserId());
        expense.splits().forEach(s -> involved.add(s.userId()));

        locked(involved, () -> {
            UserExpenseBalanceSheet payer = sheets.getOrCreate(expense.paidByUserId());
            payer.addPayment(expense.amount().times(sign));

            for (Split s : expense.splits()) {
                Money share = s.amount().times(sign);
                UserExpenseBalanceSheet debtor = sheets.getOrCreate(s.userId());
                debtor.addExpense(share);
                if (s.userId().equals(expense.paidByUserId())) continue;   // paying for yourself creates no debt

                payer.adjust(new BalanceKey(expense.groupId(), s.userId()), share);
                debtor.adjust(new BalanceKey(expense.groupId(), expense.paidByUserId()), share.negate());
            }
        });
    }

    public void applySettlement(Settlement settlement) {
        if (!settlement.amount().isPositive() || settlement.fromUserId().equals(settlement.toUserId()))
            throw new IllegalArgumentException("Invalid settlement");
        SortedSet<String> involved = new TreeSet<>(List.of(settlement.fromUserId(), settlement.toUserId()));
        locked(involved, () -> {
            UserExpenseBalanceSheet from = sheets.getOrCreate(settlement.fromUserId());
            UserExpenseBalanceSheet to   = sheets.getOrCreate(settlement.toUserId());
            from.adjust(new BalanceKey(settlement.groupId(), settlement.toUserId()), settlement.amount());
            from.addSettledOut(settlement.amount());
            to.adjust(new BalanceKey(settlement.groupId(), settlement.fromUserId()), settlement.amount().negate());
            to.addSettledIn(settlement.amount());
        });
    }

    public boolean hasOutstandingBalance(String userId, String groupId) {
        return locked(new TreeSet<>(List.of(userId)), () ->
            sheets.getOrCreate(userId).netsSnapshot().keySet().stream()
                  .anyMatch(k -> Objects.equals(k.groupId(), groupId)));       // zero nets are removed
    }

    public BalanceSheetView view(String userId) {
        return locked(new TreeSet<>(List.of(userId)), () -> {
            UserExpenseBalanceSheet sheet = sheets.getOrCreate(userId);
            Map<BalanceKey, Money> nets = sheet.netsSnapshot();

            Map<String, Money> perFriend = new HashMap<>();
            nets.forEach((k, v) -> perFriend.merge(k.counterpartyId(), v, Money::plus));

            Money getBack = Money.ZERO, owe = Money.ZERO;
            for (Money m : perFriend.values()) {
                if (m.isPositive()) getBack = getBack.plus(m);
                else if (m.isNegative()) owe = owe.plus(m.negate());
            }
            return new BalanceSheetView(sheet.totalYourExpense(), sheet.totalPaymentMade(), getBack, owe, nets);
        });
    }

    private <T> T locked(SortedSet<String> sortedIds, Supplier<T> action) {
        List<ReentrantLock> held = new ArrayList<>();
        try {
            for (String id : sortedIds) {
                ReentrantLock l = locks.computeIfAbsent(id, k -> new ReentrantLock());
                l.lock();
                held.add(l);
            }
            return action.get();
        } finally {
            for (int i = held.size() - 1; i >= 0; i--) held.get(i).unlock();
        }
    }
    private void locked(SortedSet<String> sortedIds, Runnable action) {
        locked(sortedIds, () -> { action.run(); return null; });
    }
}
```

### 8.4 Services, managers, facade, composition root

```java
public class ExpenseService {
    private final UserController users;
    private final SplitStrategyRegistry strategies;
    private final ExpenseRepository expenses;
    private final LedgerService ledger;

    public ExpenseService(UserController users, SplitStrategyRegistry strategies,
                          ExpenseRepository expenses, LedgerService ledger) {
        this.users = users; this.strategies = strategies; this.expenses = expenses; this.ledger = ledger;
    }

    public Expense createExpense(CreateExpenseRequest expenseRequest) {
        validate(expenseRequest);                                                   // fail fast, before any mutation
        SplitStrategy strategy = strategies.get(expenseRequest.splitType());
        List<Split> splits = strategy.resolve(expenseRequest.total(), expenseRequest.inputs()); // server is the source of truth

        Expense expense = new Expense(UUID.randomUUID().toString(), expenseRequest.description(), expenseRequest.total(),
                                      expenseRequest.paidByUserId(), expenseRequest.splitType(), splits, expenseRequest.groupId());
        ledger.apply(expense);        // in production: ledger post + save in ONE transaction (see R1)
        expenses.save(expense);
        return expense;
    }

    public void deleteExpense(String expenseId) {
        Expense e = expenses.findById(expenseId)
            .orElseThrow(() -> new NoSuchElementException("Unknown expense " + expenseId));
        ledger.reverse(e);
        expenses.delete(expenseId);
    }

    private void validate(CreateExpenseRequest expenseRequest) {
        if (!expenseRequest.total().isPositive()) throw new IllegalArgumentException("Total must be positive");
        if (expenseRequest.inputs().isEmpty())    throw new IllegalArgumentException("At least one participant required");
        requireUser(expenseRequest.paidByUserId());
        Set<String> seen = new HashSet<>();
        for (SplitInput in : expenseRequest.inputs()) {
            if (!seen.add(in.userId())) throw new IllegalArgumentException("Duplicate participant " + in.userId());
            requireUser(in.userId());
        }
    }
    private void requireUser(String userId) {
        users.getUser(userId).orElseThrow(() -> new NoSuchElementException("Unknown user " + userId));
    }
}
```

```java
public class GroupController {                                   // manager: owns the groups collection
    private final Map<String, Group> groups = new ConcurrentHashMap<>();
    private final UserController users;
    private final ExpenseService expenseService;
    private final LedgerService ledger;
    // constructor omitted

    public Optional<Group> getGroup(String groupId) { return Optional.ofNullable(groups.get(groupId)); }

    public void removeMember(String groupId, String userId) {
        Group g = getGroup(groupId).orElseThrow();
        if (ledger.hasOutstandingBalance(userId, groupId))
            throw new IllegalStateException("Settle up before leaving the group");   // see R5 for the race
        g.removeMember(userId);
    }

    public Expense createExpenseInGroup(CreateExpenseRequest expenseRequest) {
        Group g = getGroup(expenseRequest.groupId()).orElseThrow();
        boolean ok = g.hasMember(expenseRequest.paidByUserId())
                  && expenseRequest.inputs().stream().allMatch(i -> g.hasMember(i.userId()));
        if (!ok) throw new IllegalArgumentException("Payer and all participants must be group members");
        return expenseService.createExpense(expenseRequest);
    }
}

public class Splitwise {                                          // facade: pure delegation
    private final UserController users;
    private final GroupController groups;
    private final ExpenseService expenses;
    private final LedgerService ledger;
    // constructor omitted

    public Expense createExpense(CreateExpenseRequest expenseRequest) {
        return expenseRequest.groupId() == null ? expenses.createExpense(expenseRequest) : groups.createExpenseInGroup(expenseRequest);
    }
    public void deleteExpense(String expenseId)  { expenses.deleteExpense(expenseId); }
    public void settleUp(Settlement settlement)  { ledger.applySettlement(settlement); }
    public BalanceSheetView showBalanceSheet(String userId) { return ledger.view(userId); }
}

public final class Bootstrap {                                    // composition root: the ONLY place that uses `new` on concretes
    public static Splitwise build() {
        BalanceSheetRepository sheets   = new InMemoryBalanceSheetRepository();
        ExpenseRepository      expenses = new InMemoryExpenseRepository();
        SplitStrategyRegistry  registry = new SplitStrategyRegistry(List.of(
            new EqualSplitStrategy(), new UnequalSplitStrategy(), new PercentageSplitStrategy()));

        LedgerService     ledger         = new LedgerService(sheets);
        UserController    users          = new UserController();
        ExpenseService    expenseService = new ExpenseService(users, registry, expenses, ledger);
        GroupController   groups         = new GroupController(users, expenseService, ledger);
        return new Splitwise(users, groups, expenseService, ledger);
    }
}
```

> [!note] Not shown: `UserController` (a `Map<String, User>` with `createUser`, `removeUser`, `updateUser`, `Optional<User> getUser`), `Group` (a `Set<String>` built with `ConcurrentHashMap.newKeySet()`), and the in-memory repositories (maps behind the two interfaces).

---

## 9. Cross-references to established vault heuristics

> [!success] Heuristics applied here
> 
> - **Manager/Repository heuristic ([[Parking Lot]]):** `UserController` and `GroupController` are managers (shared collection, multiple callers, membership changes independently of any instance). `ExpenseRepository` is justified by the same test: every expense, group or not, needs one owner.
> - **Composition over inheritance / Strategy ([[Parking Lot]], [[Car Rental System]], [[Elevator System]]):** split rules are strategies behind `SplitStrategy`, not an expense subclass tree (split type × group/non-group × payer kind would explode).
> - **`AssignmentStrategy` precedent ([[Elevator System]]):** `SplitStrategy` is the same "named strategy interface plus concretes" move.
> - **`Optional` over null ([[Car Rental System]]):** `getUser`, `getGroup`, `findById` return `Optional<T>`. The one deliberate nullable is `groupId`, exposed through `Expense.group()` as `Optional<String>`.
> - **Abstract class vs interface:** `SplitStrategy` and the repositories hold **no per-instance state**, so interfaces are right. `Group` and `UserExpenseBalanceSheet` hold state, so they are classes. If strategies later share per-instance fields (say a rounding policy), move to an abstract class, because interface fields are implicitly `public static final`.
> - **Enum and value types in UML:** `SplitType` and `Money` appear as inline attribute types, with **no has-a arrows**.
> - **Named parameters in UML signatures:** every method in the class diagram lists parameter _names_ with their types (`resolve(Money totalAmount, List~SplitInput~ splitInputs)`), so a reader knows what each argument means without opening the code.
> - **Scalar constraints as `note for`:** positive amount, at least one split, Σ shares == amount, no duplicates and the sheet identity are Mermaid notes, not multiplicity arrows.
> - **Client arrows point to the interface:** `ExpenseService` depends on `SplitStrategy` and `SplitStrategyRegistry`, never on a concrete strategy. The **construction role** (`Bootstrap`) is a separate diagram box from the client (`Splitwise`), the correction first caught in the Proxy note.
> - **`@Override` discipline:** every implementing method in §8 carries `@Override`, so a signature mismatch is a compile error rather than a silently new method.
> - **`final` on a collection reference:** `locks` is `final` and a `ConcurrentMap`. `final` guarantees only the _reference_; the concurrent map type is what makes concurrent `computeIfAbsent` safe.
> - **`volatile` vs `synchronized`:** a `volatile Money` would give visibility but not atomicity of read-modify-write (`total = total.plus(x)`). The ledger needs **mutual exclusion**, so it uses `ReentrantLock`, which also gives the happens-before edge for visibility.
> - **Fail-fast ordering:** validate and resolve **before** mutating; a rejected request leaves no partial state (same instinct as [[Distributed Concurrency Control]]).

---

## 10. Critique

### 10.1 Status of the v1 findings

|#|v1 finding|Status in v2|
|---|---|---|
|C1|`double` for money|**Fixed.** `Money` is a long count of paise with `*Exact` arithmetic|
|C2|Equal-split remainder|**Fixed.** Deterministic rule: first participants absorb leftover paise|
|C3|Non-atomic, denormalised updates|**Mitigated.** Ordered per-user locks, totals derived, all deltas posted as a unit. Durability still open (R1)|
|C4|Two entries per pair, not a net|**Fixed.** Signed net per `BalanceKey`|
|C5|No settle-up / edit / delete|**Fixed for settle-up and delete.** Edit = `reverse(old)` then `apply(new)` under one lock set (see §12)|
|C6|Group vs global conflated|**Fixed.** `BalanceKey(groupId, counterpartyId)`|
|C7|Missing validations|**Mostly fixed.** Membership, duplicates, positive totals, user existence, settle-before-leave. User deletion with a balance still unguarded|
|C8|Single payer only|**Open.** Generalise `paidByUserId` to a payer-to-amount map; per-user delta becomes `paid − share`|
|C9|Direct controller-to-controller call|**Open (deliberately).** Introduce an `ExpenseCreated` event only when a second consumer appears ([[Observer Pattern]])|
|C10|Strategy allocated per call|**Fixed.** Stateless singletons in the registry|
|C11|Ids and `Group` doing double duty|**Fixed.** Services generate ids; `Group` holds no expense list|

### 10.2 Residual risks in v2

> [!danger] R1: ledger post and repository save are not atomic `ledger.apply` succeeds, then `expenses.save` throws: the balances reflect an expense that does not exist. In memory you can compensate with `ledger.reverse(expense)` in a `catch`. In production put both writes in **one database transaction**, or write an append-only ledger/outbox entry and derive sheets from it.

> [!danger] R2: no idempotency A client retry after a timeout double-posts the same expense. Add a client-supplied `requestId` to `CreateExpenseRequest` and make `createExpense` return the original result for a repeated id.

> [!warning] R3: lock map grows without bound One `ReentrantLock` per user id is never evicted. Use **striped locks** (hash the id into a fixed array of N locks, still acquiring in sorted stripe order) or evict idle entries.

> [!warning] R4: nets-only storage hides history Netting is right for display but cannot explain _why_ a balance is what it is. That is exactly why `ExpenseRepository` (and settlements) must be retained: they are the audit trail and the basis for reversal. Treat the sheet as a **cache derived from the ledger**.

> [!warning] R5: leave-group check-then-act race `hasOutstandingBalance` then `removeMember` is a TOCTOU window: an expense can be created between the two calls. Hold a per-group lock across both, or mark the member "leaving" and reject new expenses for them.

> [!info] R6: rounding bias "First participant absorbs the extra paisa" is deterministic but systematically favours one position. Alternatives: rotate by `expenseId` hash, let the payer absorb it, or use **largest-remainder** allocation for percentages. This is a product decision; state the rule in the API docs.

> [!info] R7: currency `Money` has no currency. Multi-currency needs `Money(long minor, Currency c)` and a rule that adjustments only combine equal currencies.

> [!info] R8: in-memory managers `UserController` and `GroupController` maps are fine for an interview. For production they become repositories behind interfaces, like the other two, wired in `Bootstrap`.

---

## 11. Extension: Simplify Debts (teased at the end of the video)

The author says Splitwise's CEO describes "simplify expenses" as a **graph problem** and promises a later video. It is not covered in the transcript; this is my outline.

- People are **nodes**, debts are **directed weighted edges** (debtor → creditor).
- With v2's data this is almost free: each user's **net per counterparty** is already stored. Collapse across scopes (or run it **within one group scope** to match the product's "simplify within group"), compute each person's overall net, and split into creditors (net > 0) and debtors (net < 0).
- **Greedy min-cash-flow:** repeatedly match the largest debtor with the largest creditor (two heaps), settle `min(|debt|, credit)`, push the remainder back. This reduces the number of transfers; finding the _absolute_ minimum is NP-hard in general, so greedy is the standard interview answer.
- Output is a list of suggested `Settlement`s that the user can accept, which feeds straight into `LedgerService.applySettlement`.

---

## 12. Likely interviewer follow-ups

|Question|Strong answer|
|---|---|
|Add a "Shares" split (2:1:1)?|New `SharesSplitStrategy`, one enum constant, one line in `Bootstrap`. Service, ledger and repositories untouched.|
|Who computes amounts for percentages?|The server's strategy. The client sends intent, so rounding and the Σ invariant live in one place.|
|Why is `Expense` immutable and what about edit?|It is a historical fact. Edit = `reverse(old)` then `apply(new)` under the same lock set, then replace the stored record.|
|Why does `Group` not create expenses itself?|Entities stay passive. `GroupController` owns the membership policy and delegates to the single `ExpenseService` creation path.|
|How is it thread-safe?|Per-user locks acquired in sorted `userId` order (no deadlock), all deltas of one expense posted under that lock set. Mention lost updates on `+=` without it.|
|What is the balance-sheet data structure?|Signed net `Money` per `BalanceKey(groupId, counterpartyId)`; get-back and owe are derived. Group view and global view are two projections of the same map.|
|How do you test it?|Property tests on the five invariants in §7.6, plus apply-then-reverse equals identity.|
|How do you scale it?|Shard by `userId`; keep the expense log as the source of truth and rebuild sheets from it; cache views per user.|
|Where would notifications go?|An `ExpenseCreated` event published after the transaction commits ([[Observer Pattern]]); the ledger could become one subscriber once there are two consumers.|

---

## 13. Quick revision checklist

- [ ] Start with **requirements → objects → UML → code**; gather the happy flow first.
- [ ] Name the **two data shapes**: input (`CreateExpenseRequest`: payer, total, type, intent) and output (`BalanceSheetView`).
- [ ] **Data immutable and id-based; managers own collections; services are stateless; the facade only delegates; `Bootstrap` constructs.**
- [ ] **Registry + Strategy** resolves shares on the server; Σ shares == total by construction.
- [ ] Ledger: **signed net per `BalanceKey`**, mirrored on both users, totals derived, ordered per-user locks.
- [ ] State the **invariants** (per user, per pair, global, per expense, reversibility).
- [ ] Volunteer the residual gaps: atomic post+save, idempotency, lock-map growth, leave-group race, multi-payer, currency.