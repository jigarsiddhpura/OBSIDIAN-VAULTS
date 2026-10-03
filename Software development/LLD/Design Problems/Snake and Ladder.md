
## 1. Problem Statement & Game Mechanics

A classic multiplayer board game played on an N×N board (canonically 10×10 → cells 1–100). Some cells contain **ladders** (jump the player _up_) and some contain **snakes** (jump the player _down_). Players take alternating turns rolling a die and advancing by the rolled value; if they land on a cell that starts a snake or ladder, they're immediately relocated to that snake/ladder's other end. First player to reach the final cell wins.

Three first-class concerns emerge immediately:

1. **The dice** — a source of randomness that advances a player.
2. **Snakes and ladders** — cell-triggered relocations.
3. **Turn management** — rotating fairly among N players.

> [!tldr] Why this problem is a good interview signal Snake and Ladder looks trivial on the surface, but it's a strong filter for two specific senior-engineer instincts: (1) recognizing when two "different" domain concepts (snake, ladder) are actually the _same_ abstraction from the consumer's point of view, and (2) not over-engineering a 2D-array indexing problem into a fake "zigzag" traversal. Candidates who fail either of these produce noticeably worse designs than the problem's simplicity would suggest.

---

## 2. Requirements Gathering

As always, the initial verbal description under-specifies the system. The requirements a candidate should actively elicit:

|#|Question to ask interviewer|Typical answer|Resulting requirement|
|---|---|---|---|
|1|Is the board fixed at 10×10?|No, should be configurable|Board size is a runtime parameter (N×N)|
|2|Is the game always played with exactly one die?|No, should scale to multiple dice|Dice must support a configurable `diceCount`|
|3|Are snake/ladder count and placement hardcoded?|No, defined dynamically at game setup|Board must expose a setup-time API to place N snakes and M ladders|
|4|Is it always exactly 2 players?|No, should support N players|Player collection must be a scalable, order-rotating structure|
|5|What ends the game?|Any player reaching the final cell|Win condition = `position >= boardSize²` (see §11 for the edge case this hides)|

> [!tldr] WHY clarify these before designing Every one of these answers directly determines a class's shape: board size → `Board(int size)` constructor parameter; dice scalability → a `diceCount` field and a loop in `rollDice()`; dynamic snake/ladder placement → a `Board.addSnakesAndLadders(...)` method rather than hardcoded fields; N players → a rotating collection (`Deque`) instead of two named `Player` fields. Skipping this step is how candidates end up hardcoding `Player player1, player2` and then having to redesign mid-interview.

---

## 3. Core Objects Identified

From the requirements, the natural object list is:

- **Player** — id + current position on the board.
- **Dice** — configurable count, produces a rolled sum.
- **Jump** — _not_ two separate `Snake`/`Ladder` classes (see §6.3 — this is the single most important design decision in this problem).
- **Cell** — one square of the board; optionally holds a `Jump`.
- **Board** — N×N grid of `Cell`, plus setup logic to scatter jumps.
- **Game** — orchestrator: owns the board, the dice, and the turn-rotation of players.

---

## 4. The Critical Insight — Sequential Board, Not Zigzag

> [!warning] The #1 mistake engineers make on this problem In the real-world UI, Snake and Ladder boards are drawn in a **boustrophedon (zigzag)** layout — row 1 goes left→right (1–10), row 2 goes right→left (20→11), row 3 left→right again, and so on. Engineers see this rendering and assume the backend must model a zigzag traversal, then get stuck trying to compute "which direction does this row go."
> 
> **This is purely a UI/rendering concern.** From the game's logical perspective, movement is always strictly sequential: position 8 + roll of 3 = position 11, full stop — never "8 → 9 → 10 → then jump back across the row." The backend board is a plain flattened N×N matrix with no direction reversal at all. Conflating rendering layout with data-model layout is what turns a 30-minute problem into a 90-minute one.

**Worked example (10×10 board):** position 14 → `row = 14 / 10 = 1`, `col = 14 % 10 = 4` → cell at `board[1][4]`.

No zigzag correction, no row-parity check — just integer division and modulo.

---

## 5. Class Diagram

```mermaid
%%{init: {'themeVariables': {'fontSize': '16px'}}}%%
classDiagram
    class Game {
        -Board board
        -Dice dice
        -Deque~Player~ players
        +initializeGame(size, numSnakes, numLadders, diceCount, numPlayers)
        +startGame() Player
    }

    class Board {
        -int size
        -Cell[][] cells
        +Board(size)
        +addSnakesAndLadders(numSnakes, numLadders)
        +getCell(position) Cell
    }

    class Cell {
        -Jump jump
        +getJump() Jump
        +setJump(Jump jump)
    }

    class Jump {
        -int start
        -int end
        +Jump(start, end)
        +getStart() int
        +getEnd() int
    }

    class Player {
        -String id
        -int currentPosition
        +Player(id)
        +getCurrentPosition() int
        +setCurrentPosition(pos)
    }

    class Dice {
        -int diceCount
        +Dice(diceCount)
        +rollDice() int
    }

    Game "1" *-- "1" Board : owns
    Game "1" *-- "1" Dice : owns
    Game "1" o-- "2..n" Player : turn queue (Deque)
    Board "1" *-- "n*n" Cell : owns
    Cell "1" --> "0..1" Jump : may reference
```

> [!tldr] Reading this diagram Notice there is **no `Snake` class, no `Ladder` class, and no inheritance hierarchy under `Jump`.** `Jump` is a flat, standalone class with two `int` fields. That absence is deliberate — see §6.3.

---

## 6. Class-by-Class Design Rationale

### 6.1 Player

```java
class Player {
    private final String id;
    private int currentPosition;

    public Player(String id) {
        this.id = id;
        this.currentPosition = 0;
    }
    // getters/setters
}
```

Nothing exotic — an identity plus a mutable position bounded to `[0, boardSize² - 1]`. The interesting design decisions live entirely in the collection that _holds_ players (see §6.6).

### 6.2 Dice

```java
class Dice {
    private final int diceCount;

    public Dice(int diceCount) { this.diceCount = diceCount; }

    public int rollDice() {
        int total = 0;
        for (int i = 0; i < diceCount; i++) {
            total += ThreadLocalRandom.current().nextInt(1, 7); // 1..6 inclusive
        }
        return total;
    }
}
```

> [!tldr] WHY `diceCount` instead of hardcoding a single roll The requirement was explicitly "scalable to multiple dice." Baking a single `1–6` roll into the class would mean rewriting `Dice` the moment the interviewer asks for a two-dice variant. Parameterizing `diceCount` and looping is the same "configure once, extend without touching the class" instinct behind `Board`'s size parameter — a single die is just the `diceCount = 1` special case, not a separate code path.

### 6.3 Jump — the unification decision

This is the crux of the whole problem.

**The naive approach** (what most candidates do): create an abstract `Entity`/base class with `start`/`end`, then subclass `Snake extends Entity` and `Ladder extends Entity`. The `Game` (or `Board`) then holds two separate lists — `List<Snake>` and `List<Ladder>` — and on every dice roll, **iterates both lists** to check whether the player's new position matches any snake head or ladder foot.

**The better approach:** a single, direction-agnostic `Jump` class:

```java
class Jump {
    private final int start;
    private final int end;

    public Jump(int start, int end) {
        this.start = start;
        this.end = end;
    }
    // getters
}
```

> [!tldr] WHY one class instead of two From the player's point of view, a snake bite and a ladder climb are **the exact same operation**: "you are standing on a cell that has a jump attached — go to the jump's `end` position, whatever that position is." The player object doesn't need to know, and shouldn't care, whether `end` is numerically higher or lower than `start`. The _only_ structural difference between a snake and a ladder is which of `start`/`end` is larger — a **data-level distinction**, not a **type-level distinction**. Modeling it as a type hierarchy (`Snake`, `Ladder` subclassing `Entity`) introduces a class distinction the runtime logic never actually needs to branch on, which is the textbook sign that inheritance is being reached for reflexively rather than because behavior actually varies by subtype.
> 
> This mirrors the **composition-over-inheritance** principle from the Strategy Pattern and Parking Lot sessions: when the "variants" of a concept share 100% of their fields and 100% of their behavior, and differ only in _data values_, they are not variants at all — they're the same class with different constructor arguments.

**Concrete cost of the two-class approach:** every single dice roll now requires iterating `List<Snake>` and `List<Ladder>` (O(snakes + ladders) per turn) to find a match, instead of an O(1) lookup on the landed-on cell. That's not just inelegant — it's a real algorithmic regression that shows up under the "why is this design worse" line of questioning.

### 6.4 Cell

```java
class Cell {
    private Jump jump; // nullable — most cells have none
    // getter/setter
}
```

> [!tldr] WHY the jump lives on the Cell, not on a separate lookup list If `Jump` objects were stored in a flat `List<Jump>`, checking "does my new position have a jump" still requires a scan (or a secondary `Map<Integer, Jump>` you'd have to maintain in parallel with the list — redundant state). By storing the jump reference directly on the `Cell` that represents the _start_ position, the check becomes: compute the cell for the new position (O(1) via row/col math, §8) → read `cell.getJump()` → done. The board's 2D array _is_ the index; no auxiliary map is needed.

### 6.5 Board

```java
class Board {
    private final int size;
    private final Cell[][] cells;

    public Board(int size) {
        this.size = size;
        this.cells = new Cell[size][size];
        for (int r = 0; r < size; r++)
            for (int c = 0; c < size; c++)
                cells[r][c] = new Cell();
    }

    public Cell getCell(int position) {
        int row = position / size;
        int col = position % size;
        return cells[row][col];
    }

    public void addSnakesAndLadders(int numSnakes, int numLadders) {
        placeJumps(numSnakes, /* headHigherThanTail = */ true);
        placeJumps(numLadders, /* headHigherThanTail = */ false);
    }

    private void placeJumps(int count, boolean isSnake) {
        int placed = 0;
        while (placed < count) {
            int a = ThreadLocalRandom.current().nextInt(0, size * size);
            int b = ThreadLocalRandom.current().nextInt(0, size * size);
            boolean validDirection = isSnake ? (a > b) : (a < b);
            if (!validDirection) continue; // retry — see §11 for the risk this hides
            getCell(a).setJump(new Jump(a, b));
            placed++;
        }
    }
}
```

> [!tldr] WHY the direction check (`head > tail` for snakes, `start < end` for ladders) lives here and nowhere else This is the _only_ place in the entire system where "snake vs ladder" semantics matter at all. Once the `Jump(start, end)` object is constructed and attached to a cell, the distinction evaporates — the `Game`'s turn logic (§6.6) never asks "is this a snake or a ladder," it only asks "does this cell have a jump, and if so what's its `end`." Keeping the snake/ladder _naming_ confined to board setup, while keeping the runtime _data model_ unified, gives you the readability of named concepts during setup without paying for a type hierarchy at consumption time.

> [!bug] Cross-reference: Manager/Repository heuristic (from Parking Lot / Car Rental sessions) Applying the established three-question checklist — _shared collection with multiple callers? cross-instance state dependency? independently changing membership?_ — `Board.addSnakesAndLadders()` is arguably doing more than a pure data-holder should. It's business logic (randomized placement with retry-until-valid) bolted onto what is otherwise a structural/repository-shaped class (a grid of cells). A cleaner split extracts this into a `BoardInitializer` (or `RandomJumpPlacementStrategy`) collaborator that `Board` delegates to, keeping `Board` itself as a pure structural holder. This also opens a **Strategy Pattern** extension point — a `JumpPlacementStrategy` interface lets you swap "fully random" for "difficulty-curve-aware" placement without touching `Board` at all, the same pattern already used for `PricingStrategy` in Car Rental and `BillingStrategy` elsewhere in this series.

### 6.6 Game — the orchestrator

```java
class Game {
    private final Board board;
    private final Dice dice;
    private final Deque<Player> players;

    public void initializeGame(int size, int numSnakes, int numLadders,
                                int diceCount, int numPlayers) {
        this.board = new Board(size);
        board.addSnakesAndLadders(numSnakes, numLadders);
        this.dice = new Dice(diceCount);
        this.players = new ArrayDeque<>();
        for (int i = 0; i < numPlayers; i++) {
            players.addLast(new Player("player-" + i));
        }
    }

    public Player startGame() {
        while (true) {
            Player current = players.pollFirst();
            int roll = dice.rollDice();
            int newPosition = current.getCurrentPosition() + roll;

            Cell cell = board.getCell(newPosition);
            if (cell.getJump() != null && cell.getJump().getStart() == newPosition) {
                newPosition = cell.getJump().getEnd();
            }
            current.setCurrentPosition(newPosition);
            players.addLast(current);

            if (newPosition >= board.size() * board.size()) {
                return current; // winner
            }
        }
    }
}
```

> [!tldr] WHY a `Deque<Player>` instead of an index-based rotation (`i % numPlayers`) Turn rotation needs exactly two operations, repeatedly: "remove whoever is at the front" and "put them back at the end." A `Deque` gives both in O(1) with `pollFirst()`/`addLast()`, and — crucially — it stays correct if players are added or removed mid-game (a player quitting, a new player joining a lobby-style match), which an index-modulo scheme handles far more awkwardly. This is the same "pick the collection whose native operations match your access pattern" instinct behind using a `ConcurrentMap` in Car Rental's vehicle registry or a min-heap for pending elevator requests — the data structure choice isn't arbitrary, it's derived directly from the operations you need.

---

## 7. Sequence Diagram — A Single Turn (with a jump)

```mermaid
%%{init: {'themeVariables': {'fontSize': '16px'}}}%%
sequenceDiagram
    actor Client
    participant Game
    participant Players as Deque~Player~
    participant Dice
    participant Board
    participant Cell
    participant Player

    Client->>Game: startGame()
    loop until a player wins
        Game->>Players: pollFirst()
        Players-->>Game: currentPlayer
        Game->>Dice: rollDice()
        Dice-->>Game: steps
        Game->>Player: getCurrentPosition()
        Player-->>Game: oldPosition
        Note over Game: newPosition = oldPosition + steps
        Game->>Board: getCell(newPosition)
        Board-->>Game: cell
        Game->>Cell: getJump()
        Cell-->>Game: jump (nullable)
        alt jump != null and jump.start == newPosition
            Note over Game: newPosition = jump.end
        end
        Game->>Player: setCurrentPosition(newPosition)
        Game->>Players: addLast(currentPlayer)
        alt newPosition >= boardSize²
            Game-->>Client: return currentPlayer as winner
        end
    end
```

---

## 8. Board Indexing Math

For an N×N board flattened into linear positions `0` to `N²-1`:

```
row = position / N
col = position % N
```

**Worked examples (N = 10):**

- Position 11 → `row = 11/10 = 1`, `col = 11%10 = 1` → `cells[1][1]`
- Position 53 → `row = 53/10 = 5`, `col = 53%10 = 3` → `cells[5][3]`
- Position 80 → `row = 80/10 = 8`, `col = 80%10 = 0` → `cells[8][0]`

> [!tldr] WHY this is the entire "algorithm" — no traversal needed Because movement is sequential (§4), there is never a need to walk from one cell to the next. Any position converts directly to a `(row, col)` pair in constant time, and any `(row, col)` pair converts back to a position the same way. The board is functionally a 1D array wearing a 2D array's clothing for readability.

---

## 9. Randomized Snake/Ladder Placement Algorithm

```
placeJumps(count, isSnake):
    placed = 0
    while placed < count:
        a = random(0, boardSize² - 1)
        b = random(0, boardSize² - 1)
        if isSnake:
            if a <= b: continue      # snake head must be higher than tail
        else:
            if a >= b: continue      # ladder start must be lower than end
        cell = board.getCell(a)
        cell.setJump(new Jump(a, b))
        placed += 1
```

The rejection-sampling (`continue` on invalid direction) is simple but has correctness gaps — flagged explicitly in §11.

---

## 10. Game Loop (plain-language walkthrough)

1. Pop the front player off the deque; they get the current turn.
2. Roll the dice (sum across `diceCount` individual d6 rolls).
3. Compute `candidatePosition = currentPosition + roll`.
4. Look up the `Cell` at `candidatePosition` via row/col math.
5. If that cell has a `Jump` whose `start` matches `candidatePosition`, override the destination with `jump.end` — a single check, no branching on snake-vs-ladder.
6. Update the player's position and push them to the back of the deque.
7. If the resulting position has reached or passed the final cell, declare that player the winner and stop; otherwise, loop.

---

## 11. Engineering Critique — Gaps, Anti-Patterns, Production-Readiness

> [!bug] Bounds bug: jump lookup can read out-of-bounds before the win check The turn logic computes `candidatePosition` and immediately calls `board.getCell(candidatePosition)` _before_ checking whether that position has already exceeded the board. On a 10×10 board, a player at position 98 rolling a 5 produces `candidatePosition = 103`, which is out of the `[0][0]`–`[9][9]` array — `getCell()` as written would throw an `ArrayIndexOutOfBoundsException` rather than gracefully resolving to a win. **Fix:** check `candidatePosition >= boardSize²` _before_ doing the cell/jump lookup, not after. This ordering bug is easy to miss because it only manifests near the end of the board, which is exactly the kind of edge case interviewers probe for.

> [!bug] Ambiguous win rule: overshoot vs. exact-landing The design as described treats `position >= boardSize²` as a win — meaning a player who overshoots the final cell still wins immediately. Many real-world rule variants require an **exact** roll to land on the final cell, with overshoots leaving the player in place. This is a genuine business-rule ambiguity that should be surfaced as a clarifying question up front (alongside the five in §2), not assumed silently — the "obvious" choice quietly encodes a house-rule decision.

> [!bug] No collision/overlap validation between jumps `placeJumps()` only validates _direction_ (head > tail for a snake, start < end for a ladder) — it never checks whether the randomly chosen `start` cell already has a jump assigned (silently overwriting a previously placed snake/ladder), nor whether one jump's `end` lands exactly on another jump's `start` (creating an un-intended chained jump). For a sparse 10×10 board with a handful of snakes/ladders this rarely surfaces, but it's a latent correctness gap that gets worse as `numSnakes + numLadders` approaches `boardSize²`, and in the worst case (board saturated with requested jumps) the `while (placed < count)` rejection loop can spin indefinitely with no termination guarantee.

> [!bug] `Board` mixes structural and business-logic responsibilities Covered in §6.5 — `addSnakesAndLadders()` embeds a randomized-placement algorithm inside what should be a pure grid/repository class. Extracting a `JumpPlacementStrategy` collaborator (Strategy Pattern, consistent with `BillingStrategy`/`PricingStrategy` elsewhere in this series) both fixes the manager/repository blur and makes placement logic independently testable and swappable.

> [!bug] No `Optional` on `Board.getCell()` Per the `Optional`-return preference established in the Car Rental session (use when a lookup can legitimately return nothing), `getCell()` is a candidate for returning `Optional<Cell>` if position validity isn't guaranteed by the caller — though given the bounds-bug above, the more correct fix is preventing invalid positions from reaching this method at all rather than making the method defensive after the fact.

> [!bug] Dice is a concrete class with no extension seam One well-known variant of this problem (seen across multiple public LLD writeups on this exact question) asks for a "crooked" or weighted die that favors even numbers over odd ones. As written, `Dice.rollDice()` hardcodes uniform `1–6` randomness with no seam to swap in alternate roll distributions. Applying the same composition-over-inheritance instinct used for `Jump` and for pricing strategies elsewhere: extract a `DiceRollStrategy` interface (`FairRollStrategy`, `WeightedRollStrategy`) that `Dice` delegates to, rather than hardcoding the distribution inside the class. This is a strong "how would you extend this" follow-up to have a ready answer for.

> [!bug] No thread-safety story (contrast with Car Rental) This design assumes a single-threaded, strictly turn-based game loop — reasonable for the stated problem, but worth stating explicitly rather than leaving implicit. Unlike the Car Rental system (`volatile`, `ConcurrentMap`, per-vehicle locking for concurrent booking attempts), Snake and Ladder has no concurrent-access requirement in its stated scope; if extended to support concurrent lobbies or spectator reads of `Player.currentPosition` from a separate thread, the same visibility/atomicity considerations from that session would re-apply.

---

## 12. Anti-Pattern Comparison — What Most Candidates Get Wrong

|Anti-pattern|Why it happens|Cost|
|---|---|---|
|Separate `Snake`/`Ladder` classes (often under a common `Entity` base)|Reflexive "model every noun in the problem statement as a class" instinct|Requires scanning two lists on every single dice roll (O(snakes+ladders) per turn) instead of an O(1) cell lookup; adds an inheritance hierarchy with zero behavioral variance between subtypes|
|Treating the board as a zigzag matrix|Confusing the UI's boustrophedon rendering with the underlying data model|Turns a two-line `row = pos/N, col = pos%N` calculation into convoluted direction-flipping logic, and is the single most common reason candidates run out of time on this problem|

