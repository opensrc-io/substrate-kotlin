package substrate.actuator

import substrate.host.HostHealth
import substrate.protocol.contract.ServiceCatalog
import substrate.protocol.contract.serviceAddressOf
import substrate.service.IService
import substrate.service.IUtility
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

interface IActuator : IUtility {
    suspend fun catalog(): ServiceCatalog
    suspend fun health(): HostHealth
    suspend fun setActiveImplementation(selection: ImplementationSelection): ServiceCatalog

    fun logTail(serviceInterface: String): Flow<LogTailEntry>
}

inline fun <reified T : IService> IActuator.logTail(): Flow<LogTailEntry> =
    logTail(serviceAddressOf<T>())

/** Selects an already registered implementation on this host. */
@Serializable
data class ImplementationSelection(val serviceInterface: String, val tag: String)
