package substrate.actuator

import substrate.host.HostExtension
import substrate.host.HostExtensionContext
import substrate.host.HostHealth
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class HealthEndpoints : HostExtension {
    override fun install(application: Application, context: HostExtensionContext) {
        application.routing {
            get("/substrate/health") {
                call.respondHealth(context.health(), healthy = true)
            }
            get("/substrate/health/ready") {
                val health = context.health()
                call.respondHealth(health, health.ready)
            }
            get("/substrate/health/live") {
                val health = context.health()
                call.respondHealth(health, health.live)
            }
        }
    }
}

private suspend fun io.ktor.server.application.ApplicationCall.respondHealth(
    health: HostHealth,
    healthy: Boolean,
) {
    respondText(
        text = Json.encodeToString(health),
        contentType = ContentType.Application.Json,
        status = if (healthy) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable,
    )
}
