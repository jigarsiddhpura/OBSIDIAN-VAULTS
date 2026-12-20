

> [!tldr] **Composite lets you treat a single object (leaf) and a group of objects (composite) through the _same interface_, so that a tree of "objects inside objects" can be operated on with one uniform call and no `instanceof` checks.** **Recognition trigger:** if the problem can be drawn as a **tree**, or the sentence "X can contain either a Y or another X" appears in the requirements, think Composite.

---

## 1. The Core Idea: "Object inside Object"

The transcript's trigger phrase is **"object inside object"**. A bigger object holds smaller objects, which may themselves hold smaller objects, and so on. Draw that and you get a tree.

```text
                 Bigger Object (Root)
                  /               \
           Object A              Object B
           /     \                  |
      Object C  Object D         Object E
     (no children)  (no children)  (no children)
```

> [!info] Terminology
> 
> - **Component**: the common interface or abstraction (what the client talks to).
> - **Leaf**: an _end object_ with **no children** (the recursion's base case).
> - **Composite**: an object that **holds a collection of Components** and delegates to them.
> - **Client**: code that works with the tree, only through the Component interface.
> 
> Careful with the transcript's phrase "composite object means which contains itself". Precisely: the composite contains **Components** (the interface type). Those may be leaves _or other composites_. It does not literally hold its own class type, and that distinction is the whole trick.

### 1.1 Real-world examples from the transcript

**Example 1: Organisation hierarchy**

```text
CEO
 └── Director
      └── Manager
           ├── IT Engineer           <- Leaf (no more children)
           └── Marketing Team        <- Composite (can hold more people)
                └── ... (members / sub-teams)
```


|Domain|Leaf|Composite|
|---|---|---|
|Org chart|IT Engineer|CEO / Director / Manager / Team|
|Delivery box|Product|Box|
|File system|File|Directory|
|Calculator|Number|Expression (binary operation)|

> [!tip] Other places Composite shows up (interview bait) Menu / sub-menu systems, UI component trees (Swing, React, Android `ViewGroup`), HTML DOM, product bundles / combos, comment threads / replies, permission groups containing groups, graphic editors (shape groups), JSON/XML trees.

---

## 2. Problem Statement 1: Design a File System

**Requirement:** a file system holds **files** or **directories**. A directory can hold files **or other directories** (sub-directories), recursively. Support an `ls` command.

### 2.1 The naive solution (without Composite)

```java
class File {
    private final String name;
    File(String name) { this.name = name; }

    void ls() { System.out.println(name); }
}

class Directory {
    private final String name;
    private final List<Object> objects;   // <-- a list of Object: it could be File OR Directory

    Directory(String name) {
        this.name = name;
        this.objects = new ArrayList<>();
    }

    void add(Object o) { objects.add(o); }

    void ls() {
        System.out.println(name);
        for (Object obj : objects) {
            if (obj instanceof File) {
                ((File) obj).ls();
            } else if (obj instanceof Directory) {
                ((Directory) obj).ls();
            }
        }
    }
}
```

> [!danger] Why this is bad (the real problem the transcript highlights)
> 
> 1. **`List<Object>` throws away type safety.** The compiler lets you add a `String` or an `Integer` to a directory.
> 2. **`instanceof` + [[Downcasting |downcast]] ladder** in every operation (`ls`, `size`, `delete`, `search` ...). The logic "what kind of thing is this?" leaks into the _container_.
> 3. **Violates the Open/Closed Principle.** Add a `SymbolicLink` or `Shortcut` and you must edit `Directory.ls()` (and every other operation). If you forget one, it **silently skips** the new type: no compile error, just wrong behaviour.
> 4. **Wrong dependency direction.** Directory depends on every concrete child type instead of one abstraction.

### 2.2 The Composite solution

The fix is to introduce a **common parent type** so that `File` and `Directory` are interchangeable from the container's point of view.

#### UML

```mermaid
classDiagram
    direction TB
    class Client {
    }
    class FileSystem {
        <<interface>>
        +ls() void
    }
    class File {
        -String name
        +File(String name)
        +ls() void
    }
    class Directory {
        -String name
        -List~FileSystem~ fileSystemList
        +Directory(String name)
        +add(FileSystem fs) void
        +ls() void
    }

    Client ..> FileSystem : uses
    FileSystem <|.. File : implements
    FileSystem <|.. Directory : implements
    Directory "1" o-- "0..*" FileSystem : children
```

> [!info] Reading the diagram
> 
> - The **Client depends only on `FileSystem`** (the interface), never on `File` or `Directory` directly. (See the heuristic carried over from [[Proxy Design Pattern]] in section 8.)
> - The **self-referencing arrow** (`Directory` -> `FileSystem`, which `Directory` itself implements) is the signature shape of Composite. That loop in the UML _is_ the tree.
> - `1 -> 0..*` here is real association multiplicity (a collection), so it's legitimate to show it as an arrow label.

#### Code

```java
// COMPONENT
interface FileSystem {
    void ls();
}

// LEAF
class File implements FileSystem {
    private final String name;

    File(String name) { this.name = name; }

    @Override
    public void ls() {
        System.out.println(name);          // base case: just print yourself
    }
}

// COMPOSITE
class Directory implements FileSystem {
    private final String name;
    private final List<FileSystem> fileSystemList;   // list of the COMMON TYPE

    Directory(String name) {
        this.name = name;
        this.fileSystemList = new ArrayList<>();
    }

    void add(FileSystem fs) { fileSystemList.add(fs); }

    @Override
    public void ls() {
        System.out.println(name);                    // print yourself
        for (FileSystem fs : fileSystemList) {
            fs.ls();                                 // delegate blindly, polymorphism picks File.ls or Directory.ls
        }
    }
}
```

> [!success] What changed (and WHY it matters)
> 
> - `List<Object>` became `List<FileSystem>`: **type safety restored**, only valid file-system nodes can be added.
> - The `if (instanceof) ... else if (instanceof) ...` ladder **disappears**. Dynamic dispatch does the job. **Polymorphism replaces conditionals**.
> - New node type (e.g. `SymbolicLink`)? Implement `FileSystem`. **Zero edits to `Directory`**. That's Open/Closed in practice.
> - `Directory` now depends on **one abstraction**, not N concrete classes (Dependency Inversion).

#### Driver and the tree it builds

```java
public class Main {
    public static void main(String[] args) {
        Directory movie = new Directory("Movie");

        movie.add(new File("Border"));

        Directory comedy = new Directory("ComedyMovies");
        comedy.add(new File("Hulchul"));
        movie.add(comedy);

        movie.ls();
    }
}
```

```text
Resulting tree:

Movie (Directory)
 ├── Border (File)
 └── ComedyMovies (Directory)
      └── Hulchul (File)

Output:
Movie
Border
ComedyMovies
Hulchul
```

#### Execution trace (how recursion walks the tree)

```text
movie.ls()
 │  print "Movie"
 │
 ├─> Border.ls()                  [File.ls]       -> prints "Border"        (leaf, returns)
 │
 └─> comedy.ls()                  [Directory.ls]  -> prints "ComedyMovies"
      │
      └─> Hulchul.ls()            [File.ls]       -> prints "Hulchul"       (leaf, returns)
```

```mermaid
sequenceDiagram
    participant C as Client
    participant M as Directory Movie
    participant B as File Border
    participant CM as Directory ComedyMovies
    participant H as File Hulchul

    C->>M: ls()
    M->>M: print "Movie"
    M->>B: ls()
    B-->>M: prints "Border"
    M->>CM: ls()
    CM->>CM: print "ComedyMovies"
    CM->>H: ls()
    H-->>CM: prints "Hulchul"
    CM-->>M: done
    M-->>C: done
```

> [!tip] The mental model This is **recursion over a tree** where the _base case is the Leaf_ and the _recursive case is the Composite_. If you're comfortable with recursion, Composite is just recursion expressed with objects.

---

## 3. Problem Statement 2: Design a Calculator (Arithmetic Expression)

**Requirement:** evaluate arithmetic expressions such as `2 * (1 + 7)` where operands may themselves be sub-expressions.

### 3.1 Why is it a tree?

An arithmetic expression is naturally an **expression tree**: operators are internal nodes, numbers are leaves.

```text
Expression tree for  2 * (1 + 7)

            [ * ]                  <- Expression (Composite): MULTIPLY
           /     \
       [ 2 ]    [ + ]              <- Number (Leaf)   |  Expression (Composite): ADD
                /   \
            [ 1 ]  [ 7 ]           <- Number (Leaf)   |  Number (Leaf)
```

> [!warning] A subtle point the transcript glosses over The speaker says "2 into 1 plus 7" but the code builds the tree **`2 * (1 + 7)` = 16**, _not_ `(2 * 1) + 7` = 9. **The shape of the tree encodes operator precedence and parenthesisation.** Composite doesn't _parse_ text; it _evaluates a tree someone already built_. Which tree you build decides the answer.

### 3.2 Mapping to the pattern

|Role|Class|Behaviour of `evaluate()`|
|---|---|---|
|Component|`ArithmeticExpression` (interface)|contract: `int evaluate()`|
|Leaf|`Number`|**return the stored value** (nothing to recurse into)|
|Composite|`Expression`|evaluate **left** and **right** children, then apply the operation|

### 3.3 UML

```mermaid
classDiagram
    direction TB
    class ArithmeticExpression {
        <<interface>>
        +evaluate() int
    }
    class Number {
        -int value
        +Number(int value)
        +evaluate() int
    }
    class Expression {
        -ArithmeticExpression left
        -ArithmeticExpression right
        -Operation operation
        +Expression(ArithmeticExpression left, ArithmeticExpression right, Operation op)
        +evaluate() int
    }
    class Operation {
        <<enumeration>>
        ADD
        SUBTRACT
        MULTIPLY
        DIVIDE
    }

    ArithmeticExpression <|.. Number : implements
    ArithmeticExpression <|.. Expression : implements
    Expression "1" o-- "1" ArithmeticExpression : left
    Expression "1" o-- "1" ArithmeticExpression : right
    Expression ..> Operation : uses
```

> [!info] Diagram notes
> 
> - **Binary composite:** `Expression` has exactly **two** children (`left`, `right`), unlike `Directory`, which has **many**. Composite does _not_ mandate a list; it mandates children **typed as the Component**.
> - `Operation` is an enum. Per the vault convention it gets a **dashed dependency** (`..>`) when shown as a separate box, not a has-a arrow.

### 3.4 Code (as in the transcript)

```java
// COMPONENT
interface ArithmeticExpression {
    int evaluate();
}

// LEAF
class Number implements ArithmeticExpression {
    private final int value;

    Number(int value) { this.value = value; }

    @Override
    public int evaluate() {
        return value;                       // base case
    }
}

enum Operation { ADD, SUBTRACT, MULTIPLY, DIVIDE }

// COMPOSITE
class Expression implements ArithmeticExpression {
    private final ArithmeticExpression left;
    private final ArithmeticExpression right;
    private final Operation operation;

    Expression(ArithmeticExpression left, ArithmeticExpression right, Operation operation) {
        this.left = left;
        this.right = right;
        this.operation = operation;
    }

    @Override
    public int evaluate() {
        int l = left.evaluate();            // recursive call (could be Number OR Expression)
        int r = right.evaluate();
        switch (operation) {
            case ADD:      return l + r;
            case SUBTRACT: return l - r;
            case MULTIPLY: return l * r;
            case DIVIDE:   return l / r;
            default: throw new IllegalStateException("Unknown op: " + operation);
        }
    }
}
```

### 3.5 Driver (building `2 * (1 + 7)` bottom-up)

```java
public class Main {
    public static void main(String[] args) {
        ArithmeticExpression two   = new Number(2);
        ArithmeticExpression one   = new Number(1);
        ArithmeticExpression seven = new Number(7);

        // inner: (1 + 7)
        ArithmeticExpression sum = new Expression(one, seven, Operation.ADD);

        // outer: 2 * (inner)
        ArithmeticExpression root = new Expression(two, sum, Operation.MULTIPLY);

        System.out.println(root.evaluate());   // 16
    }
}
```

> [!tip] Construction order matters The tree is built **bottom-up**: leaves first, then the inner expression, then the parent expression that references it.

### 3.6 Evaluation trace

```text
root.evaluate()                                  [Expression, MULTIPLY]
 ├─ left.evaluate()   -> Number(2).evaluate()    returns 2
 └─ right.evaluate()  -> sum.evaluate()          [Expression, ADD]
      ├─ left.evaluate()  -> Number(1)           returns 1
      └─ right.evaluate() -> Number(7)           returns 7
      returns 1 + 7 = 8
 returns 2 * 8 = 16
```

```mermaid
sequenceDiagram
    participant Main
    participant Root as Expression (MULTIPLY)
    participant N2 as Number 2
    participant Sum as Expression (ADD)
    participant N1 as Number 1
    participant N7 as Number 7

    Main->>Root: evaluate()
    Root->>N2: evaluate()
    N2-->>Root: 2
    Root->>Sum: evaluate()
    Sum->>N1: evaluate()
    N1-->>Sum: 1
    Sum->>N7: evaluate()
    N7-->>Sum: 7
    Sum-->>Root: 8
    Root-->>Main: 16
```

---

## 4. Side-by-Side: Both Examples Are the Same Shape

|Aspect|File System|Calculator|
|---|---|---|
|Component|`FileSystem`|`ArithmeticExpression`|
|Operation|`ls()`|`evaluate()`|
|Leaf|`File`|`Number`|
|Composite|`Directory`|`Expression`|
|Children held|`List<FileSystem>` (N-ary)|`left`, `right` (binary)|
|Leaf's job|print name|return value|
|Composite's job|print self, then delegate to all children|evaluate both children, **combine** results|
|Result style|side-effect (print)|**returns a value** (aggregation)|

> [!info] Insight: two flavours of Composite operation
> 
> 1. **Side-effect traversal** (`ls`): visit everyone, do something.
> 2. **Fold / aggregation** (`evaluate`, `size`, `totalPrice`): each node returns a value and the parent **combines** the children's values. Most real interview extensions (total size of a directory, total price of a box bundle) are of this second kind.

---

## 5. Why a Senior Architect Likes Composite (the WHYs)

|Design decision|WHY|
|---|---|
|Introduce a **common interface** for leaf and composite|The container should depend on **one abstraction**. This is what makes the recursion uniform and removes the type checks.|
|Composite holds `List<Component>`, **not** `List<Object>`|Compile-time type safety and no downcasts.|
|Leaf **implements the same method** (even if trivial)|A leaf is the **recursion's base case**. Without it the tree can't terminate.|
|Client calls **one method on the root**|The client doesn't know or care whether the root is a leaf or a 10-level-deep subtree: **uniform treatment of part and whole**.|
|New node types added by _implementing the interface_|**Open/Closed.** Growth by addition, not modification.|
|Use an **interface** (not abstract class) for the Component here|The Component carries **no per-instance state**: no fields are needed at this level, so the interface-vs-abstract-class heuristic says interface. _(If you later add shared state such as `name` or a `parent` pointer, flip to an abstract class: interface fields are implicitly `public static final`, so they can't hold per-instance storage.)_|

---

## 6. Independent Engineering Critique (gaps beyond the transcript)

> [!warning] The transcript is a clean _teaching_ example. Here is what breaks in production.

### 6.1 Transparency vs Safety: where does `add()` live?

The transcript puts only `ls()` on the Component, and `add()` is only on `Directory`.

|Approach|`add/remove` lives on|Pros|Cons|
|---|---|---|---|
|**Safety** (transcript's implicit choice)|Composite only|Can't call `add()` on a leaf; compile-time safe|Client must know it holds a `Directory` to add -> needs a cast or a typed reference|
|**Transparency** (GoF original)|Component|Truly uniform interface|`File.add()` must throw `UnsupportedOperationException`, which is an **LSP smell**|

**Recommendation:** default to the **safety** variant. Only go transparent if the client genuinely builds trees via the Component type (e.g. a generic tree-builder or UI toolkit).

### 6.2 Cycles are possible

```java
dirA.add(dirB);
dirB.add(dirA);     // cycle! dirA.ls() -> StackOverflowError
```

A composite tree must be a **tree, not a graph**. Guard in `add()`: reject adding a node that is `this` or an ancestor. For rich file systems also keep a **parent pointer** (which also enables `getPath()` and `delete()`).

### 6.3 `List<FileSystem>` is the wrong collection for a file system

Real directories forbid two children with the same name. Using a **`Map<String, FileSystem>`** gives O(1) lookup by name, naturally enforces uniqueness, and lets `find(String name)` return `Optional<FileSystem>` (the `Optional`-over-null heuristic from [[Car Rental System LLD]]).

### 6.4 The domain class prints to `System.out`

`ls()` hard-codes the output channel and has **no indentation or depth awareness**: a nested tree prints flat. Better:

- pass a `depth` (or an `Appendable`/`Consumer<String>`) into the traversal, **or**
- make traversal return data and let the caller format it.

### 6.5 Interface bloat, and the Visitor escape hatch

Every new operation (`size`, `search`, `delete`, `chmod`, `render`) forces a change to **every** class in the hierarchy. When _operations_ change more often than _node types_, pair Composite with the **Visitor** pattern: add operations without touching nodes. (Trade-off: Visitor makes adding new _node types_ harder. Pick based on which axis changes more.)

### 6.5b Concurrency

Plain `ArrayList` + concurrent `add()` / `ls()` -> `ConcurrentModificationException` or torn reads. Options: `CopyOnWriteArrayList` (read-heavy trees), `ConcurrentHashMap` (the map variant), or immutable nodes. Remember: marking the list field `final` guarantees **reference** immutability, **not** content immutability.

### 6.6 Recursion depth

Naive recursion = one stack frame per level. A pathological (or malicious) deep tree gives `StackOverflowError`. For untrusted or very deep trees use an **explicit stack / iterative DFS** or BFS.

### 6.7 Calculator-specific gaps

|Gap|Issue|Fix|
|---|---|---|
|`switch` on enum inside `evaluate()`|Adding `MODULO` / `POWER` means editing `Expression`: an **OCP violation**|**Enum with behaviour** (see 7.2): each constant owns its `apply(a, b)`|
|`DIVIDE` by zero|`ArithmeticException` thrown from deep within the tree, with no context|Validate / wrap with a meaningful domain exception|
|`int` only|Integer division truncates (`7/2 = 3`), overflow is silent|Use `double`/`BigDecimal`, or `Math.addExact` etc.|
|`null` children|`new Expression(null, x, ADD)` -> NPE at _evaluate_ time, far from the cause|`Objects.requireNonNull` in the constructor (**fail fast**)|
|Tree built by hand|Real calculators accept a **string**|Add a **parser** (Shunting-yard or recursive descent) that _produces_ the Composite tree. Composite is the _evaluation model_, not the parser.|
|Unary operators (`-x`, `sqrt`)|Binary-only `Expression` can't model them|Add a `UnaryExpression` composite: **another Composite node type, no change to existing code** (OCP win)|
|Mutability|A mutable tree can be changed mid-evaluation|Make nodes **immutable** (`final` fields): thread-safe and cacheable|

### 6.7b When NOT to use Composite

- The structure is a **DAG or graph**, not a tree.
- Leaf and composite behaviours are **so different** that a shared interface is mostly empty or throws `UnsupportedOperationException`.
- Depth is fixed and tiny (two levels): plain classes may be simpler.

---

## 7. Hardened Reference Implementations

### 7.1 File system: Map-based, cycle-safe, depth-aware, with an aggregate

```java
public interface FileSystemNode {
    String name();
    long size();                    // fold-style operation: parent combines children's results
    void ls(int depth);             // depth-aware traversal
}

public final class FileNode implements FileSystemNode {
    private final String name;
    private final long sizeBytes;

    public FileNode(String name, long sizeBytes) {
        this.name = Objects.requireNonNull(name);
        this.sizeBytes = sizeBytes;
    }

    @Override public String name() { return name; }
    @Override public long size()   { return sizeBytes; }

    @Override
    public void ls(int depth) {
        System.out.println("  ".repeat(depth) + name);
    }
}

public final class DirectoryNode implements FileSystemNode {
    private final String name;
    private final Map<String, FileSystemNode> children = new LinkedHashMap<>();

    public DirectoryNode(String name) { this.name = Objects.requireNonNull(name); }

    @Override public String name() { return name; }

    public void add(FileSystemNode node) {
        Objects.requireNonNull(node);
        if (node == this || (node instanceof DirectoryNode d && d.containsNode(this))) {
            throw new IllegalArgumentException("Cycle detected: " + node.name());
        }
        if (children.putIfAbsent(node.name(), node) != null) {
            throw new IllegalArgumentException("Duplicate name: " + node.name());
        }
    }

    public Optional<FileSystemNode> find(String childName) {
        return Optional.ofNullable(children.get(childName));
    }

    private boolean containsNode(FileSystemNode target) {   // structural safety check, not behaviour dispatch
        for (FileSystemNode c : children.values()) {
            if (c == target) return true;
            if (c instanceof DirectoryNode d && d.containsNode(target)) return true;
        }
        return false;
    }

    @Override
    public long size() {
        return children.values().stream().mapToLong(FileSystemNode::size).sum();
    }

    @Override
    public void ls(int depth) {
        System.out.println("  ".repeat(depth) + name + "/");
        children.values().forEach(c -> c.ls(depth + 1));
    }
}
```

> [!info] Why the `instanceof` in `add()` is acceptable The _behavioural_ `instanceof` ladder was the anti-pattern in the naive version. This one is a **structural invariant check** (cycle detection) inside the composite, not dispatch on type to decide _what to do_. If it bothers you, push a `boolean contains(FileSystemNode)` onto the Component (leaf: `this == target`).

### 7.2 Calculator: enum-with-behaviour (kills the `switch`)

```java
public enum Operation {
    ADD      { @Override int apply(int a, int b) { return Math.addExact(a, b); } },
    SUBTRACT { @Override int apply(int a, int b) { return Math.subtractExact(a, b); } },
    MULTIPLY { @Override int apply(int a, int b) { return Math.multiplyExact(a, b); } },
    DIVIDE   {
        @Override int apply(int a, int b) {
            if (b == 0) throw new ArithmeticException("Division by zero");
            return a / b;
        }
    };

    abstract int apply(int a, int b);
}

public final class Expression implements ArithmeticExpression {
    private final ArithmeticExpression left;
    private final ArithmeticExpression right;
    private final Operation operation;

    public Expression(ArithmeticExpression left, ArithmeticExpression right, Operation operation) {
        this.left = Objects.requireNonNull(left);
        this.right = Objects.requireNonNull(right);
        this.operation = Objects.requireNonNull(operation);
    }

    @Override
    public int evaluate() {
        return operation.apply(left.evaluate(), right.evaluate());   // no switch, no OCP violation
    }
}
```

> [!tip] This is Strategy in disguise Each enum constant is a tiny **strategy** for "how to combine two ints". Composite handles the **structure** (tree); Strategy handles the **variation of the node's algorithm**. Patterns compose well: see [[Strategy Pattern]].

---

## 8. Cross-References to Earlier Vault Notes

> [!info] Linking Composite to what we already know

|Related note|Relationship to Composite|
|---|---|
|[[Decorator Pattern]]|**Structurally almost identical**: the wrapper implements the same interface _and_ holds a reference to that interface. Difference is **intent and cardinality**: Decorator wraps **exactly one** child to _add behaviour_; Composite holds **many** children to _aggregate / represent part-whole_.|
|[[Proxy Design Pattern]]|Also same-interface + holds-an-interface, with **one** child, for _access control_. **Carry-over heuristic:** the Client's arrow points to the **Component interface** (`FileSystem` / `ArithmeticExpression`), never to `Directory` / `Expression`. The code that _builds_ the tree (the `main` here) is a composition root, a different role from "Client".|
|[[Chain of Responsibility]]|A chain is a **degenerate tree** (every node has ≤ 1 successor, so it's linear). Composite is the _branching_ generalisation. Both delegate to "the next thing of the same type".|
|[[Null Object Pattern]]|A `NullNode` (e.g. an empty `Number(0)` or a no-op leaf) is a natural **Leaf** that lets a composite avoid null checks.|
|[[Strategy Pattern]]|Used in 7.2: the `Operation` enum acts as a strategy inside the composite node. Same _composition over inheritance_ instinct from [[Parking Lot LLD]] and [[Elevator System LLD]].|
|[[State Design Pattern]]|Same _spirit_: **replace if/else (or `instanceof`) ladders with polymorphism**. State removed `if (state == X)`; Composite removes `if (obj instanceof X)`.|
|[[Car Rental System LLD]]|`Optional<T>` preference for lookups, applied to `DirectoryNode.find()` in 7.1.|
|[[Parking Lot LLD]]|Abstract-class-vs-interface rule: interface chosen for the Component because it has **no per-instance state**.|

**Heuristics re-applied in this note**

- ✅ Prefer `Optional` over nullable returns -> `find()`.
- ✅ Interface vs abstract class decided by _per-instance field need_.
- ✅ Always `@Override` -> every implementing method above.
- ✅ Enum shown as a **dashed dependency**, not a has-a arrow.
- ✅ Client/arrow -> **interface**, never the concrete class.
- ✅ `final` collection field != immutable contents.
- ✅ Composition over inheritance -> enum-with-behaviour is strategy composition.

---

## 9. Pattern Comparison Cheat-Sheet

```text
              ┌──────────────┬───────────────┬───────────────────────────┐
              │ Same iface?  │ Children held │ Intent                    │
┌─────────────┼──────────────┼───────────────┼───────────────────────────┤
│ Composite   │     yes      │   many (N)    │ part-whole tree, uniform  │
│ Decorator   │     yes      │   exactly 1   │ add behaviour dynamically │
│ Proxy       │     yes      │   exactly 1   │ control access / lazy     │
│ Chain of R. │     yes      │   0 or 1 next │ pass request along        │
└─────────────┴──────────────┴───────────────┴───────────────────────────┘
```

---

## 10. How to Recognise & Apply in an Interview

```text
1. Does the problem say "X contains Y or other X"?          -> Composite candidate
2. Can I draw it as a tree?                                  -> Composite candidate
3. Do I want to call one method on the root and have
   it work on the whole subtree?                             -> Composite
4. Identify the three roles:
     Component  = the common abstraction (the verb: ls / evaluate / price)
     Leaf       = the thing that can't contain anything (base case)
     Composite  = the thing that holds Components + delegates / aggregates
5. Composite's operation = (do own work) + (delegate to each child) [+ combine]
6. Leaf's operation = the base case
7. Mention the extras: cycle guard, parent pointer, Visitor for new operations,
   transparency-vs-safety trade-off for add()/remove()
```

> [!success] Interview talking points
> 
> - "Composite lets clients treat individual objects and compositions **uniformly**."
> - "It converts `instanceof` ladders into **polymorphic recursion**, honouring Open/Closed."
> - "The leaf is the recursion's **base case**."
> - "Trade-off: **safety vs transparency** for child-management methods."
> - "For many new operations, combine with **Visitor**."

---

## 11. Likely Follow-up Questions

1. **Add `size()` to the file system.** _Fold operation; file returns its size, directory sums children._ (7.1)
2. **Why not just `List<Object>`?** _No type safety, `instanceof` ladders, OCP violation._ (2.1)
3. **Where should `add()` live?** _Safety vs transparency._ (6.1)
4. **What if a directory is added inside itself?** _Cycle -> StackOverflow; guard with an ancestor check._ (6.2)
5. **Composite vs Decorator?** _Same shape, different intent and cardinality._ (section 8)
6. **How would you support `sqrt(x)`?** _Add `UnaryExpression` as another composite: no existing code changes._
7. **How do you add `MODULO` without touching `Expression`?** _Enum-with-behaviour._ (7.2)
8. **Design a menu/sub-menu system, org chart price calculator, or shopping bundle.** _Same three roles; fold `getPrice()` over the tree._

---

## 12. Quick Recap

> [!tldr]
> 
> - **Pattern:** _Structural._ Compose objects into **tree structures** to represent **part-whole hierarchies**.
> - **Roles:** Component (interface), Leaf (base case), Composite (holds Components, delegates/aggregates), Client (talks only to Component).
> - **Why:** removes type-checking `instanceof` chains, restores type safety, satisfies Open/Closed, gives uniform treatment of single and grouped objects.
> - **Mental model:** recursion with objects.
> - **Examples covered:** File System (`ls`, side-effect traversal) and Calculator (`evaluate`, fold/aggregation), where the _tree shape_ encodes precedence.
> - **Watch-outs:** cycles, deep recursion, interface bloat (-> Visitor), `add()` placement (safety vs transparency), concurrency, duplicate names, `switch` on operation (-> enum-with-behaviour).