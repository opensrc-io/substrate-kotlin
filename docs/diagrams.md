# Diagrams

A visual index of how Substrate fits together, from the outside in. Each diagram is followed by what to
read from it. Diagrams are Mermaid so they render on GitHub and stay diffable in review.

1. [System context](#1-system-context) — what talks to a Substrate system
2. [Module dependency graph](#2-module-dependency-graph) — the real graph, verified against `module.yaml`
3. [The contract / implementation pattern](#3-the-contract--implementation-pattern)
4. [Anatomy of a subsystem process](#4-anatomy-of-a-subsystem-process)
5. [Runtime object model](#5-runtime-object-model)
6. [Build-time pipeline](#6-build-time-pipeline)
7. [Startup sequence](#7-startup-sequence)
8. [A streaming call, end to end](#8-a-streaming-call-end-to-end)
9. [Shutdown and draining](#9-shutdown-and-draining)
10. [Deployment topologies](#10-deployment-topologies)

---

## 1. System context

```mermaid
flowchart TB
    browser["Browser / SPA<br/><i>generated TS SDK</i>"]
    partner["Partner or public client<br/><i>OpenAPI / HTTP</i>"]
    dev["Developer<br/><i>Service Explorer</i>"]
    k8s["Kubernetes kubelet"]
    otel["OTLP collector"]

    subgraph estate["Substrate estate"]
        gw["Gateway surface<br/><i>projection of selected operations</i>"]
        s1["Subsystem A<br/><i>Managers</i>"]
        s2["Subsystem B<br/><i>Engines, ResourceAccess</i>"]
    end

    db[("PostgreSQL")]

    browser -->|"RSocket / WS · gateway HTTP"| gw
    partner -->|"POST /api/{surface}/…"| gw
    dev -->|"HTTP :8080/"| s1
    k8s -->|"/substrate/health/ready"| s1
    gw --> s1
    s1 -->|"RSocket, typed proxy"| s2
    s2 --> db
    s1 -.->|"spans"| otel
    s2 -.->|"spans"| otel
```

**Read:** every arrow into the estate is one of four surfaces — a gateway projection, the ordinary
service transport, the Kubernetes probes, or the developer explorer. There is no fifth. Everything
public goes through a projection; everything internal is a typed proxy over the service transport.

---

## 2. Module dependency graph

This diagram shows the runtime modules and test helpers. An arrow is omitted when another path
already connects the two modules. Code generators and build plugins run separately.

```mermaid
flowchart BT
    subgraph base["foundation"]
        substrate_context["substrate.context"]
        substrate_logging["substrate.logging"]
        substrate_service["substrate.service"]
        substrate_stdlib["substrate.stdlib"]
    end

    subgraph contracts["contracts"]
        substrate_protocol_contract["substrate.protocol.contract"]
        substrate_host_contract["substrate.host.contract"]
        substrate_gateway_contract["substrate.gateway.contract"]
    end

    subgraph impl["implementations"]
        substrate_host["substrate.host"]
        substrate_proxy_factory["substrate.proxy.factory"]
        substrate_gateway["substrate.gateway"]
        substrate_protocol_rsocket["substrate.protocol.rsocket"]
        substrate_protocol_jsonrpc["substrate.protocol.jsonrpc"]
        substrate_gateway_ktor["substrate.gateway.ktor"]
        substrate_gateway_typescript["substrate.gateway.typescript"]
    end

    subgraph tooling["tooling and extensions"]
        substrate_actuator["substrate.actuator"]
        substrate_host_webapp["substrate.host.webapp"]
        substrate_service_explorer["substrate.service.explorer"]
        substrate_telemetry_otel["substrate.telemetry.otel"]
        substrate_test["substrate.test"]
    end

    substrate_subsystem["<b>substrate.subsystem</b><br/><i>the single app dependency</i>"]

    substrate_actuator --> substrate_host_contract
    substrate_gateway --> substrate_gateway_contract
    substrate_gateway --> substrate_host_contract
    substrate_gateway_contract --> substrate_protocol_contract
    substrate_gateway_ktor --> substrate_gateway_contract
    substrate_gateway_ktor --> substrate_host_contract
    substrate_gateway_typescript --> substrate_gateway_contract
    substrate_host --> substrate_host_contract
    substrate_host_contract --> substrate_protocol_contract
    substrate_host_webapp --> substrate_host_contract
    substrate_protocol_contract --> substrate_context
    substrate_protocol_contract --> substrate_service
    substrate_protocol_jsonrpc --> substrate_host_contract
    substrate_protocol_jsonrpc --> substrate_proxy_factory
    substrate_protocol_rsocket --> substrate_host_contract
    substrate_protocol_rsocket --> substrate_proxy_factory
    substrate_proxy_factory --> substrate_protocol_contract
    substrate_service --> substrate_logging
    substrate_service_explorer --> substrate_host_webapp
    substrate_service_explorer --> substrate_protocol_rsocket
    substrate_subsystem --> substrate_actuator
    substrate_subsystem --> substrate_host
    substrate_subsystem --> substrate_protocol_jsonrpc
    substrate_subsystem --> substrate_service_explorer
    substrate_subsystem --> substrate_stdlib
    substrate_subsystem --> substrate_telemetry_otel
    substrate_telemetry_otel --> substrate_protocol_contract
    substrate_test --> substrate_service
```

**Read:**

- Arrows point *downward* to dependencies. The graph is acyclic and narrow at the bottom:
  `substrate.context` and `substrate.logging` depend on nothing in Substrate.
- `substrate.protocol.contract` is the waist. Everything above it goes through it; it depends only on
  `substrate.service` and `substrate.context`. This is why `IBinding` can be implemented by a gateway, a test double, or a real
  transport without any of them knowing about each other.
- The three parallel stacks — protocol, proxy-factory, gateway — each have contract → base →
  per-technology modules, and never depend on each other's implementations.
- `substrate.subsystem` is a leaf that only aggregates. Removing it would cost applications a longer
  dependency list and nothing else.
- `substrate.build.gateway` and `substrate.build.jib` are omitted: they are Amper build plugins, not runtime nodes.

---

## 3. The contract / implementation pattern

The same shape repeats four times. Learn it once.

```mermaid
flowchart LR
    subgraph pat["the pattern"]
        c["*.contract<br/><i>interfaces only</i>"] --> b["base<br/><i>technology-free logic</i>"] --> t1["technology A"]
        b --> t2["technology B"]
    end
```

| Concern | Contract | Base | Technologies |
| --- | --- | --- | --- |
| Serving | `substrate.host.contract`<br/>`IHost`, `IServerProtocol` | `substrate.host`<br/>`Host` | `substrate.protocol.rsocket`, `substrate.protocol.jsonrpc`, `substrate.gateway.ktor` |
| Calling | `substrate.proxy.factory`<br/>`IProxyFactory` + binding cache | — | `substrate.protocol.rsocket`, `substrate.protocol.jsonrpc` |
| Wire | `substrate.protocol.contract`<br/>`IBinding`, `Message` | — | any `IBinding` implementation |
| Public API | `substrate.gateway.contract`<br/>`GatewayProjection` | `substrate.gateway`<br/>`GatewayBinding` | `substrate.gateway.ktor`, `substrate.gateway.typescript` |

**Read:** a technology module is always a leaf. Choosing RSocket over JSON-RPC changes which leaf the
composition root imports — never a contract, never the base, never a service.

---

## 4. Anatomy of a subsystem process

What `Host.development(rsocketPort = 8080, jsonRpcPort = 8081)` actually produces.

```mermaid
flowchart TB
    subgraph proc["Subsystem process"]
        subgraph l1["listener 'rsocket' — Ktor app on :8080"]
            r1["RSocket routes<br/><i>one per service address</i>"]
            r2["ServiceExplorer<br/><i>GET / , /test-ui.js</i>"]
            r3["HealthEndpoints<br/><i>/substrate/health{,/ready,/live}</i>"]
        end
        subgraph l2["listener 'json-rpc' — Ktor app on :8081"]
            j1["POST /{service address}"]
        end
        subgraph reg["registered endpoints"]
            e1["ISalesManager"]
            e2["IProductAccess"]
            e3["IActuator <i>(utility)</i>"]
        end
        pf["IProxyFactory<br/><i>outbound, binding cache</i>"]
    end

    r1 --> reg
    j1 --> reg
    r2 -.->|"IActuator.catalog() over RSocket"| e3
    pf ==>|"to other subsystems"| out(["remote services"])
```

**Read:**

- Two listeners, two independent Ktor applications, two ports. They cannot collide on routes or
  plugins, and each is a separate place to terminate TLS or authenticate.
- Both listeners serve the **same** registered endpoint set by default. A gateway changes that by
  supplying an `EndpointSource` to one listener only.
- Host extensions (`ServiceExplorer`, `HealthEndpoints`) are declared inside the listener they extend
  and add HTTP routes to it. They are not services and have no address.
- The explorer has no privileged channel: it reads the catalog through `IActuator` over ordinary
  RSocket, exactly as any other client would.
- The proxy factory is outbound-only and independent of the listeners.

---

## 5. Runtime object model

```mermaid
classDiagram
    class IBinding {
        <<interface>>
        +fireAndForget(operation, message)
        +requestResponse(operation, message) Message
        +requestStream(operation, message) Flow~Message~
    }

    class Host {
        +registerService(descriptor, factory)
        +start() / stop()
        +health() HostHealth
        +serviceCatalog() ServiceCatalog
    }
    class ProtocolListener {
        +protocol: IServerProtocol
        +port, host, id
        +endpointSource: EndpointSource
    }
    class Endpoint {
        +address: String
        +binding: IBinding
        +description: ServiceDescription
    }
    class InterceptorPipeline
    class ServiceDescriptor {
        <<generated>>
        +address, description
        +createClient(binding) T
        +bind(instance) IBinding
    }
    class ProxyFactoryBase {
        +create(descriptor) T
        +at(endpoint) IProxyFactory
        -bindings: Map~destination+address, IBinding~
    }
    class HostExtension {
        <<interface>>
        +listener
        +install(application, context)
    }
    class GatewayBinding

    IBinding <|.. InterceptorPipeline
    IBinding <|.. GatewayBinding
    Host "1" *-- "1..*" ProtocolListener
    Host "1" *-- "0..*" Endpoint
    Host "1" *-- "0..*" HostExtension
    Endpoint *-- InterceptorPipeline
    InterceptorPipeline --> ServiceDescriptor : binds or creates client
```

**Read:** four different things implement `IBinding`, and each is a decoration of the next. An
`Endpoint` is not "a service" — it is an address, a binding, and a description. That is why a gateway,
which has no service instance behind it, is still a perfectly ordinary endpoint.

---

## 6. Build-time pipeline

```mermaid
flowchart TB
    subgraph m1["Contract module — applies substrate.contract.ksp"]
        a1["IProductAccess.kt<br/><i>hand-written</i>"]
        a2["@SubstrateServiceIndex object<br/><i>package substrate.service.index</i>"]
        a1 --> a2
    end

    subgraph m2["Subsystem module — applies substrate.subsystem.ksp + substrate.rpc.compiler"]
        b0["TestSystem.kt<br/><i>hand-written</i>"]
        bs["canonical service schema<br/><i>substrate.rpc.schema.ksp</i>"]
        b1["IProductAccessDescriptor<br/>+ proxy + server binding"]
        b2["GatewayProjectionProvider<br/><i>package substrate.gateway.index</i>"]
        b3["generated/IProductAccess.ts"]
        b4["IR rewrite:<br/>registerService&lt;T&gt; → registerService(TDescriptor)"]
        b0 --> b4
        bs --> b1
        bs --> b3
        b1 -.-> b4
    end

    subgraph out["Build outputs"]
        o1["JAR / KLIB"]
        o2["gateway/{surface}/openapi.json + sdk.ts"]
        o3["container image"]
    end

    a2 -->|"read from dependency artifacts"| bs
    a1 --> bs
    b4 --> o1
    b2 -->|"substrate.build.gateway · gatewayArtifacts"| o2
    o1 -->|"substrate.build.jib · jibTar / jibDocker / jibPush"| o3
```

**Read:** the only hand-written files are the two white boxes. The arrow crossing the module boundary
is the whole aggregation mechanism — a subsystem learns about a contract because it *depends on* the
module that declares it, not because anyone listed it. See
[Code generation pipeline](code-generation.md).

---

## 7. Startup sequence

```mermaid
sequenceDiagram
    autonumber
    participant Main as main()
    participant Sub as substrate.subsystem
    participant H as Host
    participant L as Listeners (Ktor)
    participant S as IServiceLifecycle

    Main->>Sub: Host.development(name, rsocketPort, jsonRpcPort)
    Sub->>H: Host builder — listen(RSocket) { install(ServiceExplorer, HealthEndpoints) }, listen(JsonRpc)
    Sub->>H: registerActuator(descriptor)
    Note over H: state = NEW
    Main->>H: registerService<ISalesManager> { impl }
    Note over H: bind instance with local log scope and failure reporting
    Main->>H: start()
    Note over H: state = STARTING
    H->>S: start() for each lifecycle, in registration order
    H->>H: resolve each endpoint source and wrap public bindings once
    H->>L: bind each listener (port 0 resolves now)
    L-->>H: ProtocolListenerDescription(host, port)
    Note over H: state = READY
    Main->>H: RSocketProxyFactory.forHost(host)
    Note over H: copy host.interceptors, resolve the port at proxy creation
```

Register interceptors before services and services before startup. A factory created with `forHost`
can be shared during registration. Wait for the host to be ready before making calls on it.

---

## 8. A streaming call, end to end

The request/response path is in [Call path and interceptors](call-path.md). This is the streaming
case, where the "one invocation is one cold `Flow<Message>`" decision earns its keep.

```mermaid
sequenceDiagram
    autonumber
    participant App as Caller
    participant P as Generated proxy
    participant CI as Client interceptors
    participant T as RSocket transport
    participant LC as HostLifecycleInterceptor
    participant CX as ContextInterceptor
    participant EX as Local log scope and failure reporting
    participant Svc as Service impl

    App->>P: for (p in stream(criteria))
    P->>CI: requestStream("stream", Message)
    Note over CI: flow { } not yet collected — cold
    CI->>T: REQUEST_STREAM frame
    T->>LC: requestStream
    LC->>LC: tracker.startCall() ✓
    LC->>CX: user layers in reverse order
    CX->>EX: install context and select local instance
    EX->>Svc: dispatch stream
    loop each element
        Svc-->>CX: Product
        CX-->>T: payload frame
        T-->>App: Product
    end
    alt service throws
        Svc-->>EX: exception
        EX->>EX: log with service/class/operation
        EX-->>T: rethrow original → error frame
    end
    Note over LC: finally { tracker.finishCall() }<br/>runs after the LAST element, not the first
```

**Read:** the lifecycle layer's `finally` fires when the stream completes, so a long-running stream
keeps the host out of `STOPPING` until it finishes or `requestDrainTimeout` expires. If interceptors
wrapped only the subscription, draining would cut live streams. The error frame is per-stream — the
shared connection survives.

---

## 9. Shutdown and draining

```mermaid
sequenceDiagram
    autonumber
    participant K as Kubernetes
    participant H as Host
    participant CT as HostCallTracker
    participant S as Services
    participant L as Listeners

    K->>H: SIGTERM → stop()
    Note over H: state = DRAINING
    Note over CT: refuse new ordinary calls, allow utility health()
    K-->>K: /substrate/health/ready now fails
    Note over H: wait drainDelay
    H->>CT: drain(requestDrainTimeout)
    opt deadline expired
        CT->>CT: cancel remaining calls, allow up to 1s for cleanup
    end
    Note over H: state = STOPPING
    H->>L: stop each Ktor server in reverse order
    H->>S: stop each started lifecycle in reverse order
    H->>H: onStop actions, reverse order,<br/>all run even if one throws
    Note over H: state = STOPPED
```

The propagation delay runs first. The drain timeout then bounds waiting for accepted work.
Concurrent stop callers wait for the same teardown. Startup rollback runs the same cleanup steps.

---

## 10. Deployment topologies

The projection is identical in both. Only the `EndpointSource` configuration differs.

```mermaid
flowchart TB
    subgraph A["Embedded gateway — one process"]
        direction TB
        ca["public client"]
        subgraph pa["Subsystem process"]
            la1["public listener<br/><i>endpointSource = projection</i>"]
            la2["internal listener<br/><i>registered endpoints</i>"]
            ga["GatewayBinding"]
            sa["services"]
        end
        ia["internal peer"]
        ca --> la1 --> ga --> sa
        ia --> la2 --> sa
    end

    subgraph B["Standalone gateway — separate process"]
        direction TB
        cb["public client"]
        subgraph pb["Gateway process"]
            lb["public listener<br/><i>endpointSource = projection + remote targets</i>"]
            gb["GatewayBinding"]
        end
        subgraph pb2["Subsystem process"]
            lb2["internal listener"]
            sb["services"]
        end
        cb --> lb --> gb -->|"RSocket client binding"| lb2 --> sb
    end
```

**Read:** in both shapes the public port physically cannot reach an unprojected operation — its
listener never installed that endpoint. That is a structural boundary, not a filter someone can forget
to apply. Moving from embedded to standalone means adding `remote(descriptor, protocol)` lines; the
`gateway { }` block does not change. See [Gateway design](gateway.md).
