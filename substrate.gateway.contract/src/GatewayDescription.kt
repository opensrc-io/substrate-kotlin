package substrate.gateway.contract

import substrate.protocol.contract.ServiceDescription
import substrate.protocol.contract.ServiceKind
import substrate.protocol.contract.TypeDescription
import substrate.protocol.contract.TypeReference

/** Keep only definitions reachable from the public operations, including recursive DTOs. */
internal fun GatewayProjection.describe(): ServiceDescription {
    val types = mutableMapOf<String, TypeDescription>()
    val operations = services.flatMap { service ->
        val definitions = service.descriptor.description.types.associateBy(TypeDescription::name)
        val visited = mutableSetOf<String>()

        fun visit(ref: TypeReference) {
            when (ref) {
                is TypeReference.ArrayType -> visit(ref.element)
                is TypeReference.Nullable -> visit(ref.value)
                is TypeReference.RecordType -> visit(ref.value)
                is TypeReference.Named -> {
                    ref.arguments.forEach(::visit)
                    if (!visited.add(ref.name)) return
                    val type = requireNotNull(definitions[ref.name]) { "Missing gateway type ${ref.name}" }
                    val existing = types.put(type.name, type)
                    require(existing == null || existing == type) {
                        "Incompatible gateway type descriptions for ${type.name}"
                    }
                    when (type) {
                        is TypeDescription.ObjectType -> type.properties.forEach { visit(it.type) }
                        is TypeDescription.SealedUnion -> type.variants.forEach { visit(it.type) }
                        is TypeDescription.Alias -> visit(type.target)
                        is TypeDescription.StringUnion -> Unit
                    }
                }
                else -> Unit
            }
        }

        service.operations.map { operation ->
            visit(operation.description.request)
            visit(operation.description.response)
            operation.description.copy(name = operation.name, route = service.route(operation))
        }
    }
    return ServiceDescription(name, address, ServiceKind.SERVICE, operations, types.values.sortedBy { it.name })
}
