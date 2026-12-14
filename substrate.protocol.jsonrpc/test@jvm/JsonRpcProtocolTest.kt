package substrate.protocol.jsonrpc

import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.Message
import substrate.protocol.contract.decodeRequest
import io.ktor.client.statement.bodyAsText
import kotlin.test.assertTrue
import substrate.protocol.contract.OperationDescription
import substrate.protocol.contract.ServiceDescription
import substrate.protocol.contract.ServiceKind
import substrate.protocol.contract.TypeReference
import substrate.protocol.contract.InteractionType
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals

class JsonRpcProtocolTest {
    @Test
    fun `invalid parameters are distinguished from internal errors and notifications stay silent`() = testApplication {
        val binding = object : IBinding by CancellingBinding {
            override suspend fun requestResponse(operation: String, message: Message): Message {
                val _ = message.decodeRequest<Int>()
                error("backend error")
            }
        }
        application {
            JsonRpcServerProtocol().install(this, listOf(Endpoint(binding, serviceDescription)))
        }
        suspend fun invoke(params: String, id: String) = client.post("/test.ICancellingService") {
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","method":"cancel()","params":$params$id}""")
        }
        val id = ""","id":1"""
        assertTrue("-32602" in invoke("{}", id).bodyAsText())
        assertTrue("-32603" in invoke("1", id).bodyAsText())
        assertEquals(HttpStatusCode.NoContent, invoke("{}", "").status)
    }

    @Test
    fun `service cancellation is preserved by the server request`() = testApplication {
        application {
            JsonRpcServerProtocol().install(this, listOf(Endpoint(CancellingBinding, serviceDescription)))
        }

        val response = client.post("/test.ICancellingService") {
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","method":"cancel()","id":1}""")
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }
}

private val serviceDescription = ServiceDescription(
    name = "ICancellingService",
    address = "test.ICancellingService",
    kind = ServiceKind.SERVICE,
    operations = listOf(
        OperationDescription(
            name = "cancel",
            route = "cancel()",
            parameterName = null,
            request = TypeReference.VoidType,
            response = TypeReference.VoidType,
            interaction = InteractionType.REQUEST_RESPONSE,
        ),
    ),
    types = emptyList(),
)

private object CancellingBinding : IBinding {
    override suspend fun fireAndForget(operation: String, message: Message) = Unit

    override suspend fun requestResponse(operation: String, message: Message): Message =
        throw CancellationException("cancelled")

    override fun requestStream(operation: String, message: Message): Flow<Message> = emptyFlow()
}
