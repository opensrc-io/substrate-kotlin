# Getting started with Substrate

This walkthrough creates one contract, hosts an implementation, and calls it through a typed proxy.
It uses the standard subsystem composition. The examples assume Substrate version `0.1.1`, matching the
current repository configuration.

## 1. Create a contract module

The contract module needs the service API and the contract-index processor:

```yaml
product:
  type: lib
  platforms: [jvm, macosArm64]

settings:
  kotlin:
    serialization: enabled
    ksp:
      processors:
        - io.opensrc.substrate:substrate.contract.ksp:0.1.1

dependencies:
  - io.opensrc.substrate:substrate.service:0.1.1
```

Define an interface extending `IService`. Request and response models that cross the wire must be
serializable:

```kotlin
package example.greeter.contract

import substrate.service.IService
import kotlinx.serialization.Serializable

interface IGreeter : IService {
    suspend fun greet(request: GreetRequest): GreetResponse
}

@Serializable
data class GreetRequest(val name: String)

@Serializable
data class GreetResponse(val message: String)
```

The processor records the contract in the module's generated index. It does not expose the service
or generate a transport-specific implementation.

## 2. Create a subsystem application

Apply the subsystem KSP processor to generate a descriptor for each service in the dependency graph.

```yaml
product:
  type: jvm/app

settings:
  jvm:
    mainClass: example.greeter.GreeterSystemKt
  kotlin:
    ksp:
      processors:
        - io.opensrc.substrate:substrate.subsystem.ksp:0.1.1

dependencies:
  - ../greeter.contract
  - io.opensrc.substrate:substrate.subsystem:0.1.1
```

`substrate.subsystem` is the single normal runtime dependency. It exports the host, protocols, proxy
factories, context, logging, telemetry, actuator, and Service Explorer APIs.

## 3. Implement and register the service

```kotlin
package example.greeter

import example.greeter.contract.GreetRequest
import example.greeter.contract.GreetResponse
import example.greeter.contract.IGreeter
import substrate.host.Host
import example.greeter.contract.IGreeterDescriptor
import substrate.actuator.IActuatorDescriptor
import substrate.protocol.rsocket.RSocketProxyFactory
import substrate.subsystem.development
import kotlinx.coroutines.runBlocking

class Greeter : IGreeter {
    override suspend fun greet(request: GreetRequest) =
        GreetResponse("Hello, ${request.name}")
}

fun main(): Unit = runBlocking {
    val host = Host.development(
        name = "Greeter System",
        actuatorDescriptor = IActuatorDescriptor,
        rsocketPort = 7000,
        jsonRpcPort = 7001,
    )
    host.registerService(IGreeterDescriptor, Greeter()).start()

    val clients = RSocketProxyFactory.forHost(host)
    try {
        val greeter = clients.create(IGreeterDescriptor)
        println(greeter.greet(GreetRequest("Ada")).message)
        readln()
    } finally {
        clients.close()
        host.stop()
    }
}
```

`Host.development()` returns an unstarted host. Register all interceptors and services before `start()`.
The example fixes the ports for clarity; passing `0` asks the operating system for a free port.
The development host exposes unauthenticated protocols, actuator logs, and Service Explorer on
`127.0.0.1`. Set `bindHost` explicitly for a different interface. For a minimal production composition,
depend on the contract, `substrate.host` and your transport, then configure the required listeners and
authentication. For example, a single local listener can be assembled as follows.

```kotlin
val host = Host { listen(RSocketServerProtocol(), host = "127.0.0.1") }
host.registerService(IGreeterDescriptor, Greeter())
```

KSP supplies `IGreeterDescriptor` and `IActuatorDescriptor`. The optional
[compiler plugin](code-generation.md#stage-3--substraterpccompiler-descriptor-linking) enables
`Host.development()`, `host.registerService<IGreeter>(Greeter())` and `clients.create<IGreeter>()`.

## 4. Choose the interaction shape

Substrate derives the interaction from the Kotlin signature:

```kotlin
interface IExample : IService {
    @FireAndForget
    suspend fun notify(request: Notice)

    suspend fun find(request: FindRequest): Result

    fun watch(request: WatchRequest): Flow<Result>
}
```

| Kotlin contract | Interaction | RSocket | JSON-RPC |
| --- | --- | --- | --- |
| `@FireAndForget suspend fun ...` | Fire-and-forget | Yes | Notification |
| `suspend fun ...: T` | Request/response | Yes | Yes |
| `fun ...: Flow<T>` | Request stream | Yes | No |

Choose RSocket when a contract streams results. JSON-RPC calls to streaming operations fail
explicitly.

## 5. Call another service from an implementation

Create one proxy factory at the composition root and pass typed dependencies into services. If the
host chooses a port at startup, delay creating local proxies until the first call after startup.

```kotlin
val clients = RSocketProxyFactory.forHost(host)
host.onStop { clients.close() }
val products = lazy { clients.create(IProductAccessDescriptor) }

host.registerService(IProductAccessDescriptor) { ProductAccess(database) }
    .registerService(ISalesManagerDescriptor) { SalesManager(products) }
    .start()

class SalesManager(products: Lazy<IProductAccess>) : ISalesManager {
    private val productAccess by products
    override fun listProducts(): Flow<Product> = TODO()
}
```

The factory owns and caches connections; do not create one per invocation. To call a service on a
different subsystem, bind a view to its endpoint:

```kotlin
val products = clients
    .at(ServiceEndpoint("product-service.internal", 8080))
    .create(IProductAccessDescriptor)
```

Keep endpoint selection in the composition root when deployment topology is static.
The tracing demo deliberately makes two nested calls per product and delays pricing to make spans
visible. In a production list query, reuse loaded products and request prices in a batch.

## 6. Add policies and observability

Add application interceptors to the host. `RSocketProxyFactory.forHost(host)` mirrors the host's
client-safe interceptors automatically. `Host.development()` always adds context propagation and
unhandled-exception reporting itself:

```kotlin
val spanProcessor = BatchSpanProcessor(
    exporter = OtlpHttpSpanExporter("http://localhost:4318/v1/traces"),
)
val rpcMetrics = RpcMetrics(
    exporter = OtlpHttpMetricExporter("http://localhost:4318/v1/metrics"),
)
val telemetry = TelemetryRuntime(
    spanProcessor = spanProcessor,
    resource = TelemetryResource(
        serviceName = "greeter-system",
        serviceNamespace = "examples",
        serviceVersion = "1.0.0",
        serviceInstanceId = instanceId,
        deploymentEnvironmentName = "development",
    ),
    rpcMetrics = rpcMetrics,
)
val interceptors = listOf(telemetry.rpcInterceptor(logRpcCalls = true))

val host = Host.development(interceptors = interceptors, actuatorDescriptor = IActuatorDescriptor)
val clients = RSocketProxyFactory.forHost(host)
```

Tracing defaults to `ParentBasedSampler(AlwaysOnSampler)`. Use
`ParentBasedSampler(ProbabilitySampler(0.1))` to sample ten percent of new traces while retaining
the sampling decision received from an upstream caller.

With `logRpcCalls = true`, the same interceptor emits request and response logs whose structured
tags include `trace_id`, `span_id`, and `trace_flags`. The suspending `Log` severity methods attach
the active RPC correlation to ordinary application calls such as `log.info { "Loading products" }`.
RPC diagnostics remain console-only; actuator log tails retain service application logs.

Manual work uses the same tracer and therefore becomes a child of the current RPC span:

```kotlin
telemetry.tracer.span("load-products") {
    repository.loadProducts()
}
```

For asynchronous or many-to-many causality, link the new span to the contexts that caused it:

```kotlin
telemetry.tracer.span(
    name = "process orders",
    kind = SpanKind.CONSUMER,
    links = listOf(SpanLink(messageCreationContext)),
) {
    process(messages)
}
```

Creation-time links are visible to the sampler. Use `addLink(...)` when a relationship is only
discovered after the span starts. The default limit is 128 retained links per span; configure
`TelemetryRuntime(maxLinksPerSpan = ...)` to change it. Excess links are reported as dropped rather
than retained without bound.

Use `flow.inSpan(telemetry.tracer, "stream-products")` for lazy flows. The application lifecycle must
call suspending `telemetry.shutdown()` after stopping the host; this drains queued spans, exports the
final cumulative RPC histograms, and closes both exporters. Use `telemetry.flush()` when current
telemetry must be exported without stopping.

For ordinary HTTP clients, install `OpenTelemetryClientPlugin` from `substrate.telemetry.otel` with
`tracer = telemetry.tracer`. The plugin creates client spans and
injects `traceparent` / `tracestate`; keep it off the OTLP exporter's own client. Its spans end after
response headers are received and do not include later response-body consumption.

`TelemetryResource` also accepts application resource attributes. Its typed identity fields take
precedence if the same standard key appears in that map.

The development host also registers `IActuator`, browser Service Explorer, and health endpoints on its
RSocket listener:

```text
/substrate/health/ready
/substrate/health/live
/substrate/health
```

The actuator exposes the service catalog, service health, and retained log tails through normal
Substrate RPC calls.

## 7. Build and run this repository's example

The checked-in executable example is `test.test-system`:

```shell
./scripts/bootstrap-compiler
./kotlin run -m test.test-system
```

Its composition root is `test.test-system/src/TestSystem.kt`; its contracts are in
`test.service-contracts/src`. Use those modules as executable examples when the API reference and a
snippet differ.

## Next steps

- Read the [architecture overview](architecture.md) for component ownership and dependency
  direction, and the [module catalog](module-catalog.md) for what each module owns.
- See the root [README](../README.md) for custom hosts, endpoint projections, gateways, TypeScript
  generation, container images, context propagation, tracing, and proxy lifetime details.

## Switching service implementations

Services may register multiple instances of the same contract using distinct, case-sensitive tags.
The optional `tag` defaults to `"service"`, so existing registrations need no changes:

```kotlin
host.registerService(IGreeterDescriptor, Greeter())
host.registerService(IGreeterDescriptor, GreeterSimulator(), tag = "simulator")
host.start()
```

Factory registration also
supports tags: `host.registerService(IGreeterDescriptor, tag = "simulator") { GreeterSimulator() }`.
Factories run during registration, exactly as before; services are not created per request.

The `"service"` implementation is automatically active when registered, regardless of registration order.
An explicit `setActiveImplementation(address, tag)` selection takes precedence. Without `"service"`, a
single implementation is automatically active; multiple alternatives require an explicit startup selection.
Use `substrate.protocol.contract.serviceAddressOf<T>()` to obtain the contract address.
Blank tags, duplicate tags within a contract, and selection of unknown services or tags are rejected.

After startup the host method remains available locally. The actuator rejects changes by default.
Enable `allowImplementationSwitching = true` on `Host.development` or `registerActuator` to allow
the Explorer's **Implementation** control to make changes. The actuator exposes
`setActiveImplementation(ImplementationSelection(serviceInterface, tag))` and returns the updated
catalog. This is a host-wide control affecting all callers of that contract on that host; expose the
actuator only to callers that should have that control. Changes are in memory and startup configuration
applies again after restart. Hosts and replicas switch independently.

Proxy factory usage and RPC addresses are unchanged. The host selects the active implementation once
at invocation entry. Existing calls finish on their original implementation, and streams retain their
selection until completion or cancellation. A cold stream selects when collection starts. A later
invocation, including a downstream call, uses that host's then-active implementation.

All registered implementations start with the host and stop with it; switching does not start or stop
instances or transfer their state. Implementations with background work must account for this lifecycle.
The catalog lists each registration's tag and active status separately from the shared contract schema.
Health reports identify every implementation by contract and tag; host readiness and liveness aggregate
only the active implementations.
