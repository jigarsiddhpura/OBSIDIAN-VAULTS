

> [!tldr] check-and-update logic in a single method that only **one thread can execute at a time**, within one JVM/process — a lightweight, in-memory form of [[Pessimistic Lock]]

## How it works

In Java, marking a method `synchronized` makes the executing thread acquire a lock on the object (or class, if static) before entering, and release it on exit. Any other thread calling the same synchronized method **on the same object** blocks until the lock is free.

```java
public synchronized boolean reserveVehicle(String vehicleId) {
    Vehicle v = findVehicle(vehicleId);
    if (v.getStatus() != VehicleStatus.ACTIVE) {
        return false; // already taken
    }
    v.setStatus(VehicleStatus.INACTIVE); // check + flip happen atomically
    return true;
}
```

The key idea: **the "check" and the "flip" happen as one indivisible unit.** No other thread can sneak in between the `if` check and the `setStatus` call.

## Why this matters here

Without `synchronized`, two threads could both read `status == ACTIVE` at the same instant (before either has written `INACTIVE`), and both would proceed to create a reservation — a classic **race condition / lost update**. Wrapping the check-and-flip in one synchronized method closes that window entirely.

## Trade-offs

- ✅ Simple — no external locking infrastructure (DB row locks, distributed locks) needed.
- ✅ Correct within a single process.
- ❌ Only works within **one JVM/process** — useless the moment you scale to multiple app servers, since each has its own independent lock.
- ❌ Coarse-grained if applied carelessly (e.g. synchronizing on the whole `VehicleInventoryManagement` object blocks _all_ vehicles' reservations, not just the one being booked — a performance bottleneck).
- ❌ Doesn't persist across restarts or protect the actual database row from concurrent writes by other means (e.g. a direct SQL update bypassing this method).

## When to use

- Single-instance / early-stage systems, or as a stop-gap within one process.
- Guarding in-memory data structures (like an in-memory `List<Vehicle>` in an LLD interview design) where DB-level locking isn't in scope.
- **Not** sufficient once the system is horizontally scaled — at that point you need [[Pessimistic Lock]] (DB-level) or [[Optimistic Lock]] instead.

## Example — vehicle reservation

`VehicleInventoryManagement.reserveVehicle(vehicleId)` is marked `synchronized`. Two threads calling it for the same vehicle at the same time: one enters, checks `ACTIVE`, flips to `INACTIVE`, exits. The second thread was blocked at the method boundary the whole time — when it finally enters, it correctly sees `INACTIVE` and returns `false`.
