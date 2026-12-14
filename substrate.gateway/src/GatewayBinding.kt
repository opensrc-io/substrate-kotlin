package substrate.gateway

import substrate.gateway.contract.GatewayOperationProjection
import substrate.gateway.contract.GatewayProjection
import substrate.gateway.contract.GatewayFailure
import substrate.gateway.contract.GatewayFailureException
import substrate.protocol.contract.Endpoint
import substrate.protocol.contract.IBinding
import substrate.protocol.contract.InteractionType
import substrate.protocol.contract.InvalidRequestException
import substrate.protocol.contract.Message
import substrate.protocol.contract.ServiceDescriptor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.CancellationException

fun GatewayProjection.bind(
    resolve: (ServiceDescriptor<*>) -> IBinding?,
): Endpoint {
    val routes = services.flatMap { service ->
        val target = requireNotNull(resolve(service.descriptor)) {
            "No gateway target for ${service.descriptor.address}"
        }
        service.operations.map { operation ->
            val publicRoute = service.route(operation)
            publicRoute to GatewayRoute(operation, target)
        }
    }.also { entries ->
        val duplicate = entries.groupingBy(Pair<String, GatewayRoute>::first)
            .eachCount()
            .entries
            .firstOrNull { entry -> entry.value > 1 }
        require(duplicate == null) { "Duplicate gateway route: ${duplicate?.key}" }
    }.toMap()

    return Endpoint(binding = GatewayBinding(routes), description = description)
}

private data class GatewayRoute(
    val operation: GatewayOperationProjection,
    val target: IBinding,
)

private class GatewayBinding(
    private val routes: Map<String, GatewayRoute>,
) : IBinding {
    override suspend fun fireAndForget(operation: String, message: Message) {
        val route = route(operation, InteractionType.FIRE_AND_FORGET)
        safely { route.target.fireAndForget(route.operation.description.route, message) }
    }

    override suspend fun requestResponse(operation: String, message: Message): Message {
        val route = route(operation, InteractionType.REQUEST_RESPONSE)
        return safely { route.target.requestResponse(route.operation.description.route, message) }
    }

    override fun requestStream(operation: String, message: Message): Flow<Message> {
        val route = route(operation, InteractionType.REQUEST_STREAM)
        return flow {
            safely { emitAll(route.target.requestStream(route.operation.description.route, message)) }
        }
    }

    private fun route(publicRoute: String, interaction: InteractionType): GatewayRoute {
        val route = routes[publicRoute] ?: throw GatewayOperationNotExposedException(publicRoute)
        if (route.operation.description.interaction != interaction) {
            throw GatewayInteractionException(
                publicRoute = publicRoute,
                expected = route.operation.description.interaction,
                actual = interaction,
            )
        }
        return route
    }

    private suspend fun <Result> safely(block: suspend () -> Result): Result = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: GatewayFailureException) {
        throw failure
    } catch (failure: InvalidRequestException) {
        throw GatewayFailureException(
            GatewayFailure("invalid_request", "Request body does not match the operation"),
            failure,
        )
    } catch (failure: Throwable) {
        throw GatewayFailureException(
            GatewayFailure("internal_error", "The request could not be completed"),
            failure,
        )
    }
}

class GatewayOperationNotExposedException(
    val publicRoute: String,
) : GatewayFailureException(
    GatewayFailure("operation_not_found", "Gateway operation is not exposed", mapOf("operation" to publicRoute)),
)

class GatewayInteractionException(
    val publicRoute: String,
    val expected: InteractionType,
    val actual: InteractionType,
) : GatewayFailureException(
    GatewayFailure("invalid_interaction", "Gateway operation uses a different interaction type"),
)
