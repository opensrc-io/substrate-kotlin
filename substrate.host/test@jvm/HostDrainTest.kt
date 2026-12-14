package substrate.host

import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.InteractionType
import substrate.protocol.contract.Message
import substrate.protocol.contract.OperationDescription
import substrate.protocol.contract.ServiceDescription
import substrate.protocol.contract.ServiceDescriptor
import substrate.protocol.contract.ServiceKind
import substrate.protocol.contract.TypeReference
import substrate.service.IService
import substrate.service.IServiceLifecycle
import io.ktor.server.application.Application
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.time.Duration.Companion.milliseconds
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class HostDrainTest {
    @Test
    fun `drain timeout cancels accepted work before closing a cooperative service`() = runBlocking {
        val events = mutableListOf<String>()
        val service = BlockingService(events)
        val protocol = CapturingProtocol()
        val host = Host(protocol, requestDrainTimeout = 20.milliseconds)
            .registerService(BlockingServiceDescriptor, service)
            .start()
        val call = async { protocol.endpoints.single().binding.requestResponse("work()", Message("{}", "")) }
        service.accepted.await()
        host.stop()
        call.join()
        assertTrue(call.isCancelled)
        assertEquals(listOf("work:start", "work:end", "service:stop"), events)
    }

    @Test
    fun `stop rejects new calls and lets accepted work finish before service shutdown`() = runBlocking {
        val events = mutableListOf<String>()
        val service = BlockingService(events)
        val protocol = CapturingProtocol()
        val host = Host(protocol)
            .registerService(BlockingServiceDescriptor, service)
            .start()
        val binding = protocol.endpoints.single().binding
        val acceptedCall = async { binding.requestResponse("work()", Message("{}", "")) }
        service.accepted.await()
        val stopping = async { host.stop() }
        while (host.state == HostState.READY) yield()

        val secondStop = async(start = CoroutineStart.UNDISPATCHED) { host.stop() }
        try {
            assertFalse(secondStop.isCompleted)
            assertEquals(HostState.DRAINING, host.state)
            assertFailsWith<IllegalStateException> {
                binding.requestResponse("work()", Message("{}", ""))
            }
            service.release.complete(Unit)
            acceptedCall.await()
            stopping.await()
            secondStop.await()

            assertEquals(listOf("work:start", "work:end", "service:stop"), events)
        } finally {
            service.release.complete(Unit)
            acceptedCall.cancel()
            val _ = runCatching { stopping.await() }
            val _ = runCatching { host.stop() }
        }
    }
}

private interface IBlockingService : IService {
    suspend fun work()
}

private class BlockingService(
    private val events: MutableList<String>,
) : IBlockingService, IServiceLifecycle {
    val accepted = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    private var calls = 0

    override suspend fun work() {
        calls += 1
        if (calls > 1) return
        events += "work:start"
        accepted.complete(Unit)
        try {
            release.await()
        } finally {
            events += "work:end"
        }
    }

    override suspend fun stop() {
        events += "service:stop"
    }
}

private object BlockingServiceDescriptor : ServiceDescriptor<IBlockingService> {
    override val contract = IBlockingService::class
    override val description = ServiceDescription(
        name = "IBlockingService",
        address = "test.IBlockingService",
        kind = ServiceKind.SERVICE,
        operations = listOf(
            OperationDescription(
                name = "work",
                route = "work()",
                parameterName = null,
                request = TypeReference.VoidType,
                response = TypeReference.VoidType,
                interaction = InteractionType.REQUEST_RESPONSE,
            ),
        ),
        types = emptyList(),
    )

    override fun createClient(binding: IBinding): IBlockingService = error("Not needed by this test")

    override fun bind(instance: IBlockingService): IBinding = object : IBinding {
        override suspend fun fireAndForget(operation: String, message: Message) = Unit

        override suspend fun requestResponse(operation: String, message: Message): Message {
            check(operation == "work()")
            instance.work()
            return Message("{}", "")
        }

        override fun requestStream(operation: String, message: Message): Flow<Message> = emptyFlow()
    }
}

private class CapturingProtocol : IServerProtocol {
    override val id: String = "capturing"
    lateinit var endpoints: List<Endpoint>

    override fun install(application: Application, endpoints: List<Endpoint>) {
        this.endpoints = endpoints
    }
}
