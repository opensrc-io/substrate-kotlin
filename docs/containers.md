# Building a JVM container image

The local [Jib plugin](../substrate.build.jib) packages a runnable JVM application and its runtime
dependencies. The [example application](../test.test-system/module.yaml) already enables it.
After [bootstrapping the compiler](../README.md#run-the-example), build a tar file from the repository
root without a Docker daemon.

```sh
./kotlin do jibTar -m test.test-system
```

The task writes `test.test-system-image.tar` in its output directory. The demo binds to loopback
and selects ports at startup. For a deployed service, configure the listener addresses and ports
explicitly. Image port metadata alone does not make a listener reachable.

## Configure an application

In another project, copy the local `substrate.build.jib` module and register it under `modules` and
`plugins` as in [project.yaml](../project.yaml). Enable it in the application module.

```yaml
product: jvm/app

settings:
  jvm:
    mainClass: com.example.CustomerSubsystemKt

plugins:
  substrate.build.jib:
    enabled: true
    image: example/customer-subsystem:dev
    ports: [8080, 8081]
```

| Command | Destination |
| --- | --- |
| `./kotlin do jibTar -m customer.subsystem` | An image tar file |
| `./kotlin do jibDocker -m customer.subsystem` | The local Docker daemon |
| `./kotlin do jibPush -m customer.subsystem` | The registry named in `image` |

The default base is a non-root Java 21 distroless image. Pin `baseImage` by digest for reproducible
builds. The [plugin settings](../substrate.build.jib/src/Settings.kt) also support JVM arguments,
tags, environment variables, and labels. Registry operations use Docker credential discovery.
Use `baseCredentialHelper` or `targetCredentialHelper` to select a named helper. Keep registry
passwords out of module configuration.

## Include a web application

Build the frontend first. Add `extraDirectories` under the existing plugin configuration to copy the
output into its own image layer.

```yaml
plugins:
  substrate.build.jib:
    enabled: true
    image: example/customer-subsystem:dev
    extraDirectories:
      - source: //typescript/customer-ui/dist
        destination: /app/webapps/customer
```

In a host's `listen { ... }` block, mount the copied files with the
[WebApp extension](../substrate.host.webapp/src/WebApp.kt).

```kotlin
install(WebApp(directory = "/app/webapps/customer", mountPath = "/customer"))
```
