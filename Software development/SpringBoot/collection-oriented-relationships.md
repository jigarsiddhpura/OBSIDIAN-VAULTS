
In JPA, **collection-oriented relationships** are ==associations where one entity is linked to a **group (collection)** of other entities==. In your Java code, these are represented using Java Collections like `List`, `Set`, or `Map`.

They correspond to **`@OneToMany`** and **`@ManyToMany`** annotations.

---

Example: Author and Books

An **Author** can write many **Books**. This is a classic **One-to-Many** collection-oriented relationship.

1. The Parent Entity (Holds the Collection)

The `Author` class holds a `List` of books. Because this is a collection, JPA defaults to **lazy loading** it.

```java
@Entity
public class Author {
    @Id
    private Long id;
    private String name;

    // This is the collection-oriented relationship
    @OneToMany(mappedBy = "author", fetch = FetchType.LAZY)
    private List<Book> books = new ArrayList<>(); 
    
    // Getters and setters
}
```

2. The Child Entity

The `Book` class points back to a single author.

```java
@Entity
public class Book {
    @Id
    private Long id;
    private String title;

    @ManyToOne
    private Author author; 
    
    // Getters and setters
}
```

Use code with caution.

How it behaves with Lazy Loading

When you fetch the **Author** from the database, the `books` list is not filled with real book data yet. Instead, JPA puts a **Proxy Collection** there. The database is only queried for the books when you explicitly call a method on that collection, like `author.getBooks().size()` or loop through them.