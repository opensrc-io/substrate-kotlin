package test.gateway

import access.product.contract.*
import substrate.gateway.ktor.GatewayHttpDeployment
import substrate.gateway.ktor.renderOpenApi
import kotlinx.serialization.SerializationException
import substrate.context.Context
import substrate.gateway.bind
import substrate.gateway.ktor.GatewayAuthenticator
import substrate.gateway.ktor.GatewayHttpServerProtocol
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.Message
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GatewayHttpTest {
    @Test
    fun `a draining host reports unavailability for unary and streaming clients`() = testApplication {
        val endpoint = ProductWebApi.bind { HttpRecordingBinding() }
        val unavailable = object : IBinding by endpoint.binding {
            override suspend fun requestResponse(operation: String, message: Message): Message =
                throw substrate.host.HostUnavailableException()

            override fun requestStream(operation: String, message: Message): Flow<Message> =
                kotlinx.coroutines.flow.flow { throw substrate.host.HostUnavailableException() }
        }
        application {
            GatewayHttpServerProtocol(GatewayAuthenticator { Context.Empty })
                .install(this, listOf(endpoint.copy(binding = unavailable)))
        }
        val unary = client.post("/api/product-web/productAccess/filter") { setBody("{}") }
        assertEquals(HttpStatusCode.ServiceUnavailable, unary.status)
        assertTrue("unavailable" in unary.bodyAsText())
        val stream = client.post("/api/product-web/sales/listProducts")
        assertTrue("unavailable" in stream.bodyAsText())
    }

    @Test
    fun `generated input errors are bad requests and service errors stay private`() = testApplication {
        var calls = 0
        val target = IProductAccessDescriptor.bind(object : IProductAccess {
            override suspend fun filter(criteria: ProductCriteria): List<Product> {
                calls++
                throw SerializationException("private backend error")
            }
            override fun generateRandowProduct(): Flow<Product> = flowOf()
            override suspend fun store(product: Product) = Unit
            override suspend fun notifyProductViewed(productId: String) = Unit
        })
        val projection = AliasedProductWebApi
        application {
            GatewayHttpServerProtocol(GatewayAuthenticator { Context.Empty })
                .install(this, listOf(projection.bind { target }))
        }
        val path = "/api/product-web/v2/productAccess/find"
        for (body in listOf("{", """{"ids":42}""")) {
            val invalid = client.post(path) { setBody(body) }
            assertEquals(HttpStatusCode.BadRequest, invalid.status)
            assertTrue("invalid_request" in invalid.bodyAsText())
        }
        assertEquals(0, calls)
        val failure = client.post(path) { setBody("{}") }
        assertEquals(HttpStatusCode.InternalServerError, failure.status)
        assertFalse("private" in failure.bodyAsText())
        assertEquals(1, calls)

        val served = client.get("/api/product-web/v2/openapi.json").bodyAsText()
        assertEquals(projection.renderOpenApi(), served)
        assertTrue("2.0.0" in served)
        assertTrue("2.1.0" in projection.renderOpenApi(deployment = GatewayHttpDeployment(apiVersion = "2.1.0")))
    }

    @Test
    fun `conventional HTTP publishes projected operations and generated OpenAPI`() = testApplication {
        val product = HttpRecordingBinding()
        val sales = HttpRecordingBinding(
            stream = flowOf(Message("{}", "{\"id\":\"42\",\"description\":\"Tea\",\"price\":10}")),
        )
        val endpoint = ProductWebApi.bind { descriptor ->
            if (descriptor.description.name == "IProductAccess") product else sales
        }
        application {
            GatewayHttpServerProtocol(
                authenticator = GatewayAuthenticator { Context.Empty },
            ).install(this, listOf(endpoint))
        }

        val response = client.post("/api/product-web/productAccess/filter") {
            contentType(ContentType.Application.Json)
            setBody("{\"ids\":[\"42\"]}")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("{\"accepted\":true}", response.bodyAsText())
        assertEquals("filter(access.product.contract.ProductCriteria)", product.operation)

        val stream = client.post("/api/product-web/sales/listProducts")
        assertEquals(HttpStatusCode.OK, stream.status)
        assertEquals(
            listOf(
                "{\"type\":\"next\",\"data\":{\"id\":\"42\",\"description\":\"Tea\",\"price\":10}}",
                "{\"type\":\"complete\"}",
            ),
            stream.bodyAsText().lineSequence().filter(String::isNotBlank).toList(),
        )

        val hidden = client.post("/api/product-web/productAccess/store") {
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.NotFound, hidden.status)
        assertTrue(hidden.bodyAsText().contains("operation_not_found"))

        val openApi = client.get("/api/product-web/openapi.json").bodyAsText()
        assertTrue(openApi.contains("/api/product-web/productAccess/filter"))
        assertTrue(openApi.contains("access.product.contract.ProductCriteria"))
        assertFalse(openApi.contains("productAccess/store"))
    }
}

private class HttpRecordingBinding(
    private val stream: Flow<Message> = flowOf(),
) : IBinding {
    var operation: String? = null

    override suspend fun fireAndForget(operation: String, message: Message) {
        this.operation = operation
    }

    override suspend fun requestResponse(operation: String, message: Message): Message {
        this.operation = operation
        return Message("{}", "{\"accepted\":true}")
    }

    override fun requestStream(operation: String, message: Message): Flow<Message> {
        this.operation = operation
        return stream
    }
}
