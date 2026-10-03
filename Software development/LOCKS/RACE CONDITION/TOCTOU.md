
> [!tldr] TOCTOU (Time of Check to Time of Use) race condition is a software security flaw that happens when a program checks a resource's state and later acts on it, leaving a tiny time gap where an attacker can change that state

How TOCTOU Works

- **Time of Check:** The program verifies a condition, such as checking if a user has file permissions or if a bank account has enough balance. 

- **The Gap:** A brief window of time passes before the program actually uses or modifies the resource.

- **Time of Use:** The program performs the action based on the old check, assuming nothing changed.

- **The Exploit:** An attacker alters the resource during the gap (e.g., swapping a file for a malicious symbolic link), meaning the action runs on an unsafe state.

Real-World Risks

- **Privilege Escalation:** Low-level users trick admin-level programs into overwriting protected system files.

- **Bypassing Security:** Multiple concurrent web requests sneak past balance or authentication checks before the system updates its memory.

- **Data Corruption:** Parallel processes modify shared files or storage space simultaneously.

How to Prevent It

- **Make Operations Atomic:** Combine the check and the action into a single, indivisible step managed by the operating system or database.

- **Use Safe APIs:** Avoid separate preliminary checks like `File.Exists()` before opening a file; instead, attempt the operation directly and handle errors via exceptions.

- **Lock Resources:** Apply proper locking mechanisms or synchronization when sharing mutable state across threads