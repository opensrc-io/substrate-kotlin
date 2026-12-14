package substrate.host

import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.Message
import substrate.protocol.contract.ServiceDescription
import substrate.protocol.contract.ServiceDescriptor
import substrate.protocol.contract.ServiceKind
import substrate.service.IService
import substrate.service.IServiceLifecycle
import substrate.service.ServiceHealth
import io.ktor.server.application.Application
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImplementationSwitchTest {
    @Test
    fun `switching routes new invocations while accepted unary and fire-and-forget calls finish`() = runBlocking {
        withTimeout(5_000) {
            for (fireAndForget in listOf(false, true)) {
                val protocol = SwitchProtocol()
                val first = SwitchService("first", blocked = true)
                val second = SwitchService("second")
                val host = Host(protocol)
                    .registerService(SwitchDescriptor, first)
                    .registerService(SwitchDescriptor, second, "simulator")
                    .setActiveImplementation(SwitchDescriptor.address, "service")
                    .start()
                val binding = protocol.endpoints.single().binding
                val running = async {
                    if (fireAndForget) binding.fireAndForget("work", Message("{}", ""))
                    else binding.requestResponse("work", Message("{}", ""))
                }
                try {
                    first.entered.await()
                    host.setActiveImplementation(SwitchDescriptor.address, "simulator")
                    assertEquals("second", binding.requestResponse("work", Message("{}", "")).body)
                    assertFalse(first.stopped)
                    first.release.complete(Unit)
                    running.await()
                    assertEquals(listOf("first"), first.completed)
                    assertEquals(listOf("second"), second.completed)
                    assertEquals(listOf("simulator"), host.serviceCatalog().implementations.filter { it.active }.map { it.tag })
                    assertTrue(first.started && second.started)
                } finally {
                    first.release.complete(Unit)
                    running.cancel()
                    host.stop()
                }
                assertTrue(first.stopped && second.stopped)
            }
        }
    }

    @Test
    fun `streams select at collection and retain their implementation until completion`() = runBlocking {
        withTimeout(5_000) {
            val protocol = SwitchProtocol()
            val first = SwitchService("first", blocked = true)
            val second = SwitchService("second")
            val host = Host(protocol)
                .registerService(SwitchDescriptor, first)
                .registerService(SwitchDescriptor, second, "simulator")
                .setActiveImplementation(SwitchDescriptor.address, "service")
                .start()
            val binding = protocol.endpoints.single().binding
            val cold = binding.requestStream("stream", Message("{}", ""))
            val existing = async { cold.toList() }
            try {
                first.entered.await()
                host.setActiveImplementation(SwitchDescriptor.address, "simulator")
                assertEquals(listOf("second", "second"), cold.toList().map { it.body })
                first.release.complete(Unit)
                assertEquals(listOf("first", "first"), existing.await().map { it.body })
            } finally {
                first.release.complete(Unit)
                existing.cancel()
                host.stop()
            }
        }
    }

    @Test
    fun `registration validates names and requires selection when multiple alternatives lack service`() = runBlocking {
        val host = Host(SwitchProtocol()).registerService(SwitchDescriptor, SwitchService("first"), "emulator")
        assertFailsWith<IllegalArgumentException> { host.registerService(SwitchDescriptor, SwitchService("duplicate"), "emulator") }
        assertFailsWith<IllegalArgumentException> { host.registerService(SwitchDescriptor, SwitchService("blank"), " ") }
        host.registerService(SwitchDescriptor, "simulator") { SwitchService("second") }
        assertFailsWith<IllegalArgumentException> { host.start() }
        assertEquals(HostState.NEW, host.state)
        assertFailsWith<IllegalArgumentException> { host.setActiveImplementation("missing", "service") }
        assertFailsWith<IllegalArgumentException> { host.setActiveImplementation(SwitchDescriptor.address, "missing") }
        host.setActiveImplementation(SwitchDescriptor.address, "simulator").start()
        try {
            assertFailsWith<IllegalStateException> { host.registerService(SwitchDescriptor, SwitchService("late"), "late") }
        } finally {
            host.stop()
        }
        assertFailsWith<IllegalStateException> { host.setActiveImplementation(SwitchDescriptor.address, "service") }
        Unit
    }

    @Test
    fun `service is the default regardless of registration order`() = runBlocking {
        for (tags in listOf(listOf("service", "simulator"), listOf("simulator", "service"), listOf("simulator"))) {
            val protocol = SwitchProtocol()
            val host = Host(protocol)
            tags.forEach { host.registerService(SwitchDescriptor, SwitchService(it), it) }
            val expected = if ("service" in tags) "service" else "simulator"
            assertEquals(expected, host.serviceCatalog().implementations.single { it.active }.tag)
            host.start()
            try {
                assertEquals(expected, protocol.endpoints.single().binding.requestResponse("work", Message("{}", "")).body)
            } finally {
                host.stop()
            }
        }
    }

    @Test
    fun `explicit startup selection takes precedence over service registered later`() = runBlocking {
        val protocol = SwitchProtocol()
        val host = Host(protocol)
            .registerService(SwitchDescriptor, SwitchService("simulator"), "simulator")
            .setActiveImplementation(SwitchDescriptor.address, "simulator")
            .registerService(SwitchDescriptor, SwitchService("service"))
            .start()
        try {
            assertEquals("simulator", protocol.endpoints.single().binding.requestResponse("work", Message("{}", "")).body)
        } finally {
            host.stop()
        }
    }

    @Test
    fun `health identifies alternatives and aggregates the active implementation`() = runBlocking {
        val host = Host(SwitchProtocol())
            .registerService(SwitchDescriptor, SwitchService("first"))
            .registerService(SwitchDescriptor, SwitchService("second", healthy = false), "simulator")
            .setActiveImplementation(SwitchDescriptor.address, "service")
            .start()
        try {
            assertTrue(host.health().ready)
            assertEquals(listOf("service", "simulator"), host.health().services.map { it.tag })
            host.setActiveImplementation(SwitchDescriptor.address, "simulator")
            val health = host.health()
            assertFalse(health.ready)
            assertEquals("simulator", health.services.single { it.active }.tag)
        } finally {
            host.stop()
        }
    }
}

private class SwitchService(val value: String, blocked: Boolean = false, private val healthy: Boolean = true) : IService, IServiceLifecycle {
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>().apply { if (!blocked) complete(Unit) }
    val completed = mutableListOf<String>()
    var started = false
    var stopped = false
    override suspend fun start() { started = true }
    override suspend fun stop() { stopped = true }
    override suspend fun health() = ServiceHealth(ready = healthy, live = healthy)
    suspend fun work(): Message {
        entered.complete(Unit)
        release.await()
        completed += value
        return Message("{}", value)
    }
}

private object SwitchDescriptor : ServiceDescriptor<SwitchService> {
    override val contract = SwitchService::class
    override val description = ServiceDescription("Switch", "test.Switch", ServiceKind.SERVICE, emptyList(), emptyList())
    override fun createClient(binding: IBinding): SwitchService = error("Not used")
    override fun bind(instance: SwitchService): IBinding = object : IBinding {
        override suspend fun fireAndForget(operation: String, message: Message) { instance.work() }
        override suspend fun requestResponse(operation: String, message: Message): Message = instance.work()
        override fun requestStream(operation: String, message: Message): Flow<Message> = flow {
            emit(Message("{}", instance.value))
            emit(instance.work())
        }
    }
}

private class SwitchProtocol : IServerProtocol {
    override val id = "switch-test"
    lateinit var endpoints: List<Endpoint>
    override fun install(application: Application, endpoints: List<Endpoint>) { this.endpoints = endpoints }
}
