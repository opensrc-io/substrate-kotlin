package substrate.proxy.factory

import substrate.protocol.contract.IBinding
import substrate.protocol.contract.IClientProtocol
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.InteractionType
import substrate.protocol.contract.Message
import substrate.protocol.contract.OperationDescription
import substrate.protocol.contract.ServiceDescription
import substrate.protocol.contract.ServiceDescriptor
import substrate.protocol.contract.ServiceEndpoint
import substrate.protocol.contract.ServiceKind
import substrate.protocol.contract.TypeReference
import substrate.service.IService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProxyFactoryBaseTest {
    @Test
    fun `first proxy creation freezes copied interceptor configuration across endpoint views`() = runBlocking {
        val calls = mutableListOf<String>()
        val first = recordingInterceptor("first", calls)
        val late = recordingInterceptor("late", calls)
        val configured = mutableListOf(first)
        val factory = ProxyFactoryBase(RecordingProtocol()).addInterceptors(configured)
        configured += late

        val proxy = factory.at(ServiceEndpoint("example.test", 9000)).create(TestServiceDescriptor)
        proxy.ping()

        assertEquals(listOf("first"), calls)
        assertFailsWith<IllegalStateException> { factory.addInterceptors(late) }
        Unit
    }

    @Test
    fun `existing proxies reject calls after a shared view closes`() = runBlocking {
        val factory = ProxyFactoryBase(RecordingProtocol())
        val proxy = factory.create(TestServiceDescriptor)
        val stream = proxy.watch()
        factory.at(ServiceEndpoint("example.test", 9000)).close()
        assertFailsWith<IllegalStateException> { proxy.ping() }
        assertFailsWith<IllegalStateException> { stream.collect() }
        Unit
    }

    @Test
    fun `closing one view closes the shared factory once and rejects further use`() {
        val protocol = RecordingProtocol()
        val factory = ProxyFactoryBase(protocol)
        val view = factory.at(ServiceEndpoint("example.test", 9000))

        view.close()
        factory.close()

        assertEquals(1, protocol.closeCount)
        assertFailsWith<IllegalStateException> { factory.create(TestServiceDescriptor) }
        assertFailsWith<IllegalStateException> { factory.at(ServiceEndpoint("other.test", 9001)) }
        assertFailsWith<IllegalStateException> { factory.addInterceptors(recordingInterceptor("late", mutableListOf())) }
    }
}

private fun recordingInterceptor(name: String, calls: MutableList<String>) = IInterceptor { call, next ->
    calls += name
    next(call)
}

private interface ITestService : IService {
    suspend fun ping()
    fun watch(): Flow<Message>
}

private object TestServiceDescriptor : ServiceDescriptor<ITestService> {
    override val contract = ITestService::class
    override val description = ServiceDescription(
        name = "ITestService",
        address = "test.ITestService",
        kind = ServiceKind.SERVICE,
        operations = listOf(
            OperationDescription(
                name = "ping",
                route = "ping()",
                parameterName = null,
                request = TypeReference.VoidType,
                response = TypeReference.VoidType,
                interaction = InteractionType.REQUEST_RESPONSE,
            ),
        ),
        types = emptyList(),
    )

    override fun createClient(binding: IBinding): ITestService = object : ITestService {
        override fun watch(): Flow<Message> = binding.requestStream("watch()", Message("{}", ""))

        override suspend fun ping() {
            binding.requestResponse("ping()", Message("{}", ""))
        }
    }

    override fun bind(instance: ITestService): IBinding = error("Not used by this test")
}

private class RecordingProtocol : IClientProtocol {
    var closeCount = 0

    override fun createClientBinding(address: String, endpoint: ServiceEndpoint?): IBinding = RecordingBinding

    override fun close() {
        closeCount++
    }
}

private object RecordingBinding : IBinding {
    override suspend fun fireAndForget(operation: String, message: Message) = Unit
    override suspend fun requestResponse(operation: String, message: Message): Message = Message("{}", "")
    override fun requestStream(operation: String, message: Message): Flow<Message> = emptyFlow()
}
