package substrate.protocol.rsocket

import substrate.protocol.contract.Message
import substrate.protocol.contract.ProtocolException
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

class ConnectionBudgetTest {
    @Test
    fun `a silent handshake and concurrent waiters have bounded acquisition`() = runBlocking {
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { peer ->
            val protocol = RSocketClientProtocol(
                baseUrl = { "ws://127.0.0.1:${peer.localPort}" },
                connectTimeout = 350.milliseconds,
            )
            val binding = protocol.createClientBinding("test")
            suspend fun call() = binding.requestResponse("ping()", Message("{}", ""))
            try {
                withTimeout(3_000) {
                    val first = async { assertFailsWith<ProtocolException> { call() } }
                    val second = async { assertFailsWith<ProtocolException> { call() } }
                    assertFailsWith<TimeoutCancellationException> { withTimeout(50) { call() } }
                    first.await()
                    second.await()
                    peer.soTimeout = 1_000
                    kotlinx.coroutines.withContext(Dispatchers.IO) { peer.accept().close() }
                }
            } finally {
                protocol.close()
            }
        }
    }
}
