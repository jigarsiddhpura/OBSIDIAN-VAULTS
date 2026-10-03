
# HashMap Internal Implementation

> [!tldr] TL;DR `HashMap<K,V>` is a bucket array (`Node<K,V>[] table`) where each key's storage slot is derived from `(n - 1) & hash(key)`. Collisions are resolved by **separate chaining** (singly linked list per bucket), which upgrades to a **red-black tree** once a single bucket gets crowded (≥ 8 nodes, table capacity ≥ 64). Table size is _always_ a power of two — this single invariant is what makes bitwise `AND` a legal, branch-free substitute for modulo, and it cascades into almost every other design decision in this class: `tableSizeFor()`, the `hash()` spreading function, and the resize/rehash strategy.

## Why this matters beyond "just another DSA question"

Every manager/repository class built earlier in this series — the vehicle lookup table in [[Parking Lot LLD]], the reservation index in [[Car Rental System LLD]] — is, underneath the abstraction, _this exact data structure_. "Use a HashMap for O(1) lookup" is not a throwaway line in an interview; the interviewer is implicitly asking whether you understand what "O(1)" is quietly assuming (a well-distributed hash function, an appropriately sized table, and tolerance for occasional O(n) resize pauses). This note exists to make those assumptions explicit.

---

## 1. Core Components

|Field|Type|Purpose|
|---|---|---|
|`table`|`Node<K,V>[]`|The bucket array. Each slot is the head of a singly linked list (or a tree root, post-treeification).|
|`size`|`int`|Number of key-value mappings currently stored.|
|`threshold`|`int`|`capacity × loadFactor`. Crossing this triggers a resize.|
|`loadFactor`|`float`|Default `0.75f`. Governs the time/space trade-off (see §6).|
|`modCount`|`int`|Structural modification counter, used for fail-fast iteration.|

```mermaid
classDiagram
    class HashMap~K,V~ {
        -Node~K,V~[] table
        -int size
        -int threshold
        -float loadFactor
        -int modCount
        +put(K key, V value) V
        +get(Object key) V
        +remove(Object key) V
        -resize() Node~K,V~[]
        -hash(Object key) int
        -tableSizeFor(int cap) int
    }
    class Node~K,V~ {
        -int hash
        -K key
        -V value
        -Node~K,V~ next
        +getKey() K
        +getValue() V
        +equals(Object o) boolean
        +hashCode() int
    }
    class TreeNode~K,V~ {
        -TreeNode~K,V~ parent
        -TreeNode~K,V~ left
        -TreeNode~K,V~ right
        -boolean red
    }
    HashMap "1" --> "*" Node : buckets reference
    TreeNode --|> Node : extends
    note for HashMap "INVARIANT: table.length is\nALWAYS a power of two.\nDefault initial capacity = 16.\nDefault loadFactor = 0.75f."
    note for Node "next forms a singly linked\nlist per bucket (separate\nchaining). Concrete class,\nnot an interface — see §7."
```

> [!info] Why `Node` (and not an interface) holds the chain `next`, `hash`, `key`, and `value` are all **per-instance mutable state** that changes as the map grows and rehashes. This is the identical reasoning already locked in from [[Observer Pattern]] and [[Chain of Responsibility Pattern]]: interface fields are implicitly `public static final`, so they cannot hold per-instance storage. `Node` _must_ be a concrete class for the same structural reason a `Handler` in Chain of Responsibility must be.

---

## 2. Construction: why capacity is always a power of two

```java
HashMap<Integer, String> map1 = new HashMap<>();      // default: capacity 16, loadFactor 0.75f
HashMap<Integer, String> map2 = new HashMap<>(7);      // capacity is rounded UP to 8, not stored as 7
```

The naive expectation — "I asked for 7, I get a table of size 7" — is **wrong**, and this is the crux of the video's worked example. The constructor never stores your raw input as the table size; it runs it through `tableSizeFor(cap)` first.

When you look up a key, HashMap needs to turn its hash code into an array index. The fast way to do that is `hash & (n - 1)` — a bitwise AND — instead of the slower `hash % n`.

That trick **only works correctly if `n` (the table size) is a power of two**. Why? Because for a power of two like 16, `n - 1` = 15 = `1111` in binary — a clean block of 1s. ANDing anything with that just keeps the last few bits of the hash, which is exactly what `% 16` would also give you. If `n` were something like 7, `n - 1` = 6 = `0110`, which isn't a clean block of 1s, so the AND trick gives wrong/inconsistent results.

So: to make the fast AND-based indexing always valid, HashMap refuses to let the table be any size _except_ a power of two. That's why when you write `new HashMap<>(7)`, it silently rounds up to 8 — `tableSizeFor()` is just the function that does that rounding.

> **One-liner:** power-of-two size + bitwise AND = fast shortcut for "modulo," but the shortcut only stays correct if the size is always a power of two — so the constructor enforces it for you.

### `tableSizeFor()` — the bit-smearing algorithm

```java
static final int tableSizeFor(int cap) {
    int n = cap - 1;
    n |= (n >>> 1);
    n |= (n >>> 2);
    n |= (n >>> 4);
    n |= (n >>> 8);
    n |= (n >>> 16);
    return (n < 0) ? 1 : (n >= MAXIMUM_CAPACITY) ? MAXIMUM_CAPACITY : n + 1;
}
```

**Worked example, cap = 7** (the same number the video walks through):

|Step|Binary (8-bit view)|Value|
|---|---|---|
|`n = cap - 1`|`0000 0110`|6|
|`n|= n >>> 1`|`0000 0111`|
|`n|= n >>> 2`|`0000 0111`|
|`n|= n >>> 4`|`0000 0111`|
|`return n + 1`|`0000 1000`|**8**|

**Why `cap - 1` first?** If `cap` is _already_ an exact power of two (say 8 = `1000`), and you smear it directly, you'd overshoot to the next power of two (16), which is wasteful — you asked for 8, you should get 8, not 16. Subtracting 1 first (`0111`) means an already-power-of-two input smears back to itself and adds 1 correctly, while a non-power-of-two input still gets rounded up. This off-by-one is a classic "did you actually understand it or did you memorize it" interview trap.

**Why the specific shift amounts `1, 2, 4, 8, 16`?** Each step doubles the run of 1-bits established so far, so after 5 steps every bit from the most-significant set bit down to bit 0 is 1 — enough to saturate a full 32-bit integer in `⌈log₂32⌉ = 5` steps rather than shifting one bit at a time 31 times. This is the standard "smear the highest set bit rightward" trick, and it's `O(log 32) = O(1)` regardless of the input's magnitude.

> [!warning] Watch the sign bit `>>>` (unsigned right shift) is used deliberately, not `>>`. A signed shift would sign-extend negative inputs (top bit = 1) and corrupt the smear. This is the same "signed vs. unsigned shift" distinction that trips people up in the `hash()` function below.

---

## 3. The `hash()` function — why not just use `key.hashCode()` directly?

```java
static final int hash(Object key) {
    int h;
    return (key == null) ? 0 : (h = key.hashCode()) ^ (h >>> 16);
}
```

`String.hashCode()` (and many custom `hashCode()` implementations) can produce values that differ only in their **high-order bits**, especially for small or structured input sets. But bucket indexing only ever looks at the **low-order bits**, because `index = (n - 1) & hash` and `n` is frequently small (16, 32, 64…). If two keys' hash codes agree on their low bits but disagree only up high, they'd collide constantly in a small table — and the high bits, which differ, would never even be consulted.

`h ^ (h >>> 16)` folds the top half of the hash down onto the bottom half via XOR _before_ the `& (n-1)` masking happens. This costs one shift and one XOR (negligible), and it means entropy that would otherwise be invisible to a small table now participates in the index computation. It's a defensive, cheap hedge against poor or adversarial `hashCode()` implementations — not a full cryptographic mix, just "good enough to spread real-world collisions."

```mermaid
flowchart LR
    A["key.hashCode()\n32-bit int h"] --> B["h >>> 16\n(zero-fill high 16 bits\ninto low 16 position)"]
    A --> C["h  (original)"]
    B --> D["XOR"]
    C --> D
    D --> E["spread hash"]
    E --> F["& (n - 1)"]
    F --> G["bucket index"]
```

---

## 4. `equals()` / `hashCode()` — the contract this entire class depends on

> [!danger] This is not optional trivia — it's the load-bearing wall A `HashMap` is _only_ correct if every key type honors the `Object` contract:
> 
> 1. **Consistency**: repeated calls to `hashCode()` on the same object (with no mutation of the fields used by `equals`) must return the same value.
> 2. **Equal ⇒ equal hash**: if `a.equals(b)` is `true`, then `a.hashCode() == b.hashCode()` is _mandatory_.
> 3. **Unequal hash codes ⇒ unequal objects** (the contrapositive of #2) — but the _converse is not required_: two unequal objects are allowed to share a hash code. That's precisely what a "collision" is, and it's why chaining/treeification exist at all — collisions are expected, not a bug.

This is also exactly why the vault's standing `@Override` discipline principle matters here more than almost anywhere else: if you override `equals()` but forget `@Override` (or worse, _overload_ it with the wrong parameter type, e.g. `equals(MyKey other)` instead of `equals(Object other)`), the compiler will not catch it. `HashMap` will silently fall back to reference-equality `equals()`, two logically-equal keys will hash to the same bucket but never be recognized as "the same entry" during the linked-list walk in `put()`, and you'll get duplicate entries with no exception thrown anywhere. This bug class is invisible until someone notices `map.size()` is larger than expected.

---

## 5. `put(key, value)` — full walkthrough

```mermaid
flowchart TD
    A["put(key, value)"] --> B{"table null or\nempty?"}
    B -- yes --> C["resize() — lazy table init"]
    B -- no --> D["h = hash(key)"]
    C --> D
    D --> E["i = (n - 1) & h"]
    E --> F{"table[i] == null?"}
    F -- yes --> G["insert new Node at table[i]"]
    F -- no --> H{"first node:\nhash equal AND\n(key == k OR key.equals(k))?"}
    H -- yes --> I["mark as existing entry"]
    H -- no --> J{"node is TreeNode?"}
    J -- yes --> K["putTreeVal()\nO(log n) tree insert"]
    J -- no --> L["walk the linked list\nnode by node"]
    L --> M{"key match found\nin chain?"}
    M -- yes --> I
    M -- no --> N["append new Node\nat tail of chain"]
    N --> O{"bin length >= 8\n(TREEIFY_THRESHOLD)?"}
    O -- yes --> P["treeifyBin()\n(only if table.length >= 64,\nelse resize instead)"]
    O -- no --> Q["continue"]
    I --> R["overwrite existing value\nreturn OLD value"]
    G --> S["size++"]
    N --> S
    K --> S
    S --> T{"size > threshold?"}
    T -- yes --> U["resize() — double capacity,\nrehash every node"]
    T -- no --> V["return null\n(no prior mapping)"]
    U --> V
    R --> W["return old value"]
```

**Worked collision example** (capacity = 16, so `n - 1 = 15 = 0b1111`):

```
Key A → hash = 53 → 53 & 15 = 5   (0b110101 & 0b001111 = 0b000101)
Key B → hash = 21 → 21 & 15 = 5   (0b010101 & 0b001111 = 0b000101)

table[5]:  [Node(A)] -> [Node(B)] -> null
```

Both land in bucket 5 despite very different hash values — this is exactly why the equality check inside the chain-walk (`hash == node.hash && (key == k || key.equals(k))`) is a **two-part short-circuit**: comparing the cheap `int hash` first avoids invoking the potentially expensive `equals()` unless the hashes already agree.

---

## 6. Load factor & resizing — the time/space dial

|Load Factor|Effect|
|---|---|
|Lower (e.g. `0.5`)|More empty buckets → fewer collisions → faster `get`/`put`, but higher memory footprint per entry.|
|Higher (e.g. `0.9`)|Denser table → more collisions, longer chains → slower lookups, but less wasted array space.|
|Default `0.75`|Empirically chosen JDK middle ground — balances time and space for general-purpose use.|

`threshold = capacity × loadFactor`. The moment `size` exceeds `threshold`, `resize()` **doubles** the capacity (preserving the power-of-two invariant automatically — doubling a power of two is still a power of two) and **rehashes every existing node** into the new table, because the bucket index formula `(n-1) & hash` depends on `n`, so old indices are no longer valid once `n` changes.

> [!warning] Resize is O(n), and it happens on your thread Amortized, `put()` is O(1). But the _specific_ `put()` call that crosses the threshold pays for a full table doubling and rehash synchronously — an O(n) latency spike on whichever caller happened to trigger it. In latency-sensitive code paths, pre-size the map (`new HashMap<>(expectedEntries * 4/3 + 1)`) to avoid triggering resize mid-flight.

---

## 7. Collision handling: chaining → treeification

Plain separate chaining degrades to **O(n)** lookup in the worst case (all keys colliding into one bucket) — either from a poorly written `hashCode()`, or from an adversary who deliberately crafts colliding keys (an "algorithmic complexity" / hash-flooding attack). Java 8 introduced **treeification** as a defense:

- **`TREEIFY_THRESHOLD = 8`**: once a single bucket's chain reaches 8 nodes, it's converted to a red-black tree (`TreeNode` extends `Node`), which guarantees **O(log n)** worst-case lookup instead of O(n).
- **`MIN_TREEIFY_CAPACITY = 64`**: treeification only actually happens if the _whole table_ is at least this large. If a bucket has 8+ collisions but the table itself is still small, the JDK reasons the real problem is "table too small," not "malicious keys," and resizes the whole table instead — which is cheaper than maintaining tree machinery and often resolves the crowding on its own.
- **`UNTREEIFY_THRESHOLD = 6`**: if the tree shrinks back down (removals), it's converted back to a plain linked list once it drops to 6 nodes — not 8. This hysteresis gap (8 vs. 6) exists specifically to prevent a bucket sitting right at the boundary from flip-flopping between list and tree representations on every insert/delete.

```mermaid
flowchart LR
    A["Bucket chain grows"] --> B{"chain length >= 8?"}
    B -- no --> A
    B -- yes --> C{"table.length >= 64?"}
    C -- no --> D["resize() the whole table\n(cheaper fix, likely resolves it)"]
    C -- yes --> E["treeifyBin()\nO(n) -> O(log n) worst case"]
    E --> F["chain shrinks on removal"]
    F --> G{"tree size <= 6?"}
    G -- yes --> H["untreeify back to\nlinked list"]
    G -- no --> F
```

---

## 8. `get(key)` — the mirror of `put`

1. `h = hash(key)`, `i = (n-1) & h`.
2. If `table[i]` is `null` → return `null` immediately (no chain to walk).
3. If the first node matches (`hash` equal AND `key` equal) → return it directly (best case, O(1)).
4. If the node is a `TreeNode` → red-black tree search, O(log n).
5. Else → walk the linked list comparing `hash` then `equals()`, O(k) where k is chain length.

---

## 9. Independent Engineering Critique

The source video covers the happy-path mechanics well, but skips several production-readiness concerns a staff engineer would flag before shipping code that leans on `HashMap` in a concurrent or latency-sensitive system:

- **Not thread-safe, and the failure mode is silent corruption, not a clean exception.** Concurrent structural modification (two threads calling `put()` during a resize) can corrupt the bucket chain. Java 7's version of this bug famously produced an _infinite loop_ during concurrent resize; Java 8 restructured resize to avoid that specific loop, but the class is still fundamentally unsafe for concurrent writes. Reach for `ConcurrentHashMap`, not `Collections.synchronizedMap(new HashMap<>())` glued on after the fact, for genuinely concurrent access. This is the same territory the vault's `volatile` heuristic lives in — but note `volatile` alone would _not_ fix this; `volatile` only guarantees cross-thread **visibility** of a reference, not atomicity of the multi-step structural mutation `put()` performs internally.
- **`get()` returning `null` is ambiguous by construction** — it cannot distinguish "key absent" from "key present, mapped to a `null` value." This is exactly the argument already established for `Optional<T>` in [[Car Rental System LLD]]. `getOrDefault()` and `containsKey()` are partial mitigations built into the JDK, but if you're designing your own lookup API on top of a map (a repository/manager class, as in [[Parking Lot LLD]]), prefer returning `Optional<T>` rather than propagating this ambiguity outward.
- **Mutable keys are a silent footgun.** If a key object's fields that participate in `hashCode()`/`equals()` are mutated _after_ insertion, the entry becomes permanently unreachable via `get()` — it's still physically in the table, at its _original_ bucket, but a fresh lookup computes a _different_ bucket for the mutated object. Prefer immutable keys (`String`, boxed primitives, records, or explicitly immutable value objects) as a hard rule.
- **Fail-fast iteration is best-effort, not a correctness guarantee.** `ConcurrentModificationException` via `modCount` checking catches _some_ concurrent structural changes during iteration, but the JDK explicitly documents it as unreliable — don't architect error handling that depends on it firing.
- **No ordering guarantee.** If insertion order or access order matters for a use case (e.g., an LRU cache), `HashMap` is the wrong tool — `LinkedHashMap` (insertion or access order) is the correct default before reaching for a custom structure.
- **Treeification raises the per-node memory cost.** A `TreeNode` carries `parent`, `left`, `right`, and a `red` flag on top of everything `Node` already has, and a treeified bin still maintains list linkage (`next`) _alongside_ the tree pointers to support splitting cleanly during resize. This is a deliberate memory-for-worst-case-time trade — worth knowing before treeification is casually described as "free."
- **Presizing is cheap insurance.** Given resize is O(n) and synchronous, any code path that knows its approximate final size upfront (bulk-loading a repository at startup, e.g. seeding a parking lot's spot map) should pass an initial capacity to the constructor rather than accepting 16 and paying for repeated doublings.

---

## 10. Quick-Fire Interview Recall

|Question|Answer|
|---|---|
|Default initial capacity?|16|
|Default load factor?|0.75f|
|Why is capacity always a power of two?|So `(n-1) & hash` is a correct, fast substitute for `hash % n`.|
|Why does `hash()` XOR-shift by 16?|Spreads high-order bits of `hashCode()` into the low-order bits actually used for indexing, reducing collisions in small tables.|
|Treeify threshold?|8 nodes in one bucket, **and** table capacity ≥ 64.|
|Untreeify threshold?|6 nodes (hysteresis gap vs. 8 avoids thrashing).|
|Is `HashMap` thread-safe?|No. Use `ConcurrentHashMap`.|
|What does `equals`/`hashCode` inconsistency cause?|Duplicate "equal" keys silently coexisting; entries become unreachable.|
|Amortized vs worst-case `put()`?|O(1) amortized; O(n) on the specific call that triggers `resize()`.|
|Why prefer `Optional<T>` over raw `map.get()` in your own APIs?|`null` is ambiguous between "absent" and "present-but-null" — established in [[Car Rental System LLD]].|

---

## References

Supplementary reads surfaced via Glasp that align with and reinforce the mechanics covered above:

- ["Internal Working of HashMap — The Most Asked Java Interview Question"](https://medium.com/crack-java-interview/internal-working-of-hashmap-the-most-asked-java-interview-question-6bb8a2b027b9) — walks the same architecture (bucket array -> hash function -> collision handling -> load factor/resizing) in the same sequence this note follows; a good second-pass refresher.
- ["All About Maps in Java"](https://medium.com/@android./all-about-maps-in-java-b9c3db222f58) — useful side-by-side contrast of `HashMap` vs. `LinkedHashMap` vs. `TreeMap`, including why `TreeMap`'s red-black-tree ordering requirement means it (unlike `HashMap`) cannot accept a null key — relevant context for the null-key note in §9.
- ["What is a HashMap in Java?"](https://www.educative.io/blog/what-is-a-hashmap-in-java) — reinforces the average-O(1) framing via bucket hashing plus Java 8 treeification, and separately flags presizing as a real-world mitigation for rehash cost, echoing the presizing recommendation in §9.