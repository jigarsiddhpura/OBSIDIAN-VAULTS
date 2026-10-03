
#distributed-systems #rmi #gRPC

> [!tldr] A field guide to stubs, RMI, gRPC, streaming, and why the industry moved from one to the other. Written to be read top-to-bottom, but each `##` section stands on its own if you're jumping in mid-way.


## 1. What is a Stub? (The Foundation)

Before touching RMI or gRPC, you need to be solid on **[[Stub | stubs]]**, because both technologies are built entirely on this one idea.

> **A stub is a local stand-in for something that isn't actually local.**

Think of a TV remote: pressing the volume button doesn't change anything inside the remote. It packages your command and fires it at the TV, which does the real work. The remote is the **stub**. The TV is the **real service**.

### Why stubs matter (two separate reasons — don't conflate them)

1. **Hides network complexity from your business logic.** Your code calls `paymentGateway.processPayment(amount)` and it _looks_ like a normal method call. Underneath, sockets, serialization, and network I/O are happening — but your calling code doesn't know or care.
2. **Enables parallel development & testing.** If the real payment service, database, or downstream API isn't built yet, you write a _stub_ implementation that returns hardcoded fake data. Your team can build and test against the interface without waiting on the real thing.

### Code example — a testing stub (Java)

This is the "fake dependency for testing" flavor of stub, not a network stub — but it's the same core idea: **something that implements a contract without doing the real work.**

```java
// The contract both the real service and the stub must honor
public interface PaymentGateway {
    boolean processPayment(double amount);
}
```

```java
// The Stub — no network call, no real money, just a fast fake response
public class StubPaymentGateway implements PaymentGateway {
    @Override
    public boolean processPayment(double amount) {
        return true;
    }
}
```

```java
// Business logic — doesn't know or care if it's talking to real or fake
public class OrderService {
    private final PaymentGateway paymentGateway;

    public OrderService(PaymentGateway paymentGateway) { // constructor injection
        this.paymentGateway = paymentGateway;
    }

    public String placeOrder(double totalAmount) {
        boolean success = paymentGateway.processPayment(totalAmount);
        return success ? "Order placed successfully!" : "Payment failed.";
    }
}
```

```java
public class Main {
    public static void main(String[] args) {
        PaymentGateway fakePayment = new StubPaymentGateway();
        OrderService orderService = new OrderService(fakePayment);
        System.out.println(orderService.placeOrder(49.99)); // Order placed successfully!
    }
}
```

**Architect's take:** this is basic dependency injection + test doubles — nothing new to a Spring Boot engineer. What _is_ worth internalizing is that RMI and gRPC stubs are the exact same pattern, just applied across a **network boundary** instead of across a test boundary. Once you see that, both frameworks stop feeling exotic.

---

## 2. Java RMI — the "same building, same hardware" model

RMI (**R**emote **M**ethod **I**nvocation) is Java's original, JVM-only answer to "call a method on another machine."

### How it works

- Client calls a method on a **stub** object.
- The stub **marshals** (serializes) the arguments into a byte stream.
- Data travels over **JRMP** (Java Remote Method Protocol), which rides on top of TCP.
- On the server, a **skeleton**/remote object unpacks the call, runs the real method, and sends the result back.
- Serialization uses plain **Java Object Serialization** — heavyweight, and Java-only.

### Text diagram — RMI request flow

```mermaid
sequenceDiagram
    participant C as Client Code
    participant S as RMI Stub (proxy)
    participant N as Network (JRMP over TCP)
    participant K as Skeleton (server side)
    participant R as Real Remote Object

    C->>S: userStub.getUserInfo(42)
    S->>S: Marshal args (Java Serialization)
    S->>N: Send byte stream
    N->>K: Deliver byte stream
    K->>K: Unmarshal args
    K->>R: Invoke real getUserInfo(42)
    R-->>K: Return result
    K-->>N: Marshal + send result
    N-->>S: Deliver byte stream
    S-->>C: Return deserialized result
```

### Code — RMI contract + client

```java
import java.rmi.Remote;
import java.rmi.RemoteException;

// The stub contract — MUST extend java.rmi.Remote
public interface UserService extends Remote {
    // Every method must declare RemoteException — the network can always fail
    String getUserInfo(int userId) throws RemoteException;
}
```

```java
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class RmiClient {
    public static void main(String[] args) throws Exception {
        Registry registry = LocateRegistry.getRegistry("localhost", 1099);

        // This lookup returns the Stub object under the hood
        UserService userStub = (UserService) registry.lookup("UserService");

        // Looks local, but this call is serialized over TCP (JRMP)
        String result = userStub.getUserInfo(42);
        System.out.println(result);
    }
}
```

### The hard limitation

**Both client and server must be JVMs.** RMI's stub is generated straight from a Java interface and depends on Java-native serialization — a Python or Go process simply cannot participate.

### Where RMI still lives today (real world)

- **Enterprise legacy software** — banks, insurance, airline reservation systems built in the 2000s on pure Java stacks. Still running, still maintained, rarely touched.
- **Java EE / Jakarta EE + EJB** — older enterprise apps calling business logic sitting on a separate app server (JBoss, WebSphere) use RMI concepts under the hood.
- **Desktop Java tooling** — internal network-management tools where client and server are both guaranteed to be JVMs.

> **Analogy:** RMI is like an office intercom system. Excellent — as long as everyone is in the same building, on the same hardware.

---

## 3. gRPC — the polyglot, HTTP/2-native successor

gRPC (Google Remote Procedure Call) solves the exact same "call a remote method like a local one" problem, but is built to work **across languages** and **at internet/cloud scale**.

### How it works

1. You define your service + message shapes in a **`.proto`** file (a neutral, language-agnostic schema).
2. The **`protoc`** compiler generates client stub code _and_ server-side interface code, in whatever languages you need (Java, Go, Python, C++, JS...).
3. Communication runs over **HTTP/2**, which gives you multiplexing and native streaming.
4. Data is serialized using **Protocol Buffers** — compact binary, not JSON/text.

### Text diagram — gRPC request flow

```mermaid
sequenceDiagram
    participant C as Client Code (Java)
    participant S as gRPC Stub (generated)
    participant N as Network (HTTP/2)
    participant Srv as gRPC Server (any language)
    participant R as Real Service Logic

    C->>S: blockingStub.getUserInfo(request)
    S->>S: Serialize to Protobuf binary
    S->>N: Send as HTTP/2 frame on a stream
    N->>Srv: Deliver frame
    Srv->>Srv: Deserialize Protobuf
    Srv->>R: Invoke real getUserInfo()
    R-->>Srv: Return result
    Srv-->>N: Serialize + send back
    N-->>S: Deliver frame
    S-->>C: Deserialized UserResponse object
```

### Code — `.proto` contract

```protobuf
syntax = "proto3";

option java_package = "com.example.grpc";
option java_multiple_files = true;

service UserService {
  rpc GetUserInfo (UserRequest) returns (UserResponse);
}

message UserRequest {
  int32 user_id = 1;
}

message UserResponse {
  string info = 1;
}
```

### Code — generated stub usage (Java client)

```java
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import com.example.grpc.UserServiceGrpc;
import com.example.grpc.UserRequest;
import com.example.grpc.UserResponse;

public class GrpcClient {
    public static void main(String[] args) {
        // Open the HTTP/2 channel
        ManagedChannel channel = ManagedChannelBuilder
                .forAddress("localhost", 8080)
                .usePlaintext()
                .build();

        // Blocking (synchronous) stub
        UserServiceGrpc.UserServiceBlockingStub blockingStub =
                UserServiceGrpc.newBlockingStub(channel);

        UserRequest request = UserRequest.newBuilder().setUserId(42).build();
        UserResponse response = blockingStub.getUserInfo(request);

        System.out.println(response.getInfo());
        channel.shutdown();
    }
}
```

### Types of gRPC stubs — pick based on threading needs

|Stub type|Behavior|When you'd use it|
|---|---|---|
|**Blocking stub**|Synchronous — caller waits for response|Simple request/response, low concurrency needs|
|**Async stub**|Non-blocking, callback-driven|Streaming data, high-throughput services|
|**Future stub**|Returns a `ListenableFuture`|Chain calls, poll for result later, fits reactive pipelines|

**Architect's note for a Spring Boot dev:** the Blocking stub is the one you'll reach for 90% of the time in a typical Spring service-to-service call — mentally map it to a `RestTemplate`/`WebClient.block()` call. Async/Future stubs are the ones you reach for when you're building the streaming or reactive (WebFlux-style) parts of a system.

---

## 4. RMI vs gRPC — side-by-side

|Feature|Java RMI Stubs|gRPC Stubs|
|---|---|---|
|Language support|Strictly Java-to-Java|Polyglot (Java, C++, Python, Go, etc.)|
|Generation method|`rmic` compiler / dynamic JVM generation|`protoc` compiler from `.proto` file|
|Communication protocol|JRMP over TCP|HTTP/2 (multiplexing + streaming)|
|Data serialization|Java Object Serialization (heavyweight)|Protocol Buffers (binary, lightweight, fast)|
|Stub types|One standard proxy stub|Blocking, Async, Future stubs|
|Method signatures|Normal Java args/return types|Always a single compiled message in, message out|
|Error handling|`RemoteException` on every method|`StatusRuntimeException` / stream observers|
|Under the hood|Converts objects → Java byte streams (non-Java systems can't read it)|Converts objects → compressed Protobuf binary over HTTP/2|

> **Analogy that sums it up:** RMI is an office intercom — great inside one building, same hardware. gRPC is WhatsApp — works globally, across devices, networks, and operating systems.

---

## 5. gRPC in production — how Netflix, Uber, and Dropbox actually use it

A single user action (open app, tap "book ride", upload file) triggers a cascade of **backend-to-backend** microservice calls. REST/JSON is too slow and too loose at this scale, so all three lean on gRPC for internal communication.

### Netflix — throughput & resilience

- **Use case:** building your personalized homepage on login.
- Edge gateway fans out to `RecommendationEngine`, `HistoryService`, `ProfileManager`, `VideoMetadataService` concurrently.
- **Why gRPC:**
    - Protobuf shrinks payloads — up to ~70% smaller than JSON.
    - **Deadlines propagate automatically** across every stub in the call chain. If `RecommendationEngine` is slow, the stub drops the request early instead of wasting resources on data the user has already scrolled past.
    - Tracing tokens ride in gRPC metadata, so engineers can trace a request across hundreds of internal stubs.

### Uber — polyglot + real-time streaming

- **Use case:** booking and live-tracking a ride.
- Mobile app → Edge Gateway → gRPC calls fan out across `MatchingService` (Go), `PricingEngine` (Java), `DriverLocationService` (Node/Python).
- **Why gRPC:**
    - **Bidirectional streaming** over HTTP/2 — the driver's location updates flow over one persistent stream instead of opening a new connection every 5 meters of movement.
    - Reported real numbers after migrating core trip-processing off text protocols: **~35% CPU reduction**, **P99 tail latency cut ~40%**.
    - Go, Java, and Python services all compile from the _same_ `.proto` contract — zero hand-written translation code between languages.

### Dropbox — high-volume file sync ("Courier")

- **Use case:** uploading a large file, which gets chunked before upload.
- Upload hits the storage front-end → gRPC calls to `BlockManagement`, `MetadataRegistry`, `NotificationService`.
- **Why gRPC:**
    - Dropbox built their own internal framework, **Courier**, on top of open-source gRPC — wired into their own auth, service discovery, and metrics.
    - **HTTP/2 multiplexing** lets file chunk uploads and directory-listing reads share a single TCP connection without blocking each other.

### Quick comparison

|Company|Core gRPC superpower used|Primary payoff|
|---|---|---|
|Netflix|Payload compression + context tracing|Fast UI population, lower infra cost|
|Uber|Bidirectional streaming + polyglot stubs|Sub-second latency tracking moving drivers|
|Dropbox|HTTP/2 multiplexing + custom framework (Courier)|Non-blocking file-chunk uploads|

---

## 6. Deep dive: why bidirectional streaming needs gRPC (not just "any persistent connection")

A very fair architect-level pushback is: _"Couldn't I get the same result with WebSockets, or by just holding a pool of TCP connections open myself?"_ Yes — but each alternative has a specific, scale-breaking cost.

### gRPC vs WebSockets

| Concern                                     | WebSockets                                                                                                               | gRPC (HTTP/2)                                        |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------- |
| Connections needed for N concurrent streams | One dedicated TCP connection per [[RMI & gRPC#7. Active Connection vs. Active Stream — don't conflate these \| streams]] | Many streams multiplexed over **one** TCP connection |
| Data format                                 | Raw text/binary, no schema                                                                                               | Protobuf — compact binary, schema-enforced           |
| Contract safety                             | None — backend can change shape and silently break frontend                                                              | `.proto` enforces a strict, versioned contract       |
| CPU / battery cost                          | Higher (no compression standard)                                                                                         | Lower (compact binary payloads)                      |

### gRPC vs Server-Sent Events (SSE)

SSE is **one-way only** (server → client). Uber needs the driver's phone to push coordinates _up_ constantly while also receiving updates _down_ — SSE can't do that natively; you'd need to bolt on separate HTTP POSTs, doubling the overhead.

### gRPC vs REST long-polling

Long-polling means the client keeps asking "any updates? any updates?" on a loop. Every single ask pays a full HTTP header + TLS handshake tax. At millions of concurrent trips, that tax alone can crash backend infra.

### Comparison table

|Feature|gRPC (HTTP/2)|WebSockets|REST long-polling|
|---|---|---|---|
|Connection type|Persistent, single TCP|Persistent, single TCP|Repeatedly opens/closes|
|Stream direction|Truly bidirectional|Truly bidirectional|Uni-directional / request-response|
|Multiplexing|Yes — many streams, one connection|No — one stream per connection|No|
|Data format|Compact binary (Protobuf)|Text / raw binary|Heavy text (JSON)|

### "But couldn't I just maintain a raw TCP connection pool myself?"

Technically yes — and Uber _did_ start this way. But at millions-of-users scale, three problems appear that gRPC solves natively:

1. **Head-of-line blocking.** A raw connection handles one request/response at a time. If a heavy diagnostic-log upload is on the wire and an emergency signal needs to go out _right now_, it has to wait its turn — unless you spin up a new connection. gRPC's HTTP/2 multiplexing splits data into frames so the emergency signal doesn't wait behind the heavy payload, even on the same TCP connection.
2. **Idle-connection scale cost.** Millions of drivers/riders online = millions of open sockets, chewing server memory, and firewalls that kill "idle" connections anyway. gRPC uses built-in HTTP/2 **PING/PONG** keep-alive frames (protocol-level, near-zero overhead) to keep connections alive cheaply.
3. **Routing is manual with raw TCP.** A raw socket only understands bytes — you'd have to hand-write logic to figure out which bytes go to which microservice. gRPC stubs route automatically via generated, strongly-typed paths (e.g. `/DriverLocationService/UpdateCoordinates`).

> **Important clarification:** multiplexing does **not** mean "one request delivered to multiple microservices at once." It means **multiple independent requests, each destined for a different microservice, travel concurrently down one shared TCP connection** — each in its own virtual stream, tagged with its own path (e.g. `/MappingService/Update`, `/ChatService/SendMessage`).

---

## 7. Active Connection vs. Active Stream — don't conflate these

This distinction trips people up constantly, so it's worth its own section.

> **An active connection is the physical highway. An active stream is one car driving on it.**

### Office building analogy

- **Active connection** = the physical fiber-optic cable plugged into the building. Stays connected 24/7.
- **Active stream** = individual employees using that same cable at once — one on a Zoom call, one downloading a file, one reading an article. All share the _one_ connection but run independent, active streams inside it.

### Technical example — Uber driver app

1. **Connection:** app opens → one TCP connection is established with Uber's servers, secured with a TLS handshake. It stays open the whole shift.
2. **Streams inside that one connection**, running concurrently:
    - Stream #1 — GPS location pushed up every second.
    - Stream #2 — bidirectional chat channel, ready if a rider texts.
    - Stream #3 — a temporary stream that spins up just to calculate surge pricing.

### Text diagram

```mermaid
graph TD
    A["TCP Connection (one per driver device)"] --> S1["Stream 1: Location updates (continuous)"]
    A --> S2["Stream 2: Chat messages (bidirectional)"]
    A --> S3["Stream 3: Fare/surge calc (temporary)"]

    style A fill:#2b6cb0,color:#fff
    style S1 fill:#2f855a,color:#fff
    style S2 fill:#2f855a,color:#fff
    style S3 fill:#2f855a,color:#fff
```

### Direct comparison

|Feature|Active Connection|Active Stream|
|---|---|---|
|What it is|Real physical TCP socket bound to an IP|Logical/virtual channel inside a TCP connection|
|Resource cost|Heavy — memory, open port, TLS handshake|Lightweight — just a tagged identifier|
|Lifecycle|Hours/days, kept alive by PING/PONG heartbeats|Can be short-lived or long-lived|
|Capacity|Usually one per client device|Hundreds can run inside a single connection|

**Why this matters architecturally:** without streams multiplexed inside one connection, an app would need a brand-new connection for every single concurrent thing it wants to do — which is exactly how old HTTP/1.1 browsing worked, and exactly the bottleneck HTTP/2 (and therefore gRPC) was built to remove.

---

## 8. HTTP/2 PING/PONG keep-alive — the heartbeat mechanism

**What it solves:** network hardware (routers, load balancers, firewalls) auto-kills connections that look idle, to save memory. If your app suddenly needs to send something after a quiet period, it discovers the connection is dead — timeout, broken request.

**How it works:**

1. Connection goes quiet (e.g., a parked Uber driver, no data moving).
2. The HTTP/2 layer sends a tiny **PING** frame — "are you still there?"
3. Server immediately replies with **PONG** — "yes, still here."
4. This tiny exchange, repeated every few minutes, keeps firewalls/NAT/cell networks convinced the connection is active.

**Key characteristics:**

- Frames are exactly **8 bytes** — negligible battery/data cost.
- Happens entirely at the **protocol level** — you don't write code for it, it's handled by the HTTP/2 layer under gRPC.

```mermaid
sequenceDiagram
    participant D as Driver Phone
    participant U as Uber Server
    Note over D,U: Connection idle for several minutes
    D->>U: PING frame (8 bytes)
    U-->>D: PONG frame (8 bytes)
    Note over D,U: Firewall/network sees "active traffic" → connection stays alive
```

---

## 9. "gRPC just uses HTTP/2, right?" — what gRPC adds _on top of_ HTTP/2

HTTP/2 is the highway. gRPC is the sports car, the navigation system, and the rules of the road, all built on that highway. Using raw HTTP/2 alone gives you a fast, generic binary pipe — nothing more. Here's exactly what gRPC layers on top:

### 9.1 Strongly typed contracts (Protocol Buffers)

- **HTTP/2 alone:** doesn't care what bytes you send. [[#10.1 "Manually writing an HTTP client" — does this mean the frontend (React)?| You manually serialize to JSON or binary and manually deserialize on the other end]].
- **gRPC adds:** a strict schema via `.proto` files, auto-compiled into compact binary payloads.

### 9.2 Auto-generated client stubs & server code

- **HTTP/2 alone:** you hand-write HTTP clients, manage URL paths, handle status codes, and build [[#10.2 What is a "custom wrapper," and why is it overhead? | wrappers per language]].
- **gRPC adds:** `protoc` generates stubs in every target language. You call `userService.getUser()` like a local method; gRPC handles the HTTP/2 paths/headers/frames underneath.

### 9.3 Built-in polyglot support

- **HTTP/2 alone:** each language's HTTP/2 library behaves differently — making a Python client talk cleanly to a Go server takes manual config work.
- **gRPC adds:** identical behavior across all supported languages, because they all compile from the same `.proto` contract.

### 9.4 Distributed-systems tooling HTTP/2 doesn't know about

- **Deadlines/timeouts** propagate automatically down a chain of services — Netflix example above.
- **Cancellation propagation** — user cancels on their phone, the entire downstream call cascade is killed across every internal server.
- **Metadata & tracing** — standard headers for auth tokens and tracing IDs (Zipkin, Jaeger) out of the box.

> **Analogy:** raw HTTP/2 is a shipping container — moves things efficiently, but you still have to figure out packing, labeling, unpacking yourself. gRPC is FedEx — standardized boxes, printed labels, global tracking, delivered to the exact right room.

---

## 10. Clarifying three confusing terms from the deep-dive

These three came up as direct follow-up questions in the chat — worth keeping as a standalone reference since they're commonly muddled.

### 10.1 "Manually writing an HTTP client" — does this mean the frontend (React)?

**No.** In a backend engineering context, this almost always means **service-to-service communication on the backend**, not a browser frontend.

Example: a Node.js web server needs to tell a Java billing service to charge a user. Without gRPC, a developer manually writes something like this:

```javascript
// Node.js service manually acting as an HTTP client to call a Java service
const http2 = require('http2');
const client = http2.connect('https://billing-service.internal:8080');

const req = client.request({
    ':method': 'POST',
    ':path': '/api/v1/charge-user',
    'content-type': 'application/json'
});

req.write(JSON.stringify({ userId: 42, amount: 99.99 })); // manual serialization
req.end();

req.on('response', (headers) => {
    // manual status-code handling, manual parsing, manual error handling
});
```

The overhead: manually managing URL paths, manually converting data to JSON, manually handling timeouts and response parsing — every time, for every service call.

### 10.2 What is a "custom wrapper," and why is it overhead?

A **wrapper** is a library you build to hide that raw HTTP boilerplate so other developers on your team don't have to repeat it.

**Where it becomes a real cost:** say your company has microservices in Go, Python, and Java, all calling the same Java Billing Service. Without gRPC, you have to hand-build and maintain:

- `billing-client-go`
- `billing-client-python`
- `billing-client-java`

Now the Billing team adds a new field, `currencyType`. With raw HTTP:

- Nothing updates automatically.
- A human has to manually update all three wrapper libraries.
- If the Python wrapper is missed, the Python service sends the wrong shape of data → **production incident.**

**With gRPC:** you change one file — `billing.proto` — regenerate, and the Go, Python, and Java stubs update automatically and consistently. No wrappers, no drift, no missed updates.

### 10.3 What exactly is a Protocol Buffer? (It is NOT a JSON-to-binary compiler)

Common misconception worth correcting explicitly: **Protobuf does not take JSON at runtime and convert it to binary.**

Protobuf is a **data serialization format** — a way of structuring data, just like JSON or XML, except it's binary from the start and never touches JSON at all.

⭐ It has two parts:

1. **The `.proto` file** (the schema) — where you define your data structures in a neutral language.
2. **`protoc`** (the compiler) — takes the `.proto` schema and generates _native code_ (a `User.java` class, a Python module, etc.) — it does not run as a JSON converter at request time.

```protobuf
message User {
  int32 id = 1;
  string name = 2;
}
```

```java
// This directly produces BINARY data — it never touches JSON, ever.
User user = User.newBuilder().setId(42).setName("Alice").build();
byte[] binaryData = user.toByteArray(); // instant, ultra-lightweight binary
```

Because the data is generated _as binary from the start_, it skips the overhead of text formats entirely — that's where the size and speed win comes from.

---

## 11. Architecture without REST — what changes structurally

A key mental shift when adopting gRPC: **you're not choosing a different way to write a REST API — you're removing the concept of a REST API entirely** for internal service calls. No URLs, no HTTP verbs (GET/POST), no route matching. You call a function; the network is invisible.

### 11.1 Cross-repository reality

Client and server can absolutely live in **separate repositories** — this is how most engineering teams actually run it. What they need to _share_ is the `.proto` contract, typically via one of:

1. **A shared "contract" repo** — a small repo containing only `.proto` files, pulled into both frontend and backend repos as a dependency (git submodule or package).
2. **Codegen pipeline** — on `.proto` change, a pipeline auto-generates client/server code and publishes it to npm/NuGet/Maven, etc.
3. **Manual copy** — for small/solo projects, just copy the `.proto` file across repos.

### 11.2 The browser catch

Browsers **cannot** speak raw gRPC directly — they don't expose the low-level HTTP/2 controls gRPC needs. If your frontend is a web browser (React/Angular/Vue), you need:

- **gRPC-Web** on the client, plus
- A **proxy** (commonly **Envoy**) that translates the browser's HTTP/1.1 or HTTP/2 traffic into real gRPC for the backend.

If the client is a **mobile app** or **another backend service**, it can talk to the gRPC server directly — no proxy needed.

### 11.3 Three-repo structural breakdown

```mermaid
graph LR
    subgraph "Common Repo: user-contract"
        P[user.proto - schema only, no logic]
    end

    subgraph "Frontend Repo: frontend-app"
        FE[UserProfileComponent.jsx]
        STUB[Generated client stub<br/>user_grpc_web_pb.js]
        FE --> STUB
    end

    subgraph "Backend Repo: backend-service"
        SRV[server.js - implements getUser]
        DB[(Database)]
        SRV --> DB
    end

    P -.compiled into.-> STUB
    P -.compiled into.-> SRV
    STUB -- "HTTP/2 via Envoy proxy (browser case)" --> SRV

    style P fill:#805ad5,color:#fff
    style STUB fill:#2b6cb0,color:#fff
    style SRV fill:#2f855a,color:#fff
```

### 11.4 The `.proto` contract (common repo)

```protobuf
syntax = "proto3";
package userService;

// The service definition — like an interface
service UserProfile {
  rpc GetUser (UserRequest) returns (UserResponse);
}

message UserRequest {
  string user_id = 1;
}

message UserResponse {
  string name = 1;
  string email = 2;
}
```

### 11.5 Backend implementation

```javascript
const grpc = require('@grpc/grpc-js');

// Implements the exact method defined in the proto file
function getUser(call, callback) {
    const userId = call.request.user_id;

    // Fetch directly from DB — no routing middleware needed
    const userData = db.fetchUser(userId);

    // Return exactly the structure promised by the proto file
    callback(null, {
        name: userData.name,
        email: userData.email
    });
}

const server = new grpc.Server();
server.addService(userProto.UserProfile.service, { GetUser: getUser });
server.bindAsync('0.0.0.0:50051', ...);
```

### 11.6 Frontend usage — direct method call, no `fetch`/`axios`

```javascript
import React, { useState } from 'react';
import { UserProfileClient } from './generated/user_grpc_web_pb'; // auto-generated stub
import { UserRequest } from './generated/user_pb';

const client = new UserProfileClient('http://localhost:8080'); // points at the Envoy proxy

export function UserProfileComponent() {
    const [user, setUser] = useState(null);

    const handleViewProfile = (id) => {
        const request = new UserRequest();
        request.setUserId(id);

        // Direct method call — no fetch('/api/users'), no axios.get()
        client.getUser(request, {}, (err, response) => {
            if (!err) {
                setUser({ name: response.getName(), email: response.getEmail() });
            }
        });
    };

    return <button onClick={() => handleViewProfile("123")}>Load {user?.name}</button>;
}
```

### The intuition to keep

Instead of the frontend constructing an HTTP message, sending it to a URL, and the backend parsing that URL to route it to a controller — **the `.proto` file _is_ the bridge.** The frontend calls `client.getUser()`; the backend executes `getUser()`. Both sides are compiled from the same contract, so they can never silently drift apart the way hand-maintained REST clients can.

---

## 12. One-page cheat sheet (for quick recall)

- **Stub** = local proxy standing in for a remote (or not-yet-built) dependency. Two uses: hiding network complexity, enabling parallel dev/testing.
- **RMI** = Java-only, JRMP over TCP, Java serialization, one stub type. Still alive in legacy enterprise/Java EE systems. Dead for new projects.
- **gRPC** = polyglot, HTTP/2, Protobuf, three stub flavors (blocking/async/future). The modern default for microservice-to-microservice calls.
- **gRPC ≠ HTTP/2.** HTTP/2 is transport. gRPC adds schema (`.proto`), codegen (stubs), polyglot consistency, deadlines, cancellation propagation, and tracing metadata on top.
- **Multiplexing** = many independent request streams sharing _one_ TCP connection — not one request broadcast to many services.
- **Connection vs Stream** = connection is the pipe (expensive, long-lived); stream is a lane inside the pipe (cheap, many per connection).
- **PING/PONG** = protocol-level heartbeat so firewalls/NAT don't kill an idle-looking but still-needed connection.
- **Protobuf** = a binary serialization _format_ (schema + compiler-generated native code) — not a JSON-to-binary converter at runtime.
- **No-REST architecture** = client calls a generated stub method directly; no URLs/verbs. Browsers need gRPC-Web + a proxy (e.g. Envoy) since they can't speak raw gRPC.
- **Cross-repo setup** = keep `.proto` files in a shared contract repo (or codegen pipeline); frontend and backend repos each pull in generated stubs from that single source of truth.