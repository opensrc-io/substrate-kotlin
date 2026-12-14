# Substrate

[Substrate](https://opensrc.io) is a Kotlin Multiplatform framework for remote
procedure calls (RPC). You define a service as a Kotlin interface and implement it in a class.
At build time, Substrate [generates](docs/code-generation.md) a typed client and the server code
that routes incoming calls to your implementation.

Use a `suspend` function for a single reply or return a `Flow` to stream results as they arrive.
A [TypeScript client](docs/typescript-sdk.md) can consume the same stream with `for await`.

[Run the example](#run-the-example) · [Build your first service](docs/getting-started.md) · [Architecture](docs/architecture.md)

## One contract, two ways to call it

The example store sells bikes and cars. Its sales service needs a price for each product.
This is the entire [pricing contract](test.service-contracts/src/engine/pricing/contract/IPricingEngine.kt).

```kotlin
interface IPricingEngine : IService {
    suspend fun calculatePriceNok(productId: String): Int?
}
```

The [example host](test.test-system/src/TestSystem.kt) registers a
[pricing implementation](test.test-system/src/engine/pricing/service/PricingEngine.kt).
From a coroutine, you can use the generated `IPricingEngineDescriptor` to call it over RSocket.

```kotlin
val host = startTestSystem()
val clients = RSocketProxyFactory.forHost(host)
try {
    val pricing = clients.create(IPricingEngineDescriptor)
    println(pricing.calculatePriceNok("bike-1"))  // 3500
} finally {
    clients.close()
    host.stop()
}
```

The same host also accepts JSON-RPC over HTTP. You can ask for the bike’s price with `curl`
without writing a second implementation.

## Run the example

Run these commands in Bash from the repository root. The wrapper downloads the Kotlin toolchain.
The bootstrap script installs the compiler plugin in your local Maven repository, replacing any
copy of the same version. The example includes the browser UI.

```sh
./scripts/bootstrap-compiler
./kotlin run -m test.test-system
```

The example starts three services in one JVM and calls them over local network connections.
You should see a blue Volvo and a 12-speed bike in the terminal. Leave the process running.

### Watch a stream over RSocket

The Service Explorer builds a form for each operation from the running services’ contracts.

1. Open the **Service Explorer** URL printed in the terminal. The port changes on each run.
2. Select **ISalesManager**, expand **listProducts**, and click **Invoke**.
3. Watch the two products arrive, each with its price. Open **IProductAccess** to see the lookup logs.

[SalesManager](test.test-system/src/manager/sales/service/SalesManager.kt) loads the products,
asks the pricing service about each one, and emits the result through `Flow<Product>`.
The example enables [OpenTelemetry tracing](docs/call-path.md#observability-layers), so you can
follow one sales request through the pricing and product services in a single trace.

### Ask for one price over HTTP

The URL path is the fully qualified interface name. The JSON-RPC method includes the parameter
type. A generated client supplies both for you.

Find `json-rpc://127.0.0.1:<port>` in the startup output. In a second terminal, replace `52876`
with that port and run the request.

```sh
JSON_RPC_PORT=52876
curl -fsS "http://127.0.0.1:$JSON_RPC_PORT/engine.pricing.contract.IPricingEngine" \
  -H 'Content-Type: application/json' \
  --data '{"jsonrpc":"2.0","id":1,"method":"calculatePriceNok(kotlin.String)","params":"bike-1"}'
```

The result is the same price in Norwegian kroner.

```json
{"jsonrpc":"2.0","result":3500,"id":1}
```

Press **Enter** in the first terminal to stop the host. The example sends traces and metrics to
`localhost:4318`. If you have no OpenTelemetry collector, you can ignore the export warnings.

## Building your own service

Start with the [greeter tutorial](docs/getting-started.md). It walks through the contract,
implementation, host, and client. The `io.opensrc.substrate:substrate.subsystem` runtime bundle
targets the JVM and macOS on Apple silicon.

| What you need | Kotlin contract | Transport |
| --- | --- | --- |
| One reply | `suspend fun calculatePriceNok(productId: String): Int?` | RSocket or JSON-RPC |
| A stream | `fun listProducts(): Flow<Product>` | RSocket |
| A notification without a reply | `@FireAndForget suspend fun notifyProductViewed(productId: String)` | RSocket or JSON-RPC |

For a public HTTP API, use a [gateway](docs/gateway.md) to expose selected operations from your
contracts. Substrate can generate an OpenAPI document and a TypeScript SDK for just those operations.
The gateway streams results as newline-delimited JSON.

`Host.development()` serves the Explorer, logs, and health checks on unauthenticated loopback
listeners. For production, configure the listeners, authentication, and diagnostics explicitly
with [`Host`](docs/architecture.md#host).

## Working on Substrate

| Task | Command |
| --- | --- |
| Run JVM tests after bootstrapping the compiler | `./kotlin test -p jvm` |
| Generate the [example gateway](test.gateway/src@jvm/ProductWebApi.jvm.kt) SDKs and OpenAPI documents | `./kotlin do gatewayArtifacts -m test.gateway` |
| Verify the JVM, TypeScript, generated SDKs, and Explorer assets | `./scripts/verify` |
| Include macOS ARM64 tests on Apple silicon with full Xcode | `./scripts/verify --native` |

Both verification commands use Node.js 26 and npm for the TypeScript workspaces.
See [Publishing](docs/publishing.md) for signed builds and the list of Maven modules.

[Documentation index](docs/README.md) · [Architecture diagrams](docs/diagrams.md) · [Container images](docs/containers.md) · [Apache 2.0 license](LICENSE)
