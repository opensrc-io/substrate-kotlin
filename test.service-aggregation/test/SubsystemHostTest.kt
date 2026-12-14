package test.service.aggregation

import access.product.contract.IProductAccess
import access.product.contract.IProductAccessDescriptor
import access.product.contract.Product
import access.product.contract.ProductCriteria
import access.product.contract.ProductId
import substrate.host.IHost.Companion.registerService
import substrate.host.Host
import substrate.actuator.IActuator
import substrate.actuator.IActuatorDescriptor
import substrate.actuator.registerActuator
import substrate.host.IServerProtocol
import substrate.context.Context
import substrate.logging.Log
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.Message
import substrate.protocol.contract.ServiceDescriptor
import substrate.protocol.contract.ServiceEndpoint
import substrate.protocol.contract.headers
import substrate.proxy.factory.IProxyFactory
import substrate.service.IService
import substrate.stdlib.TimeSpan
import substrate.subsystem.development
import io.ktor.server.application.Application
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubsystemHostTest {
    @Test
    fun `actuator helpers inject only omitted descriptors`() = runBlocking {
        var bindings = 0
        val explicit = object : ServiceDescriptor<IActuator> by IActuatorDescriptor {
            override fun bind(instance: IActuator): IBinding {
                bindings++
                return IActuatorDescriptor.bind(instance)
            }
        }
        val direct = Host(NoopServerProtocol).registerActuator()
        assertEquals(IActuatorDescriptor.address, direct.serviceCatalog().services.single().address)
        Host(NoopServerProtocol).registerActuator(explicit)
        Host.development(actuatorDescriptor = explicit)
        assertEquals(2, bindings)
    }

    @Test
    fun `ordinary descriptor defaults retain Kotlin semantics`() {
        var evaluated = false
        fun fallback(): ServiceDescriptor<IProductAccess> {
            evaluated = true
            return IProductAccessDescriptor
        }
        fun unrelated(descriptor: ServiceDescriptor<IProductAccess> = fallback()) = descriptor.address
        assertEquals(IProductAccessDescriptor.address, unrelated())
        assertTrue(evaluated)
    }

    @Test
    fun `subsystem exports its public service programming surface`() {
        val headers: Map<String, JsonElement> = Message("{}", "").headers()
        val context: Context = Context.Empty
        val log: Log = ExportedService().log
        val timeSpan: TimeSpan? = null

        assertTrue(headers.isEmpty())
        assertTrue(context.isEmpty)
        assertTrue(log.tag.isNotBlank())
        assertEquals(null, timeSpan)
    }

    @Test
    fun `development host includes the standard subsystem tooling`() = runBlocking {
        val host = Host.development()

        assertTrue(dependencyServiceDescriptor.address.isNotBlank())
        assertEquals("Service Host", host.name)
        assertEquals(listOf("127.0.0.1", "127.0.0.1"), host.boundListeners.map { it.host })
        assertTrue(Host.development(bindHost = "0.0.0.0").boundListeners.all { it.host == "0.0.0.0" })
        assertEquals(listOf("IActuator"), host.serviceCatalog().services.map { it.name })
    }

    @Test
    fun `compiler plugin preserves optional and explicit implementation tags`() = runBlocking {
        val host = Host(NoopServerProtocol)
        host.registerService<IProductAccess>(ProductAccessFixture)
        host.registerService<IProductAccess>(ProductAccessFixture, tag = "simulator")
        host.registerService<IProductAccess>(tag = "emulator") { ProductAccessFixture }
        host.setActiveImplementation(IProductAccessDescriptor.address, "emulator")
        assertEquals(listOf("service", "simulator", "emulator"), host.serviceCatalog().implementations.map { it.tag })
        assertEquals("emulator", host.serviceCatalog().implementations.single { it.active }.tag)
    }

    @Test
    fun `generated descriptor exposes typed operation metadata`() {
        assertEquals("filter(access.product.contract.ProductCriteria)", dependencyFilterOperation.description.route)
        assertEquals("generateRandowProduct()", dependencyStreamOperation.description.route)
        assertEquals("notifyProductViewed(kotlin.String)", dependencyFireAndForgetOperation.description.route)
    }

    @Test
    fun `compiler plugin rewrites typed registration and proxy creation`() = runBlocking {
        val host = Host(NoopServerProtocol)
        registerDependencyService(host, ProductAccessFixture)
        val proxyFactory = RecordingProxyFactory()

        dependencyServiceProxy(proxyFactory)

        assertTrue(host.serviceCatalog().services.any { it.address == IProductAccessDescriptor.address })
        assertEquals(IProductAccessDescriptor.address, proxyFactory.createdAddress)
    }
}

private class ExportedService : IService

private object ProductAccessFixture : IProductAccess {
    override suspend fun filter(criteria: ProductCriteria): List<Product> = emptyList()
    override suspend fun findById(request: access.product.contract.FindByIdRequest): ProductId? = null
    override fun generateRandowProduct(): Flow<Product> = emptyFlow()
    override suspend fun store(product: Product) = Unit
    override suspend fun notifyProductViewed(productId: String) = Unit
}

private class RecordingBinding : IBinding {
    override suspend fun fireAndForget(operation: String, message: Message) = Unit

    override suspend fun requestResponse(operation: String, message: Message): Message = message

    override fun requestStream(operation: String, message: Message): Flow<Message> = emptyFlow()
}

private class RecordingProxyFactory : IProxyFactory {
    var createdAddress: String? = null

    override fun <T : IService> create(descriptor: ServiceDescriptor<T>): T {
        createdAddress = descriptor.address
        return descriptor.createClient(RecordingBinding())
    }

    override fun at(endpoint: ServiceEndpoint): IProxyFactory = this
    override fun addInterceptors(vararg i: IInterceptor): IProxyFactory = this
    override fun addInterceptors(i: List<IInterceptor>): IProxyFactory = this
    override fun close() = Unit
}

private object NoopServerProtocol : IServerProtocol {
    override val id: String = "noop"
    override fun install(application: Application, endpoints: List<substrate.protocol.contract.Endpoint>) = Unit
}
