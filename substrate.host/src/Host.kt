package substrate.host

import substrate.logging.Log
import substrate.logging.LogTag
import substrate.logging.ServiceLogScope
import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.CallDirection
import substrate.protocol.contract.InterceptorCall
import substrate.protocol.contract.InterceptorChain
import substrate.protocol.contract.InterceptorPipeline
import substrate.protocol.contract.InvalidRequestException
import substrate.protocol.contract.Message
import substrate.protocol.contract.ProtocolListenerDescription
import substrate.protocol.contract.ServiceCatalog
import substrate.protocol.contract.ServiceDescriptor
import substrate.protocol.contract.ServiceImplementationDescription
import substrate.protocol.contract.ServiceKind
import substrate.protocol.contract.interceptors.ContextInterceptor
import substrate.protocol.contract.interceptors.UnhandledExceptionInterceptor
import substrate.service.IService
import substrate.service.IServiceLifecycle
import substrate.service.ServiceHealth
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EngineConnectorBuilder
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds

class Host(
    private val listeners: List<ProtocolListener>,
    override val name: String = "Service Host",
    interceptors: List<IInterceptor> = emptyList(),
    private val healthCheckTimeout: Duration = 5.seconds,
    private val drainDelay: Duration = ZERO,
    private val requestDrainTimeout: Duration = 20.seconds,
) : IHost {
    private val implementations = mutableMapOf<String, ImplementationBinding>()
    private val explicitSelections = mutableSetOf<String>()
    private val endpoints = mutableListOf<Endpoint>()
    private val registeredServices = mutableListOf<RegisteredService>()
    private val startedServiceLifecycles = mutableListOf<IServiceLifecycle>()
    private val runningServers = mutableListOf<RunningServer>()
    private val stopActions = MutableStateFlow<List<() -> Unit>?>(emptyList())
    private val additionalInterceptors = interceptors.toMutableList()
    private val contextInterceptor = ContextInterceptor()
    private val lifecycleState = MutableStateFlow(HostState.NEW)
    private val shutdown = CompletableDeferred<Unit>()
    private val callTracker = HostCallTracker { state }

    /** Interceptors safe to mirror onto clients, in client registration order. */
    override val interceptors: List<IInterceptor>
        get() = listOf(contextInterceptor) + additionalInterceptors

    override val state: HostState get() = lifecycleState.value

    override var boundListeners: List<ProtocolListenerDescription> = requestedListeners()
        private set

    init {
        require(listeners.isNotEmpty()) { "A host must have at least one protocol listener" }
        val duplicateIds = listeners.groupingBy(ProtocolListener::id).eachCount().filterValues { it > 1 }.keys
        require(duplicateIds.isEmpty()) {
            "A listener id may only be used once per host: ${duplicateIds.joinToString()}"
        }
        val duplicatePorts = listeners
            .filter { it.port != 0 }
            .groupingBy { it.port }
            .eachCount()
            .filterValues { it > 1 }
            .keys
        require(duplicatePorts.isEmpty()) {
            "Each protocol listener must use a separate port: ${duplicatePorts.joinToString()}"
        }
    }

    constructor(
        protocol: IServerProtocol,
        vararg additionalProtocols: IServerProtocol,
        name: String = "Service Host",
        healthCheckTimeout: Duration = 5.seconds,
        drainDelay: Duration = ZERO,
        requestDrainTimeout: Duration = 20.seconds,
    ) : this(
        listeners = listOf(protocol, *additionalProtocols).map(::ProtocolListener),
        name = name,
        healthCheckTimeout = healthCheckTimeout,
        drainDelay = drainDelay,
        requestDrainTimeout = requestDrainTimeout,
    )

    constructor(
        name: String = "Service Host",
        healthCheckTimeout: Duration = 5.seconds,
        drainDelay: Duration = ZERO,
        requestDrainTimeout: Duration = 20.seconds,
        configure: HostBuilder.() -> Unit,
    ) : this(
        HostBuilder().apply(configure).build(),
        name,
        healthCheckTimeout,
        drainDelay,
        requestDrainTimeout,
    )

    private constructor(
        configuration: HostConfiguration,
        name: String,
        healthCheckTimeout: Duration,
        drainDelay: Duration,
        requestDrainTimeout: Duration,
    ) : this(
        listeners = configuration.listeners,
        name = name,
        healthCheckTimeout = healthCheckTimeout,
        drainDelay = drainDelay,
        requestDrainTimeout = requestDrainTimeout,
    )

    override fun <T : IService> registerService(
        descriptor: ServiceDescriptor<T>,
        instance: T,
        tag: String,
    ): IHost = apply {
        check(state == HostState.NEW) { "Services can only be registered before the host starts" }
        require(tag.isNotBlank()) { "Implementation tag must not be blank" }
        require(registeredServices.none { it.address == descriptor.address && it.tag == tag }) {
            "An implementation tag may only be registered once per service: ${descriptor.address} [$tag]"
        }
        val serviceBinding = descriptor.bind(instance)
        val serviceLogScope = ServiceLogScope(
            serviceInterface = descriptor.address,
            serviceClassName = instance::class.qualifiedName ?: instance::class.simpleName ?: descriptor.address,
        )
        val exceptionLog = Log(
            LogTag(
                serviceInterface = descriptor.address,
                serviceClassName = instance::class.qualifiedName,
            ),
        )
        // Only instance-specific work belongs here. A projection may forward to this binding
        // or to a remote client, but both enter the public listener pipeline exactly once.
        val reportFailure = UnhandledExceptionInterceptor { call, exception ->
            // A decoder failure is a client input error. Its cause may contain request data.
            if (exception is InvalidRequestException) return@UnhandledExceptionInterceptor
            exceptionLog.error(exception, tag = call.operation) {
                val interaction = call.interactionType.name.lowercase().replace('_', '-')
                "Unhandled exception in $interaction ${call.operation}"
            }
        }
        val interceptorBinding = InterceptorPipeline(
            descriptor.address,
            CallDirection.SERVER,
            listOf(reportFailure, ServiceLogScopeInterceptor(serviceLogScope)),
            serviceBinding,
        )
        val routing = implementations.getOrPut(descriptor.address) {
            ImplementationBinding(tag, interceptorBinding).also {
                endpoints += Endpoint(it, descriptor.description)
            }
        }
        routing.register(tag, interceptorBinding)
        if (tag == "service" && descriptor.address !in explicitSelections) routing.select(tag)
        registeredServices += RegisteredService(descriptor.address, tag, instance as? IServiceLifecycle)
    }

    override suspend fun <T : IService> registerService(
        descriptor: ServiceDescriptor<T>,
        tag: String,
        factory: suspend () -> T,
    ): IHost = registerService(descriptor, factory(), tag)

    override fun setActiveImplementation(serviceInterface: String, tag: String): IHost = apply {
        check(state == HostState.NEW || state == HostState.READY) {
            "Implementations can only be selected before startup or while the host is ready"
        }
        val routing = requireNotNull(implementations[serviceInterface]) {
            "Unknown service: $serviceInterface"
        }
        routing.select(tag)
        if (state == HostState.NEW) explicitSelections += serviceInterface
    }

    override fun addInterceptors(vararg i: IInterceptor): IHost = apply {
        check(state == HostState.NEW && endpoints.isEmpty()) { "Interceptors must be added before services are registered" }
        additionalInterceptors.addAll(i)
    }

    override fun addInterceptors(interceptors: List<IInterceptor>): IHost = apply {
        check(state == HostState.NEW && endpoints.isEmpty()) { "Interceptors must be added before services are registered" }
        additionalInterceptors.addAll(interceptors)
    }

    override suspend fun start(): IHost = apply {
        implementations.forEach { (address, routing) ->
            require(routing.size == 1 || "service" in routing.tags || address in explicitSelections) {
                "Select an active implementation before starting service $address"
            }
        }
        check(lifecycleState.compareAndSet(HostState.NEW, HostState.STARTING)) {
            "Host can only be started once; current state is $state"
        }
        try {
            registeredServices.mapNotNull(RegisteredService::lifecycle).forEach { lifecycle ->
                lifecycle.start()
                startedServiceLifecycles += lifecycle
            }
            openListeners()
            Log("Host").info { serviceCatalog().renderStartupDiagram() }
            lifecycleState.value = HostState.READY
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                releaseResources().forEach(failure::addSuppressed)
                lifecycleState.value = HostState.FAILED
            }
            throw failure
        }
    }

    private fun openListeners() {
        listeners.forEach { config ->
            val running = createServer(config)
            runningServers += running
            running.port = running.start()
        }
        boundListeners = runningServers.map { running ->
            ProtocolListenerDescription(
                protocolId = running.config.protocol.id,
                host = running.config.host,
                port = running.port,
                listenerId = running.config.id,
            )
        }
    }

    override fun onStop(action: () -> Unit): IHost = apply {
        check(state == HostState.NEW || state == HostState.READY) { "Host is already stopping" }
        stopActions.update { actions -> checkNotNull(actions) { "Host is already stopping" } + action }
    }

    override suspend fun stop(): IHost = withContext(NonCancellable) {
        // Startup owns rollback. Only one caller can claim teardown, and no lifecycle
        // lock is held while user callbacks run.
        while (true) {
            val current = lifecycleState.first { it != HostState.STARTING }
            when (current) {
                HostState.STOPPED -> return@withContext this@Host
                HostState.DRAINING, HostState.STOPPING -> {
                    shutdown.await()
                    return@withContext this@Host
                }
                else -> {
                    val next = if (current == HostState.READY) HostState.DRAINING else HostState.STOPPING
                    if (lifecycleState.compareAndSet(current, next)) break
                }
            }
        }
        try {
            if (state == HostState.DRAINING) {
                delay(drainDelay)
                val cancelled = callTracker.drain(requestDrainTimeout)
                if (cancelled > 0) Log("Host").warn { "Drain expired after $requestDrainTimeout, cancelled $cancelled calls" }
            }
            lifecycleState.value = HostState.STOPPING
            val failures = releaseResources()
            failures.firstOrNull()?.let { first ->
                failures.drop(1).forEach(first::addSuppressed)
                throw first
            }
            lifecycleState.value = HostState.STOPPED
            shutdown.complete(Unit)
        } catch (failure: Throwable) {
            lifecycleState.value = HostState.STOPPED
            shutdown.completeExceptionally(failure)
            throw failure
        }
        this@Host
    }

    private suspend fun releaseResources(): List<Throwable> {
        val failures = mutableListOf<Throwable>()
        runningServers.asReversed().forEach { server ->
            runCatching { server.stop() }.exceptionOrNull()?.let(failures::add)
        }
        runningServers.clear()
        boundListeners = requestedListeners()
        startedServiceLifecycles.asReversed().forEach { lifecycle ->
            runCatching { lifecycle.stop() }.exceptionOrNull()?.let(failures::add)
        }
        startedServiceLifecycles.clear()
        stopActions.getAndUpdate { null }.orEmpty().asReversed().forEach { action ->
            runCatching(action).exceptionOrNull()?.let(failures::add)
        }
        return failures
    }

    override suspend fun health(): HostHealth {
        val activeTags = implementations.mapValues { it.value.activeTag }
        val services = coroutineScope {
            registeredServices.map { service ->
                async { service.healthSnapshot(activeTags[service.address] == service.tag) }
            }.awaitAll()
        }
        return HostHealth(
            state = state,
            ready = state == HostState.READY && services.filter(ServiceHealthSnapshot::active).all(ServiceHealthSnapshot::ready),
            live = state != HostState.FAILED && state != HostState.STOPPED &&
                services.filter(ServiceHealthSnapshot::active).all(ServiceHealthSnapshot::live),
            services = services,
        )
    }

    private suspend fun RegisteredService.healthSnapshot(active: Boolean): ServiceHealthSnapshot {
        val health = lifecycle?.let { lifecycle ->
            try {
                withTimeoutOrNull(healthCheckTimeout) { lifecycle.health() }
                    ?: ServiceHealth(
                        ready = false,
                        live = false,
                        detail = "Health check timed out after ${healthCheckTimeout.inWholeMilliseconds}ms",
                    )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                ServiceHealth(ready = false, live = false, detail = failure.message)
            }
        } ?: ServiceHealth.healthy()
        return ServiceHealthSnapshot(
            serviceInterface = address,
            ready = health.ready,
            live = health.live,
            detail = health.detail,
            tag = tag,
            active = active,
        )
    }

    override fun serviceCatalog(): ServiceCatalog = ServiceCatalog(
        name = name,
        services = endpoints.map(Endpoint::description),
        listeners = boundListeners,
        implementations = implementations.flatMap { (address, routing) ->
            val active = routing.activeTag
            routing.tags.map { tag -> ServiceImplementationDescription(address, tag, tag == active) }
        },
    )

    private fun createServer(config: ProtocolListener): RunningServer {
        val listenerEndpoints = config.endpointSource.endpoints(endpoints.toList()).map { endpoint ->
            val routes = endpoint.description.operations.mapTo(mutableSetOf()) { it.route }
            val admission = HostLifecycleInterceptor(callTracker, routes) { call ->
                endpoint.description.kind == ServiceKind.UTILITY && call.operation == "health()" && call.operation in routes
            }
            val pipeline = InterceptorPipeline(
                endpoint.address, CallDirection.SERVER, interceptors + admission, endpoint.binding,
            )
            endpoint.copy(binding = pipeline)
        }
        val server = embeddedServer(
            factory = CIO,
            environment = applicationEnvironment {
                log = kermitKtorLogger("Ktor.${config.protocol.id}")
            },
            configure = {
                connectors.add(EngineConnectorBuilder().apply {
                    host = config.host
                    port = config.port
                })
            },
        ) {
            config.protocol.install(this, listenerEndpoints)
            val context = HostExtensionContext(::health)
            config.extensions.forEach { extension -> extension.install(this, context) }
        }
        return RunningServer(
            config = config,
            startServer = {
                server.start()
                runBlocking { server.engine.resolvedConnectors().single().port }
            },
            stopServer = { server.stop() },
        )
    }

    private fun requestedListeners(): List<ProtocolListenerDescription> = listeners.map { config ->
        ProtocolListenerDescription(config.protocol.id, config.host, config.port, config.id)
    }

    private class RunningServer(
        val config: ProtocolListener,
        val startServer: () -> Int,
        val stopServer: () -> Unit,
    ) {
        var port: Int = config.port
        fun start(): Int = startServer()
        fun stop(): Unit = stopServer()
    }

    private data class RegisteredService(
        val address: String,
        val tag: String,
        val lifecycle: IServiceLifecycle?,
    )

    companion object
}

class HostBuilder internal constructor() {
    private val listeners = mutableListOf<ProtocolListener>()

    fun listen(
        protocol: IServerProtocol,
        port: Int = 0,
        host: String = "0.0.0.0",
        id: String = protocol.id,
        endpointSource: EndpointSource = EndpointSource.Registered,
        configure: ListenerBuilder.() -> Unit = {},
    ): ProtocolListener = ProtocolListener(
        protocol = protocol,
        port = port,
        host = host,
        id = id,
        endpointSource = endpointSource,
        extensions = ListenerBuilder(protocol).apply(configure).build(),
    ).also(listeners::add)

    internal fun build(): HostConfiguration = HostConfiguration(listeners.toList())
}

class ListenerBuilder internal constructor(private val protocol: IServerProtocol) {
    private val extensions = mutableListOf<HostExtension>()

    fun install(extension: HostExtension) {
        val required = extension.requiredProtocolId
        require(required == null || required == protocol.id) {
            "${extension::class.simpleName} requires a $required listener but was installed on ${protocol.id}"
        }
        extensions += extension
    }

    internal fun build(): List<HostExtension> = extensions.toList()
}

internal data class HostConfiguration(
    val listeners: List<ProtocolListener>,
)

private class ServiceLogScopeInterceptor(
    private val scope: ServiceLogScope,
) : IInterceptor {
    override fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message> =
        next(call).flowOn(scope)
}
