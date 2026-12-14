package substrate.protocol.rsocket

import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.cio.CIO

internal actual val rSocketClientEngine: HttpClientEngineFactory<*> = CIO
