package substrate.host

import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.ProtocolListenerDescription
import substrate.protocol.contract.ServiceCatalog
import substrate.protocol.contract.ServiceDescriptor
import substrate.service.IService
import io.ktor.server.application.Application

/** The listener is starting, draining, or already stopped. */
class HostUnavailableException : IllegalStateException("Host is not accepting new calls")

interface IServerProtocol {
    val id: String
    fun install(application: Application, endpoints: List<Endpoint>)
}

/** Resolves the immutable endpoint set installed into one listener when its host opens. */
fun interface EndpointSource {
    fun endpoints(registeredEndpoints: List<Endpoint>): List<Endpoint>

    companion object {
        val Registered: EndpointSource = EndpointSource(List<Endpoint>::toList)
    }
}

/**
 * One protocol on one port, plus any extensions installed alongside it.
 *
 * Extensions belong to the listener they extend, so a host never has to reconcile an extension with
 * a listener it does not own.
 */
data class ProtocolListener(
    val protocol: IServerProtocol,
    val port: Int = 0,
    val host: String = "0.0.0.0",
    val id: String = protocol.id,
    val endpointSource: EndpointSource = EndpointSource.Registered,
    val extensions: List<HostExtension> = emptyList(),
)

/** Additional routes or capabilities installed into the listener that owns this extension. */
interface HostExtension {
    /** Protocol id this extension requires, or `null` when it works on any listener. */
    val requiredProtocolId: String? get() = null

    fun install(application: Application, context: HostExtensionContext)
}

/** Host state an extension can read while serving requests. */
class HostExtensionContext(
    val health: suspend () -> HostHealth = {
        HostHealth(HostState.NEW, ready = false, live = true, services = emptyList())
    },
)

interface IHost {
    val name: String
    val state: HostState

    /** Registers a startup-owned instance. Tags are nonblank and unique within the contract. */
    fun <T : IService> registerService(descriptor: ServiceDescriptor<T>, instance: T, tag: String = "service"): IHost
    suspend fun <T : IService> registerService(
        descriptor: ServiceDescriptor<T>,
        tag: String,
        factory: suspend () -> T,
    ): IHost

    suspend fun <T : IService> registerService(
        descriptor: ServiceDescriptor<T>,
        factory: suspend () -> T,
    ): IHost = registerService(descriptor, "service", factory)

    /**
     * Selects a registered implementation for subsequent invocations; also sets the startup selection.
     * Defaults to "service" when present, otherwise to the sole implementation. Multiple alternatives
     * without "service" require an explicit selection before startup. In-flight calls and
     * streams retain their selected instance. All implementations share the host lifetime.
     */
    fun setActiveImplementation(serviceInterface: String, tag: String): IHost

    suspend fun start(): IHost
    suspend fun stop(): IHost
    suspend fun health(): HostHealth

    /**
     * Registers cleanup to run when the host stops, in reverse registration order. Use it to tie
     * resources a service depends on — a proxy factory, a connection pool — to the host lifetime.
     * Startup rollback also runs these actions. Every action runs even if an earlier one fails.
     */
    fun onStop(action: () -> Unit): IHost

    companion object {
        inline fun <reified T : IService> IHost.registerService(instance: T, tag: String = "service"): IHost =
            missingSubstrateCompilerPlugin()

        suspend inline fun <reified T : IService> IHost.registerService(
            tag: String,
            noinline factory: suspend () -> T,
        ): IHost = missingSubstrateCompilerPlugin()

        suspend inline fun <reified T : IService> IHost.registerService(noinline factory: suspend () -> T): IHost =
            missingSubstrateCompilerPlugin()
    }
    fun addInterceptors(vararg i: IInterceptor): IHost
    fun addInterceptors(interceptors: List<IInterceptor>): IHost

    /** Mandatory client-safe interceptors followed by caller-supplied interceptors. */
    val interceptors: List<IInterceptor>
    val boundListeners: List<ProtocolListenerDescription>

    /** Registered services and resolved listeners. Endpoint sources choose the surface of each listener. */
    fun serviceCatalog(): ServiceCatalog

    fun port(listenerId: String): Int = boundListeners.single { it.listenerId == listenerId }.port
}

@PublishedApi
internal fun missingSubstrateCompilerPlugin(): Nothing = error(
    "Typed Substrate service registration requires the substrate.rpc.compiler plugin; " +
        "without it, pass the generated service descriptor explicitly",
)
