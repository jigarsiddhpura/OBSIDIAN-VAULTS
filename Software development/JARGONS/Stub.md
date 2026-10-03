
> [!tldr] a piece of code that acts as a **stand-in or substitute** for another program or service that isn't locally available.

## 🌟 Its Significance

- **Simplifies Network Coding:** It tricks your local application into thinking a remote service (running on a completely different computer across the world) is right there inside your own computer. You can write normal code without worrying about complex network protocols, sockets, or data encryption.
- **Allows Parallel Development & Testing:** In testing, if the real database or external API isn't built yet, developers use a "mock stub." This dummy stub returns fake, pre-programmed data so teams can test their code without waiting for the actual system to be ready.
