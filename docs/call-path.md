# Call path and interceptors

This document follows one invocation from a typed Kotlin call to a service implementation and back,
and explains the extension model layered on it.

## The invocation model

All three interaction types are represented as **one cold `Flow<Message>`**:

| Interaction | Trigger | Flow emits |
| --- | --- | --- |
| `fireAndForget` | suspending `Unit` operation marked `@FireAndForget` | nothing; the pipeline `collect()`s it |
| `requestResponse` | any ordinary suspending operation | exactly one message; the pipeline takes `single()` |
| `requestStream` | operation returning `Flow<T>` | zero or more messages, passed through |

One model for all three is the point. It means an interceptor's `try`/`finally` surrounds the complete
lifetime of a stream, not just its subscription — so cleanup, failure handling, cancellation, and
telemetry spans behave identically whether an operation returns a value or a million of them.

A suspending `Unit` operation **without** `@FireAndForget` is request/response and waits for the
service to finish. One-way is opt-in, because silently dropping the completion signal is not a
default anyone should get by accident.

## End to end

```mermaid
sequenceDiagram
    participant App as Caller code
    participant Proxy as Generated proxy
    participant CP as InterceptorPipeline (CLIENT)
    participant CT as RSocketClientProtocol
    participant SP as RSocketServerProtocol
    participant SPipe as InterceptorPipeline (SERVER)
    participant Bind as Generated server binding
    participant Impl as Service implementation

    App->>Proxy: filter(criteria)
    Proxy->>CP: requestResponse("filter", Message)
    Note over CP: context → caller layers → transport
    CP->>CT: IBinding call
    CT->>SP: RSocket frame, route = service address
    Note over SPipe: admission → caller layers (reversed) → context → local log scope → error reporting
    SP->>SPipe: IBinding call
    SPipe->>Bind: requestResponse("filter", Message)
    Bind->>Impl: filter(criteria)
    Impl-->>Bind: List<Product>
    Bind-->>SPipe: Message
    SPipe-->>CP: Message
    CP-->>Proxy: Message
    Proxy-->>App: List<Product>
```

### Message encoding

```kotlin
data class Message(val header: String, val body: String)
```

Two independent JSON strings. The body is the serialized argument or result; the header is a JSON
object of named entries. Keeping them separate is what allows an interceptor to read or rewrite
metadata (`Message.headers()`, `Message.withHeader(k, v)`) without parsing or re-encoding the payload,
and what lets an unknown header pass through a system that does not understand it.

`RpcFormat` — the shared `Json` configuration — has `encodeDefaults = true` and no pretty printing.

### Routing

The **service address** (the contract's fully qualified name) is the route on the transport: an
RSocket route per address, a JSON-RPC endpoint per address. `Endpoint` and `ServiceDescriptor` both
derive `address` from their `ServiceDescription`, so an endpoint cannot be routed under one address
while describing itself as another. The **operation name** is carried inside
the call and dispatched by the generated `when (operation)` in the server binding. Address is also the
binding-cache key on the client and the identity in the actuator and log tail.

## The interceptor onion

```kotlin
fun interface IInterceptor {
    fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message>
}
```

`InterceptorPipeline` is itself an `IBinding`. It folds the interceptor list right-to-left into a
chain terminating in the next binding, so each interceptor sees the complete invocation:

```kotlin
class TimingInterceptor : IInterceptor {
    override fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message> = flow {
        val started = TimeSource.Monotonic.markNow()
        try {
            emitAll(next(call))
        } finally {
            println("${call.operation}: ${started.elapsedNow()}")
        }
    }
}
```

`InterceptorCall` carries a `direction` of `CallDirection.CLIENT` or `CallDirection.SERVER` alongside
`service`, `interactionType`, `operation`, and `message`, so a layer can behave asymmetrically when it
must. One `InterceptorPipeline` class serves both sides; the direction decides both the call it builds
and whether the interceptor list is reversed.

### Ordering

Client interceptors run in **registration order**; server interceptors run in **reverse**. A single
shared list therefore produces a symmetric onion:

```text
client logging → client encryption → transport → server encryption → server logging → service
```

The symmetric encoder example lives in the protocol contract tests.

### Mandatory interceptors

Each host wraps the endpoints returned by each listener's endpoint source. Host interceptors see the
public address and operation, such as `product-web/v2` and `productAccess/find`. Update policies keyed
by the underlying service when moving a service behind a projection.

```mermaid
flowchart LR
    A["Listener"] --> B["Admission and in-flight tracking"]
    B --> C["User interceptors in reverse order"]
    C --> D["Install message context"]
    D --> E{"Target"}
    E -->|Local| F["Select implementation"]
    F --> G["Service log scope"]
    G --> H["Exception reporting"]
    H --> I["Generated binding"]
    E -->|Remote| J["Forward original message to client binding"]
    E -->|Custom| K["Provided binding"]
```

- Admission surrounds the whole invocation, including stream collection. During drain, only utility
  `health()` may enter. Cancellation releases tracking even under contention.
- The context layer runs after user interceptors decode headers. A gateway can therefore forward the
  context supplied by its authenticator without replacing it with a new client context.
- At a registered target, service logs and unexpected failures retain the original operation,
  interface and implementation class. Cancellation and generated input errors bypass error logging.
  Reporting failures cannot replace the original exception.

`host.interceptors` exposes the context layer and user layers in client order. Factories built with
`forHost` copy those layers. Admission, service identity and exception reporting stay on the server.

Interceptors must be added before any service is registered; `addInterceptors` after that point fails.

## Context propagation

`Context` is an immutable `CoroutineContext.Element` holding `Map<String, JsonElement>`. It has **no
predefined application fields** — Substrate does not decide what a caller, a tenant, or a request id is.

```kotlin
@Serializable
@SerialName("substrate.caller")
data class Caller(val subject: String)

withContext(Context().set(Caller("user-42"))) {
    client.awesome(request)
}
```

- Values are serialized **on `set`**, using their `@SerialName` as the key. That name is the value's
  cross-system identity, so it must be stable.
- `ContextInterceptor` on the client reads `Context.current()` and writes it into the reserved header
  `substrate.context`. On the server it reads that header and installs the context with `flowOn`, so it
  covers the whole invocation including stream collection.
- The server reads it with `Context.current().getOrNull<Caller>()`.
- A value whose type the receiving system does not know stays opaque JSON and propagates onward
  untouched.

### Trusted context

Protocol authenticators establish context the client cannot forge. `RSocketSetupAuthenticator`
authenticates one SETUP payload and returns context trusted for the entire connection, **overwriting**
anything the client supplied. `GatewayAuthenticator` does the same per HTTP request. This is the
intended place for identity: authenticate at the edge, propagate as context, read it as a typed value
in the service.

## Failure, cancellation, and timeouts

| Event | Caller-visible result |
| --- | --- |
| Expected business outcome | A service can return `Response.Success(value)` or `Response.Failure(errors)`. Prefer these explicit forms for lists of errors. |
| Transport failure or connection timeout | Kotlin transport clients raise `ProtocolException`. |
| Invalid JSON or a generated local decoder rejecting a request | Gateway HTTP returns 400 with `invalid_request`. Direct JSON-RPC calls with invalid parameters return `-32602`. |
| Unexpected implementation exception | Gateway HTTP returns 500 with `internal_error`. Remote transport errors stay opaque. |
| Host is draining | New ordinary HTTP calls receive 503 with `unavailable`. A streaming response that has started carries the failure as an NDJSON error event. |

- Cancelling the caller propagates as cancellation, so `withTimeout` and structured concurrency behave
  normally. `CancellationException` is never treated as a service failure.
- A remote error travels as a per-stream error frame and leaves the shared connection intact.
- **Calls have no built-in deadline.** Only acquiring a connection is bounded by a client-side timeout.
  The RSocket acquisition budget includes mutex wait, handshake and retry delays. Use `withTimeout`
  around an operation when the application requires its own deadline.
- **A failed call is never replayed.** Substrate will not silently retry a non-idempotent operation.
- Because calls carry no timeout, the RSocket **keep-alive** sets the worst case for noticing a dead
  peer. The protocol default (20 s interval, 90 s lifetime) means a call can hang roughly 110 s;
  tighten `KeepAlive` per factory when that is too slow. Each connection negotiates its own window, so
  a browser can keep a more generous one than a backend peer.

## Host lifecycle

```mermaid
stateDiagram-v2
    [*] --> NEW
    NEW --> STARTING: start()
    STARTING --> READY: lifecycles started, listeners bound
    STARTING --> FAILED: start failure, started lifecycles rolled back
    READY --> DRAINING: stop()
    DRAINING --> STOPPING: drainDelay elapsed and calls idle<br/>or requestDrainTimeout expired
    STOPPING --> STOPPED
```

- `registerService` is only legal in `NEW`.
- `start()` starts every `IServiceLifecycle` in registration order, then binds listeners, then begins
  accepting calls. Startup failure closes opened servers, stops successfully started services and
  runs cleanup callbacks in reverse order. Cleanup errors are suppressed on the original failure.
  A concurrent stop waits for startup or rollback. Overlapping stop callers share one teardown.
- `stop()` enters `DRAINING` first. `drainDelay` should match the deployment's endpoint-propagation
  window — the time a load balancer or Kubernetes endpoint controller needs to stop sending traffic —
  and defaults to zero so local shutdown is immediate. `requestDrainTimeout` (20 s) bounds how long
  the host waits for accepted calls after that delay. On expiry it cancels the remaining call jobs,
  allows up to one second for cooperative cleanup, and logs the cancellation count. A blocking service
  that ignores cancellation can outlive that grace period. Servers close before services and callbacks.
- `health()` aggregates per-service `IServiceLifecycle.health()` under `healthCheckTimeout`, and is
  published both through `IActuator.health()` and the Kubernetes probes at `/substrate/health`,
  `/substrate/health/ready`, `/substrate/health/live`.
- `onStop(action)` ties a resource's lifetime to the host's; actions run in reverse registration
  order, and every action runs even if an earlier one throws.

## Observability layers

Interceptors are how observability enters the pipeline, which is why ordering matters:

```kotlin
host.addInterceptors(listOf(telemetry, Encryption))
proxyFactory.addInterceptors(host.interceptors)
```

Place `telemetry` **before** any layer that encodes or encrypts headers. The server reverses the list,
so decryption runs before the telemetry layer tries to extract `traceparent`.

`substrate.telemetry.otel` propagates W3C `traceparent` / `tracestate` and exports OTLP/HTTP JSON. Put a
bounded `BatchSpanProcessor` between the interceptor and exporter so collector I/O stays off the RPC
path. Its `onDroppedSpans` callback reports queue overflow, shutdown rejection, timeout, and export
failure without changing the RPC outcome. The processor does not retry; application shutdown must
call its suspending `shutdown()` to drain queued spans and close the exporter.

`TelemetryRuntime.tracer` is the common span primitive used by the RPC interceptor, manual
`tracer.span {}` / `Flow.inSpan(...)` instrumentation, and the optional
`OpenTelemetryClientPlugin`, which creates HTTP client spans and injects W3C trace context.

An optional `RpcMetrics` recorder measures client and server call duration independently of trace
sampling. It aggregates low-cardinality method, interaction, and error series in memory and exports
cumulative OTLP histograms periodically. The default `maxSeries` of 2,048 limits retained label sets.
The host labels undeclared routes `unknown` while preserving their operation strings for dispatch.
New combinations beyond the limit increment `droppedMeasurements`. Existing series continue recording.

Set `logRpcCalls = true` on the telemetry interceptor to emit request and response logs carrying
`trace_id`, `span_id`, and `trace_flags` in their structured tags. Headers and bodies are omitted.
