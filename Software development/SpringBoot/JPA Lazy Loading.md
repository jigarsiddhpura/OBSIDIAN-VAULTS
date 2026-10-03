
#JPA


> [!abstract] Lazy-loaded entities are related database objects that are **not retrieved** from the database until they are explicitly accessed in application code.

By default, [[Spring Data JPA]] uses `FetchType.LAZY` for [collection-oriented relationships](collection-oriented-relationships.md) 
(`@OneToMany`, `@ManyToMany`). This strategy defers database overhead, ensuring only the exact data needed gets loaded.

## How It Works Under the Hood

When a parent *(Entity class that owns the relationship)* entity is loaded from the database, JPA (via its underlying provider, e.g. Hibernate) does **not** populate its lazy-loaded fields with actual data. Instead, it injects a **Proxy Object**.

```
1. Fetch Parent   --->  Database returns Parent + a Proxy for the Child.
2. Call .getChild() --->  App interacts with the Proxy (still no DB call).
3. Call .getName()  --->  Proxy triggers a new SQL query to populate the Child data.
```

- **The Proxy** — a dynamically generated subclass of the entity that holds the database ID and a reference to the active database session.
- **The Trigger** — the moment a method is invoked on this proxy (a getter, or `.size()` on a collection), it transparently executes a new SQL query to fetch the real data.

## LAZY vs. EAGER Loading

|Feature|`FetchType.LAZY`|`FetchType.EAGER`|
|---|---|---|
|When is data loaded?|On-demand (only when accessed)|Immediately (along with parent entity)|
|Initial query structure|Simple `SELECT` targeting only the parent table|Heavy `LEFT JOIN` or multiple automated queries|
|Memory consumption|Low — only keeps required objects in memory|High — loads the entire object graph|
|Default in JPA|`@OneToMany`, `@ManyToMany`|`@ManyToOne`, `@OneToOne`|

## Common Pitfalls

### 1. `LazyInitializationException`

The proxy needs an open connection to the database to fetch data. If a lazy property is accessed **outside** of a transactional boundary (e.g., in the controller layer after the service layer has finished), JPA throws this runtime exception.

> [!warning] Fix Access lazy fields within a `@Transactional` block.

### 2. The N+1 Query Problem

Looping through 100 parent entities and accessing a lazy child property on each triggers:

- 1 initial query to load the parents
- **100 additional queries** — one per child

This heavily degrades database performance.

## How to Fix the N+1 Problem

When the child data is definitely needed, override the lazy behavior with `JOIN FETCH` in a JPQL/HQL query:

```java
// Forces JPA to fetch both Parent and Children in a single SQL JOIN query
@Query("SELECT p FROM Parent p JOIN FETCH p.children WHERE p.id = :id")
Parent findParentWithChildren(@Param("id") Long id);
```
