package DesignDataStructures;

public class MyHashMap<K, V> {
    public static final int INITIAL_SIZE = 1 << 4; // 16
    public static final int MAXIMUM_CAPACITY = 1 << 30; // 1,073,741,824
    // 30 because we want to avoid integer overflow when calculating the next size (size * 2)
    // int is 32 bits, 1 is sign bit, so we have 31 bits left for the size

    class Entry<K, V> {
        K key;
        V value;
        Entry<K, V> next;

        Entry(K key, V value) {
            this.key = key;
            this.value = value;
        }

        public K getKey() {
            return key;
        }
        public void setKey(K key) {
            this.key = key;
        }
        public V getValue() {
            return value;
        }       
        public void setValue(V value) {
            this.value = value;
        }
    }

    Entry<K, V>[] hashTable;

    MyHashMap() {
        hashTable = new Entry[INITIAL_SIZE];
    }

    MyHashMap(int capacity) {
        int tableSize = tableSizeFor(capacity);
        hashTable = new Entry[tableSize];
    }

    private final int tableSizeFor(int cap) {
        int n = cap - 1;
        n |= n >>> 1;
        n |= n >>> 2;
        n |= n >>> 4;
        n |= n >>> 8;
        n |= n >>> 16;
        return (n < 0) ? 1 : (n >= MAXIMUM_CAPACITY) ? MAXIMUM_CAPACITY : n + 1;    
    }

    public void put(K key, V value) {
        int index = key.hashCode() % hashTable.length;
        // int index = key.hashCode() & (hashTable.length - 1); // This is a more efficient way to calculate the index.
        Entry node = hashTable[index];

        if (node == null) {
            hashTable[index] = new Entry(key, value);
        } else {
            Entry prev = null;
            while (node != null) {
                if (node.key.equals(key)) {
                    node.value = value;
                    return;
                }
                prev = node;
                node = node.next;
            }
            prev.next = new Entry(key, value);
        }
    }

    public V get(K key) {
        int index = key.hashCode() % hashTable.length;
        Entry node = hashTable[index];

        while(node != null) {
            if (node.key.equals(key)) {
                return (V) node.value;
            }
        }
        return null;
    }

    public static void main(String[] args) {
        MyHashMap<Integer, String> map = new MyHashMap<>(7);
        map.put(1, "One");
        map.put(2, "Two");
        map.put(3, "Three");

        System.out.println(map.get(1)); // Output: One
        System.out.println(map.get(2)); // Output: Two
        System.out.println(map.get(3)); // Output: Three
        System.out.println(map.get(4)); // Output: null
    }


}
