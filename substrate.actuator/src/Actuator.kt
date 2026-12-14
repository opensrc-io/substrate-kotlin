package substrate.actuator

import substrate.host.HostHealth
import substrate.host.IHost
import substrate.protocol.contract.ServiceCatalog
import substrate.protocol.contract.ServiceDescriptor
import kotlinx.coroutines.flow.Flow

class Actuator(
    private val catalogProvider: () -> ServiceCatalog,
    private val healthProvider: suspend () -> HostHealth,
    private val implementationSelector: (String, String) -> Unit = { _, _ ->
        error("Implementation selection is not configured")
    },
) : IActuator {
    override suspend fun catalog(): ServiceCatalog = catalogProvider()

    override suspend fun health(): HostHealth = healthProvider()

    override suspend fun setActiveImplementation(selection: ImplementationSelection): ServiceCatalog {
        implementationSelector(selection.serviceInterface, selection.tag)
        return catalogProvider()
    }

    override fun logTail(serviceInterface: String): Flow<LogTailEntry> {
        require(catalogProvider().services.any { it.address == serviceInterface }) { "Unknown service" }
        return LogTail.latest(serviceInterface)
    }
}

fun IHost.registerActuator(
    descriptor: ServiceDescriptor<IActuator> = missingActuatorDescriptor(),
    allowImplementationSwitching: Boolean = false,
): IHost {
    LogTail.install()
    if (allowImplementationSwitching) {
        return registerService(descriptor, Actuator(::serviceCatalog, ::health) { address, tag ->
            setActiveImplementation(address, tag)
        })
    }
    // Advertise only the enabled operations. The instance also rejects direct dispatch by route.
    val readOnly = object : ServiceDescriptor<IActuator> by descriptor {
        override val description = descriptor.description.copy(
            operations = descriptor.description.operations.filterNot { it.name == IActuator::setActiveImplementation.name },
        )
    }
    return registerService(readOnly, Actuator(::serviceCatalog, ::health))
}

private fun missingActuatorDescriptor(): Nothing = error(
    "registerActuator() requires the substrate.rpc.compiler plugin or an explicit IActuator descriptor",
)
