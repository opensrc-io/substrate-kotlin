package test.gateway

import fixture.contract.IWireFixture
import fixture.contract.IWireFixtureDescriptor
import fixture.contract.Item
import fixture.contract.Query
import io.ktor.server.application.Application
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import substrate.context.Context
import substrate.context.getOrNull
import substrate.context.set
import substrate.gateway.endpointSource
import substrate.host.EndpointSource
import substrate.host.Host
import substrate.host.HostState
import substrate.host.HostUnavailableException
import substrate.host.IServerProtocol
import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.IClientProtocol
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.InteractionType
import substrate.protocol.contract.ServiceEndpoint
import substrate.protocol.contract.encodeToMessage
import substrate.protocol.contract.emptyMessage
import substrate.protocol.contract.withContext
import substrate.service.Response
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GatewayAdmissionTest {
    @Test
    fun `every listener admits once and tracks all three interactions until stream cancellation`() = runBlocking {
        val descriptor = IWireFixtureDescriptor
        val direct = Capture("direct")
        val local = Capture("local")
        val remote = Capture("remote")
        val custom = Capture("custom")
        val contexts = mutableListOf<String?>()
        var collecting = CompletableDeferred<Unit>()
        val service = object : IWireFixture {
            override suspend fun acknowledge(id: String) {
                contexts += Context.current().getOrNull<String>()
            }

            override suspend fun lookup(query: Query): Response<Item> {
                contexts += Context.current().getOrNull<String>()
                return Response.Success(Item.Stock(query.id))
            }

            override fun watch() = flow<Item> {
                contexts += Context.current().getOrNull<String>()
                collecting.complete(Unit)
                awaitCancellation()
            }
        }
        val target = descriptor.bind(service)
        val client = object : IClientProtocol {
            override fun createClientBinding(address: String, endpoint: ServiceEndpoint?) = target
            override fun close() = Unit
        }
        val observed = mutableListOf<String>()
        val host = Host {
            listen(direct, host = "127.0.0.1")
            listen(local, host = "127.0.0.1", endpointSource = CompatibilityApi.endpointSource())
            listen(remote, host = "127.0.0.1", endpointSource = CompatibilityApi.endpointSource {
                remote(descriptor, client)
            })
            listen(custom, host = "127.0.0.1", endpointSource = EndpointSource {
                listOf(Endpoint(target, descriptor.description))
            })
        }.addInterceptors(IInterceptor { call, next ->
            observed += "${call.service}/${call.operation}"
            next(call)
        }).registerService(descriptor, service).start()

        val context = Context.Empty.set("authenticated")
        val ack = "42".encodeToMessage().withContext(context)
        val query = Query("42", null).encodeToMessage().withContext(context)
        val watch = emptyMessage().withContext(context)
        try {
            val listeners = listOf(direct, local, custom, remote)
            for (listener in listeners) {
                val binding = listener.endpoint.binding
                val operations = listener.endpoint.description.operations.associateBy { it.interaction }
                val send = operations.getValue(InteractionType.FIRE_AND_FORGET).route
                val request = operations.getValue(InteractionType.REQUEST_RESPONSE).route
                val stream = operations.getValue(InteractionType.REQUEST_STREAM).route
                collecting = CompletableDeferred()
                binding.fireAndForget(send, ack)
                binding.requestResponse(request, query)
                val job = async { binding.requestStream(stream, watch).collect() }
                withTimeout(5000) { collecting.await() }
                if (listener === remote) {
                    val stop = async(start = CoroutineStart.UNDISPATCHED) { host.stop() }
                    assertEquals(HostState.DRAINING, host.state)
                    assertFailsWith<HostUnavailableException> { binding.fireAndForget(send, ack) }
                    assertFailsWith<HostUnavailableException> { binding.requestResponse(request, query) }
                    assertFailsWith<HostUnavailableException> { binding.requestStream(stream, watch).collect() }
                    job.cancelAndJoin()
                    withTimeout(5000) { stop.await() }
                } else {
                    job.cancelAndJoin()
                }
                assertEquals(listOf(send, request, stream).map { "${listener.endpoint.address}/$it" }, observed.toList())
                observed.clear()
            }
            assertEquals(List<String?>(12) { "authenticated" }, contexts.toList())
        } finally {
            host.stop()
        }
    }

    private class Capture(override val id: String) : IServerProtocol {
        lateinit var endpoint: Endpoint
        override fun install(application: Application, endpoints: List<Endpoint>) {
            endpoint = endpoints.single()
        }
    }
}
