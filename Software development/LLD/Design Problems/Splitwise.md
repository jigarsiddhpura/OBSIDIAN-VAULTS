

> [!tldr] One-minute summary
> 
> - **Problem:** users add friends, form groups, record expenses (inside a group or directly between friends), split them (**Equal / Unequal / Percentage**), and see a per-user **balance sheet** (who owes me, whom do I owe).
> - **Core insight of the video:** design backwards from two data shapes: (1) what the **client sends** when an expense is created (payer + per-user split amounts + split type) and (2) what the **balance sheet must show** (totals plus a per-friend drill-down). Everything else is plumbing between these two.
> - **Structure:** passive data objects (`User`, `Group`, `Expense`, `Split`, `Balance`) + **controllers** holding behaviour (`UserController`, `GroupController`, `ExpenseController`, `BalanceSheetController`) + a **`Splitwise` driver** that delegates.
> - **Patterns:** **Factory** picks the right split validator; each validator is a **Strategy** (`ExpenseSplit`). Adding a split type = one new class + one factory case.
> - **Balance sheet update is the heart:** on every expense, credit the payer's `totalPayment`, then for each split update the debtor's `totalExpense` / `totalOwe`, the payer's `totalGetBack`, and the **two mirrored per-friend `Balance` entries**.
> - **Teased, not covered:** "Simplify Debts" (graph problem, min cash flow).


## 1. How the author frames the interview (the 4-step recipe)

|Step|What you do|Output|
|---|---|---|
|1|**Requirement gathering**: define the happy flow, then list capabilities|Functional requirement list|
|2|**Object identification**: nouns from the flow|Candidate classes|
|3|**UML / class diagram**: relationships + responsibilities|Diagram|
|4|**Code**: bottom-up|Working Java|

---

## 2. Requirements

### 2.1 The happy flow (as narrated)

1. Install the app → I am a user.
2. **Add friends** (Friend 1, 2, 3 …).
3. **Create groups** (e.g. "College group", "Outing group") and add friends to a particular group.
4. **Add an expense**, and this can happen two ways:
    - **inside a group**, or
    - **directly** from the app (non-group, just between friends), not attached to any group.
5. While creating an expense you choose **how to split** it among the participants.
6. The app maintains a **balance sheet**: how much I owe each friend, how much each friend owes me.

### 2.2 Functional requirements

- Add / manage **users (friends)**.
- Create / manage **groups**; add and remove members of a group (remove from the _group_, not from Splitwise).
- Create **expenses** inside a group _or_ standalone.
- **Split types:** Equal, Unequal (exact amounts), Percentage.
    - Equal: ₹200 across 4 friends → ₹50 each.
    - Percentage: e.g. 10% / 20% / 5% / 5% …
    - Unequal appears in the validation discussion (a split like 300 + 200 + 200 = 700 must be rejected if the total isn't 700).
- Maintain a **balance sheet per user** (totals and per-friend drill-down).

### 2.3 Out of scope for this video (flag these in an interview)

Settle-up/payments, **Simplify Debts**, expense edit/delete, multiple payers, currencies, notifications, persistence/API layer.

> [!tip] Clarifying questions worth asking the interviewer
> 
> - Does the **client** send final amounts, or can it send **percentages** and the server computes amounts? (This decides where computation lives, see §6.)
> - Can **one** person pay, or multiple?
> - Are balances tracked **per group** or **globally** between two friends? (The video's design is global, see critique C6.)
> - Is simplify-debts in scope?

---

## 3. The two data shapes that drive the whole design

> [!important] This is the part the author stresses as "very, very important" Before drawing any UML, understand **what data comes in** and **what data must be shown**. The classes fall out of these.

### 3.1 Input shape: what the client sends on "Create Expense"

Example: _Lunch, ₹400, paid by me, split Equal across 4 people._

```
description : "Lunch"
amount      : 400
paidBy      : userA
splitType   : EQUAL
splits      : [ (userA, 100), (userB, 100), (userC, 100), (userD, 100) ]
```

Percentage case: the user enters e.g. 50% / 25% / 25% in the UI.

**Two ways to handle percentage**, both discussed:

1. **Client computes** the rupee amounts and sends only `(user, amount)` pairs. The server always receives amounts. _(This is what he implemented.)_
2. **Server computes**: client sends `(user, percentage)`, server derives amounts. Easy extension: add a `computeAmount` step inside the percentage split class.

> [!info] WHY choose client-computes for v1? The server's job collapses to **one uniform input shape** (`user → amount`) regardless of split type. The split type only changes _validation rules_, not _data shape_. That keeps `Expense`, `Split`, and `BalanceSheetController` completely split-type-agnostic. The cost: the server **must not trust** the client's arithmetic, which is exactly why validation exists (§5).

### 3.2 Output shape: what the balance sheet shows

For each user the home screen shows totals and a per-friend drill-down:

```
┌────────────────────────── My Balance Sheet (Luffy) ──────────────────────────┐
│  Total expense (my share)  : 250      Total payment I made : 500             │
│  Total I get back          : 250      Total I owe          :   0             │
├───────────────────────────────────────────────────────────────────────────────┤
│  Friend      │  I get back   │  I owe                                         │
│  Shubham     │     250       │    0                                           │
└───────────────────────────────────────────────────────────────────────────────┘
```

So every user needs: **4 totals + a map of friend → (getBack, owe)**.

---

## 4. Object identification

|Noun in the flow|Becomes|Kind|
|---|---|---|
|user / friend / member|`User`|data object|
|group|`Group`|data object (+ membership/expense collections)|
|expense|`Expense`|**data object**|
|"split between friends"|`Split` (user + amount)|data object|
|split rules (equal/unequal/percentage)|`ExpenseSplit` + concrete classes|**strategy**|
|"who creates the right rule?"|`SplitFactory`|**factory**|
|balance sheet|`UserExpenseBalanceSheet`, `Balance`|data objects|
|CRUD on users / groups / expenses / balances|`UserController`, `GroupController`, `ExpenseController`, `BalanceSheetController`|**controllers**|
|the app itself|`Splitwise`|driver / facade|

---

## 5. Class diagram

```mermaid
classDiagram
    class Splitwise {
        -UserController userController
        -GroupController groupController
        -ExpenseController expenseController
        -BalanceSheetController balanceSheetController
        +addUser(User) void
        +createGroup(Group) void
        +createExpense() Expense
        +showBalanceSheet(User) void
    }

    class User {
        -String userId
        -String userName
        -UserExpenseBalanceSheet balanceSheet
    }

    class UserController {
        -List~User~ users
        +addUser(User) void
        +removeUser(String) void
        +updateUser(User) void
        +getUser(String) Optional~User~
    }

    class Group {
        -String groupId
        -String name
        -List~User~ members
        -List~Expense~ expenses
        -ExpenseController expenseController
        +addMember(User) void
        +removeMember(User) void
        +createExpense() Expense
    }

    class GroupController {
        -List~Group~ groups
        +createGroup(Group) void
        +getGroup(String) Optional~Group~
    }

    class Expense {
        -String expenseId
        -String description
        -double amount
        -User paidBy
        -SplitType splitType
        -List~Split~ splits
    }

    class Split {
        -User user
        -double amount
    }

    class ExpenseSplit {
        <<interface>>
        +validateSplitRequest(List~Split~, double) void
    }

    class EqualExpenseSplit
    class UnequalExpenseSplit
    class PercentageExpenseSplit

    class SplitFactory {
        +getSplitObject(SplitType) ExpenseSplit
    }

    class ExpenseController {
        -BalanceSheetController balanceSheetController
        +createExpense() Expense
    }

    class BalanceSheetController {
        +updateUserExpenseBalanceSheet(User, List~Split~, double) void
        +showBalanceSheet(User) void
    }

    class UserExpenseBalanceSheet {
        -Map~String,Balance~ friendsBalance
        -double totalYourExpense
        -double totalPaymentMade
        -double totalYouGetBack
        -double totalYouOwe
    }

    class Balance {
        -double amountGetBack
        -double amountOwe
    }

    Splitwise *-- UserController
    Splitwise *-- GroupController
    Splitwise *-- ExpenseController
    Splitwise *-- BalanceSheetController

    UserController o-- User
    GroupController o-- Group
    Group o-- User : members
    Group o-- Expense
    Group --> ExpenseController

    Expense --> User : paidBy
    Expense *-- Split
    Split --> User
    User *-- UserExpenseBalanceSheet
    UserExpenseBalanceSheet *-- Balance : per friend

    ExpenseController ..> SplitFactory
    ExpenseController ..> ExpenseSplit
    ExpenseController --> BalanceSheetController
    SplitFactory ..> ExpenseSplit
    EqualExpenseSplit ..|> ExpenseSplit
    UnequalExpenseSplit ..|> ExpenseSplit
    PercentageExpenseSplit ..|> ExpenseSplit

    note for Expense "splitType is a SplitType enum shown inline as an attribute. EQUAL, UNEQUAL, PERCENTAGE"
    note for Split "v1: client computes amount. Percentage can be added as an extension field"
    note for ExpenseController "Depends only on the ExpenseSplit interface. Only SplitFactory knows the concrete classes"
```

### 5.1 WHY each structural decision

> [!info] Expense is a _demo/data_ object, not a service (the author's phrasing was "demo object") `Expense` holds information only (id, description, amount, payer, type, splits). **All control flow lives in `ExpenseController`.** **Why:** if `Expense` created/updated itself, it would need to know about validators and balance sheets and would become a god-object. With a controller, "update expense" tomorrow is just a new controller method; the data class never changes. This is the same separation as the manager/repository split from [[Parking Lot]].

> [!info] Why `Splitwise` owns _controllers_, not raw lists `Splitwise` could hold `List<User>` and `List<Group>` directly, but then every CRUD rule (duplicate checks, removal rules) leaks into the driver. By delegating to `UserController` / `GroupController`, **any change in user/group logic is absorbed there** and `Splitwise` stays a thin facade ("I'll just call you; any change in logic, you take care of it").

> [!info] Why does `Group` own an `ExpenseController`? The requirement says expenses can be created **from inside a group**. `Group.createExpense()` delegates to the controller (so validation + balance updates are not duplicated) and then records the expense in its own `expenses` list. A standalone expense uses the same controller straight from `Splitwise`, so there is **one creation path** for both cases.

> [!info] Why `User` holds its own `UserExpenseBalanceSheet` Every user needs a personal ledger (what _I_ owe / get back from each friend). Putting it on the user makes "show my balance sheet" an O(1) lookup, and makes the update algorithm symmetrical: update the payer's sheet, update each debtor's sheet.

---

## 6. Split validation: Factory + Strategy

### 6.1 Flow

1. `ExpenseController.createExpense(...)` asks `SplitFactory` for an `ExpenseSplit` by `SplitType`.
2. It calls `validateSplitRequest(splits, totalAmount)` on that object.
3. Only if valid does it create the `Expense` and update balances.

### 6.2 Validation rules per type

|Type|Rule (v1: client sends amounts)|If you add server-side %|
|---|---|---|
|**Equal**|every split amount is equal **and** Σ amounts == total|compute `total / n` yourself|
|**Unequal**|Σ amounts == total (e.g. 300+200+200 = 700 ≠ declared total → reject)|same|
|**Percentage**|Σ amounts == total (client already converted)|validate Σ % == **100**, then `computeAmount` fills each `Split.amount`|


> [!info] WHY a validator per type instead of `if (type == EQUAL) ...`? That is the textbook [[Strategy Pattern]] motivation. Each split type is a **rule with its own validation (and later its own computation)**. An `if/else` chain in the controller would change every time a split type is added (Open/Closed violation). With the factory, adding "Shares" split = new class + one `case`. The author's extensibility pitch: if later the client sends only percentages, you add a `computeAmount` method in the percentage class and fill the amounts there, **without touching the controller or balance sheet**.

> [!tip] Connection to prior notes Same shape as the `AssignmentStrategy` in [[Elevator System]]: a named strategy interface + concrete implementations chosen by a selector. Here the selector is a **factory keyed by an enum** (cf. [[Factory Method Pattern]]) rather than an injected strategy, because the _input data_ (the split type) decides the algorithm per request, not a configuration-time choice.

---

## 7. Balance sheet: the algorithm
c
### 7.1 Data model

```
UserExpenseBalanceSheet
 ├─ totalYourExpense   // my own share of everything I participated in
 ├─ totalPaymentMade   // cash I actually paid out
 ├─ totalYouGetBack    // others owe me this much, in total
 ├─ totalYouOwe        // I owe others this much, in total
 └─ friendsBalance : Map<friendUserId, Balance>
                         └─ Balance { amountGetBack, amountOwe }
```

> [!info] WHY both a total and a per-friend map? The totals answer the home-screen question instantly (no iteration). The map supports the **drill-down** ("which friend, which direction"). The totals are **denormalised aggregates** of the map; you accept redundancy to make reads O(1), at the price of keeping them in sync on every write (see C3 in the critique).

### 7.2 Who calls it?

After `ExpenseController` validates and creates the expense, it calls `BalanceSheetController.updateUserExpenseBalanceSheet(paidBy, splits, totalAmount)`.

> [!info] WHY a separate `BalanceSheetController`? "Expense created ⇒ balances change" is **business logic** with its own rules. Isolating it means `ExpenseController` just orchestrates, and the author notes you could write _different_ balance logic by swapping/changing this controller only.

### 7.3 Pseudocode (what the author walks through)

```
update(paidBy, splits, totalAmount):
    payerSheet = paidBy.balanceSheet
    payerSheet.totalPaymentMade += totalAmount

    for each split (debtor, share):
        debtorSheet = debtor.balanceSheet
        debtorSheet.totalYourExpense += share        // everyone's own share, payer included

        if debtor == paidBy: continue                 // paying yourself creates no debt

        payerSheet.totalYouGetBack += share
        payerSheet.friendsBalance[debtor].amountGetBack += share

        debtorSheet.totalYouOwe += share
        debtorSheet.friendsBalance[paidBy].amountOwe += share   // mirrored entry
```

### 7.4 Worked example A (straight from the video)

**₹500, paid by User1, equal split between User1 and User2 (250 each).**

||totalYourExpense|totalPaymentMade|totalYouGetBack|totalYouOwe|
|---|---|---|---|---|
|**User1 (payer)**|250|**500**|**250**|0|
|**User2**|250|0|0|**250**|

Per-friend: `User1.balance[User2] = {getBack: 250}`, `User2.balance[User1] = {owe: 250}`.

### 7.5 Worked example B (my extension)

**₹400 lunch, paid by A, equal across A, B, C, D (100 each).**

||expense|payment|getBack|owe|
|---|---|---|---|---|
|A|100|400|300|0|
|B|100|0|0|100|
|C|100|0|0|100|
|D|100|0|0|100|

### 7.6 Self-check invariants (use these in tests)

> [!success] Two invariants that must always hold (before any settle-up exists)
> 
> 1. **Per user:** `totalPaymentMade − totalYourExpense == totalYouGetBack − totalYouOwe` (A in example B: 400 − 100 = 300 = 300 − 0 ✔; B: 0 − 100 = −100 = 0 − 100 ✔)
> 2. **Globally:** Σ over all users of `(totalYouGetBack − totalYouOwe)` == **0** (money is conserved; every credit has a mirrored debit). These two catch most half-applied-update bugs.

### 7.7 Sequence diagram

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant S as Splitwise
    participant G as Group
    participant EC as ExpenseController
    participant SF as SplitFactory
    participant ES as ExpenseSplit
    participant BC as BalanceSheetController
    participant BS as UserExpenseBalanceSheet

    C->>S: createExpense (inside group or standalone)
    alt inside a group
        S->>G: createExpense(details)
        G->>EC: createExpense(details)
    else standalone
        S->>EC: createExpense(details)
    end
    EC->>SF: getSplitObject(splitType)
    SF-->>EC: ExpenseSplit
    EC->>ES: validateSplitRequest(splits, total)
    ES-->>EC: ok or throws
    EC->>EC: build Expense
    EC->>BC: updateUserExpenseBalanceSheet(paidBy, splits, total)
    BC->>BS: update payer totals and per-friend balance
    BC->>BS: update each debtor totals and mirrored balance
    EC-->>G: Expense
    G->>G: add to expenses list
```

---

## 8. Java implementation (condensed, v1 faithful to the video's design)

```java
public enum SplitType { EQUAL, UNEQUAL, PERCENTAGE }

public class Split {
    private final User user;
    private final double amount;           // v1: computed by the client
    public Split(User user, double amount) { this.user = user; this.amount = amount; }
    public User getUser()     { return user; }
    public double getAmount() { return amount; }
}

public class Expense {
    private final String expenseId;
    private final String description;
    private final double amount;
    private final User paidBy;
    private final SplitType splitType;
    private final List<Split> splits;
    // constructor + getters only, a pure data object
}
```

```java
public interface ExpenseSplit {
    void validateSplitRequest(List<Split> splits, double totalAmount);
}

public class EqualExpenseSplit implements ExpenseSplit {
    @Override
    public void validateSplitRequest(List<Split> splits, double totalAmount) {
        double first = splits.get(0).getAmount();
        double sum = 0;
        for (Split s : splits) {
            if (Math.abs(s.getAmount() - first) > 0.01)
                throw new IllegalArgumentException("Equal split requires identical shares");
            sum += s.getAmount();
        }
        if (Math.abs(sum - totalAmount) > 0.01)
            throw new IllegalArgumentException("Shares do not add up to the total");
    }
}

public class UnequalExpenseSplit implements ExpenseSplit {
    @Override
    public void validateSplitRequest(List<Split> splits, double totalAmount) {
        double sum = splits.stream().mapToDouble(Split::getAmount).sum();
        if (Math.abs(sum - totalAmount) > 0.01)
            throw new IllegalArgumentException("Shares do not add up to the total");
    }
}
// PercentageExpenseSplit: v1 identical to Unequal (client already converted).
// Server-side % extension: validate sum(percent) == 100, then computeAmount(...)

public class SplitFactory {
    public static ExpenseSplit getSplitObject(SplitType type) {
        return switch (type) {
            case EQUAL      -> new EqualExpenseSplit();
            case UNEQUAL    -> new UnequalExpenseSplit();
            case PERCENTAGE -> new PercentageExpenseSplit();
        };
    }
}
```

```java
public class ExpenseController {
    private final BalanceSheetController balanceSheetController;

    public ExpenseController(BalanceSheetController bsc) { this.balanceSheetController = bsc; }

    public Expense createExpense(String id, String description, double amount,
                                 User paidBy, List<Split> splits, SplitType type) {
        ExpenseSplit rule = SplitFactory.getSplitObject(type);
        rule.validateSplitRequest(splits, amount);                    // fail fast, before any mutation

        Expense expense = new Expense(id, description, amount, paidBy, type, splits);
        balanceSheetController.updateUserExpenseBalanceSheet(paidBy, splits, amount);
        return expense;
    }
}
```

```java
public class BalanceSheetController {
    public void updateUserExpenseBalanceSheet(User paidBy, List<Split> splits, double total) {
        UserExpenseBalanceSheet payer = paidBy.getBalanceSheet();
        payer.addTotalPayment(total);

        for (Split split : splits) {
            User debtor = split.getUser();
            double share = split.getAmount();
            UserExpenseBalanceSheet debtorSheet = debtor.getBalanceSheet();

            debtorSheet.addTotalExpense(share);
            if (debtor.getUserId().equals(paidBy.getUserId())) continue;

            payer.addTotalGetBack(share);
            payer.balanceWith(debtor.getUserId()).addGetBack(share);

            debtorSheet.addTotalOwe(share);
            debtorSheet.balanceWith(paidBy.getUserId()).addOwe(share);
        }
    }
}

public class UserExpenseBalanceSheet {
    private final Map<String, Balance> friendsBalance = new HashMap<>();
    private double totalYourExpense, totalPaymentMade, totalYouGetBack, totalYouOwe;

    public Balance balanceWith(String friendId) {
        return friendsBalance.computeIfAbsent(friendId, id -> new Balance());
    }
    // addTotalExpense / addTotalPayment / addTotalGetBack / addTotalOwe ...
}

public class Balance {
    private double amountGetBack;
    private double amountOwe;
    public void addGetBack(double a) { amountGetBack += a; }
    public void addOwe(double a)     { amountOwe += a; }
}
```

```java
public class Group {
    private final String groupId, name;
    private final List<User> members = new ArrayList<>();
    private final List<Expense> expenses = new ArrayList<>();
    private final ExpenseController expenseController;

    public Expense createExpense(String id, String desc, double amount,
                                 User paidBy, List<Split> splits, SplitType type) {
        Expense e = expenseController.createExpense(id, desc, amount, paidBy, splits, type);
        expenses.add(e);
        return e;
    }
    public void addMember(User u)    { members.add(u); }
    public void removeMember(User u) { members.remove(u); }
}
```

---

## 9. Cross-references to established vault heuristics

> [!success] Heuristics applied here
> 
> - **Manager/Repository heuristic ([[Parking Lot]]):** `UserController` and `GroupController` are justified managers: shared collections, multiple callers, and membership changes independently of any individual `User`/`Group`.
> - **Composition over inheritance / Strategy ([[Parking Lot]], [[Car Rental System]], [[Elevator System]]):** split rules are strategies behind `ExpenseSplit` instead of a `NormalExpense`/`PercentageExpense` subclass tree. Note the combinatorial trap otherwise: split type × group/non-group × payer type would explode.
> - **`Optional` over null ([[Car Rental System]]):** `UserController.getUser(id)` and `GroupController.getGroup(id)` should return `Optional<T>` (shown in the diagram).
> - **Abstract class vs interface:** `ExpenseSplit` holds **no per-instance state**, so an **interface** is correct. If you later add shared per-instance fields (e.g. a rounding policy), switch to an abstract class, since interface fields are implicitly `public static final`.
> - **Enum in UML:** `SplitType` is drawn as an inline attribute type on `Expense`, **not** as a has-a arrow.
> - **Client arrows point to the interface:** `ExpenseController` depends on `ExpenseSplit` and `SplitFactory`; only the factory (the role that constructs concrete types) knows `EqualExpenseSplit` etc. The "client" never points at a concrete strategy.
> - **Fail-fast ordering:** validate **before** mutating, so a rejected request leaves no partial state (same instinct as the TOCTOU discussion in [[Distributed Concurrency Control]]).

---

## 10. Independent engineering critique (gaps beyond the video)

> [!danger] C1: `double` for money Binary floating point cannot represent most decimals exactly. The `0.01` epsilon in validators is a patch, not a fix. **Use `BigDecimal` or store integer minor units (paise)** and define an explicit rounding mode.

> [!danger] C2: Equal-split remainder / rounding ₹100 ÷ 3 = 33.33 ×3 = 99.99. **Someone must absorb the 1 paisa.** Define a deterministic rule (e.g. first participant, or the payer, takes the remainder). Without it, the "Σ shares == total" validation will reject legitimate equal splits, and invariant §7.6 breaks.

> [!danger] C3: Non-atomic, denormalised updates `updateUserExpenseBalanceSheet` mutates many objects (payer totals, each debtor, two map entries per split). A failure or concurrent expense midway leaves the sheets **inconsistent**, and two threads doing `+=` on a `double` is a lost-update race. Options: lock ordering by `userId` to avoid deadlock (see [[Distributed Concurrency Control]]), a single transaction at the DB layer, or **derive** balances from an append-only expense/ledger log and treat totals as a cache.

> [!warning] C4: Two entries per pair, not one net value `Balance` stores `amountGetBack` **and** `amountOwe` for the same pair. If A owes B 100 on one expense and B owes A 40 on another, the UI must show a **net** 60. Consider a single signed `netBalance(a, b)` per unordered pair; it also makes settle-up and simplify-debts trivial.

> [!warning] C5: No settle-up / edit / delete Without a **settlement** transaction the ledger only grows. Edit and delete need **reversal** logic (apply the inverse of the original splits, then re-apply), which is easy only if the original `splits` are retained (they are in `Expense`, good).

> [!warning] C6: Group vs global balances are conflated The requirement lets expenses live in groups, but balances live on `User` globally. The real app shows "in _this group_ you owe X". To support that, key balances by `(groupId or null, friendId)`.

> [!warning] C7: Missing validations
> 
> - In a group expense, **every split user must be a group member** (and so must the payer).
> - Reject empty split lists, negative or zero shares, and duplicate users in `splits`.
> - Removing a member with a **non-zero balance** should be blocked or forced through settle-up.

> [!warning] C8: Single payer only Real Splitwise supports multiple payers. Generalise `paidBy` to `Map<User, Amount>` and the algorithm becomes "net contribution minus share per user".

> [!info] C9: Coupling `ExpenseController` → `BalanceSheetController` Direct call is simplest. For extensibility (notifications, analytics, audit log) publish an **`ExpenseCreated` event** and let the balance sheet be one subscriber ([[Observer Pattern]]). Trade-off: harder to reason about atomicity, so only do it once you actually have a second consumer.

> [!info] C10: Stateless validators allocated per call `SplitFactory` creates a new object on every request. Since validators hold no state, cache them in an `EnumMap<SplitType, ExpenseSplit>` (or make them singletons). Minor, but a good "I noticed" point in an interview.

> [!info] C11: ID generation and `Group` doing double duty IDs are caller-supplied strings; production needs a generator. `Group` holds both membership and an expense list _and_ a controller reference; acceptable for an interview, but at scale the expense list belongs in a repository, queried by `groupId`.

---

## 11. Extension: Simplify Debts (teased at the end of the video)

The author mentions Splitwise's CEO describing **"simplify expenses" as a graph problem** and says he will cover it later. Not covered in the transcript; what follows is my outline so you can speak to it.

- Model people as **nodes** and debts as **directed weighted edges** (debtor → creditor).
- Compute each person's **net balance** (Σ getBack − Σ owe). Split into creditors (net > 0) and debtors (net < 0).
- **Greedy min-cash-flow:** repeatedly match the largest debtor with the largest creditor, settle `min(|debt|, credit)`, push the remainder back (use two heaps). This reduces the number of transactions (finding the _absolute_ minimum is NP-hard in general, the greedy is the standard interview answer).
- The net-per-person view reinforces critique **C4**: store nets and this algorithm becomes almost free.

---

## 12. Likely interviewer follow-ups

|Question|Strong answer|
|---|---|
|How do you add a "Shares" split (2:1:1)?|New `SharesExpenseSplit` implementing `ExpenseSplit` + one factory case; controller and balance sheet untouched.|
|Where does computation happen for %?|Either client (v1) or a `computeAmount` step in the percentage strategy; tradeoff is trust and a uniform input shape.|
|Why is `Expense` not responsible for updating balances?|It is a data object; behaviour lives in controllers to avoid a god-object and to keep one creation path for group and non-group expenses.|
|How do you make it thread-safe?|Per-user locks acquired in `userId` order, or DB transaction; or event-sourced ledger. Mention lost-update on `+=`.|
|How would you delete/edit an expense?|Reverse the stored splits against the balance sheets, then re-apply the new ones, atomically.|
|How would you scale reads?|Totals are already denormalised; cache per user and update on write.|

---

## 13. Quick revision checklist

- [ ] Start from **requirements → objects → UML → code**; gather the happy flow first.
- [ ] Name the **two data shapes**: input (`payer, amount, user→amount, type`) and output (balance sheet).
- [ ] Data objects are passive; **controllers own behaviour**; `Splitwise` is a thin facade.
- [ ] **Factory + Strategy** for split validation; validate **before** mutating.
- [ ] Balance update: payer `totalPayment`; each debtor `totalExpense`/`totalOwe`; payer `totalGetBack`; **mirror** the per-friend `Balance`.
- [ ] State the **invariants** (per-user identity, global zero-sum).
- [ ] Volunteer the gaps: BigDecimal, rounding remainder, atomicity, settle-up, net balances, group-scoped balances.