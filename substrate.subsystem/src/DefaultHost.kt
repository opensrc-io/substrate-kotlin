package substrate.subsystem

import substrate.actuator.HealthEndpoints
import substrate.actuator.IActuator
import substrate.actuator.registerActuator
import substrate.host.Host
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.ServiceDescriptor
import substrate.protocol.jsonrpc.JsonRpcServerProtocol
import substrate.protocol.rsocket.RSocketServerProtocol
import substrate.service.explorer.ServiceExplorer
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds

/**
 * Creates a development host with unauthenticated RSocket and JSON-RPC listeners,
 * the actuator service, Kubernetes health endpoints, and the bundled browser-based service
 * explorer. Starts on loopback with read-only diagnostics unless explicitly configured.
 * Call start() after registering services.
 */
fun Host.Companion.development(
    name: String = "Service Host",
    rsocketPort: Int = 0,
    jsonRpcPort: Int = 0,
    interceptors: List<IInterceptor> = emptyList(),
    actuatorDescriptor: ServiceDescriptor<IActuator> = missingActuatorDescriptor(),
    healthCheckTimeout: Duration = 5.seconds,
    drainDelay: Duration = ZERO,
    requestDrainTimeout: Duration = 20.seconds,
    bindHost: String = "127.0.0.1",
    allowImplementationSwitching: Boolean = false,
): Host {
    val host = Host(
        name = name,
        healthCheckTimeout = healthCheckTimeout,
        drainDelay = drainDelay,
        requestDrainTimeout = requestDrainTimeout,
    ) {
        listen(RSocketServerProtocol(), rsocketPort, host = bindHost) {
            install(ServiceExplorer())
            install(HealthEndpoints())
        }
        listen(JsonRpcServerProtocol(), jsonRpcPort, host = bindHost)
    }
    host.addInterceptors(interceptors)
    host.registerActuator(actuatorDescriptor, allowImplementationSwitching)
    return host
}

private fun missingActuatorDescriptor(): Nothing = error(
    "Host.development() requires the substrate.rpc.compiler plugin or an explicit IActuator descriptor",
)
