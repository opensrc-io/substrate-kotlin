# Substrate Service Explorer

Browser UI provided by the `substrate.service.explorer` module. Its `ServiceExplorer`
serves bundled resources by default, delegates an optional development-directory
override to the general `substrate.host.webapp` host, reads the registered service
catalog from `IActuator.catalog()`, and invokes services with
`@opensrc/substrate-rpc-sdk-rsocket`. There is no separate HTTP catalog endpoint.

The Service Explorer is a normal npm web application. Its build writes
`index.html` and the bundled JavaScript to `dist/`, synchronizes JVM resources,
and generates the compressed Native asset projection in `substrate.service.explorer`.
Rebuild after changing the frontend:

```shell
cd typescript
npm install
npm run build
```

The checked-in actuator client comes from KSP. After changing the actuator contract or generator,
run these commands at the repository root. Verification compares the client and bundled assets
byte for byte without rewriting them.

```shell
./kotlin build -p jvm -m test.test-system
cp build/generated/test.test-system/main/resources/ksp/substrate/actuator/IActuator.ts typescript/service-explorer/src/generated/IActuator.ts
(cd typescript && npm run build)
```

## Development

Custom hosts can configure `ServiceExplorer` to read the development bundle from
disk instead of its bundled resources:

```kotlin
import substrate.service.explorer.ServiceExplorer

install(
    ServiceExplorer(
        developmentDirectory = "typescript/service-explorer/dist",
    ),
)
```

Then keep this watcher running:

```shell
npm run dev
```

Edit `src/main.ts` or `index.html`. The watcher updates `dist/`, and Ktor serves
the next request from that directory without rebuilding or restarting Kotlin.
Refresh the browser after a rebuild.
