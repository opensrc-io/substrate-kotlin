package substrate.gateway.ktor

import substrate.gateway.contract.GatewayProjection
import substrate.protocol.contract.InteractionType
import substrate.protocol.contract.OperationDescription
import substrate.protocol.contract.ServiceDescription
import substrate.protocol.contract.TypeDescription
import substrate.protocol.contract.TypeReference
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Generates the same OpenAPI document served by [GatewayHttpServerProtocol], without opening a host. */
fun GatewayProjection.renderOpenApi(
    prefix: String = "/api",
    deployment: GatewayHttpDeployment = GatewayHttpDeployment(),
): String = description.openApiDocument(prefix, deployment).toString()

internal fun ServiceDescription.openApiDocument(
    prefix: String,
    deployment: GatewayHttpDeployment,
): JsonObject = buildJsonObject {
    put("openapi", JsonPrimitive("3.1.0"))
    put("info", buildJsonObject {
        put("title", JsonPrimitive(deployment.title ?: name))
        val version = address.substringAfter("$name/v", "").toIntOrNull() ?: 1
        put("version", deployment.apiVersion ?: "$version.0.0")
    })
    if (deployment.serverUrls.isNotEmpty()) {
        put("servers", buildJsonArray {
            deployment.serverUrls.forEach { url -> add(buildJsonObject { put("url", JsonPrimitive(url)) }) }
        })
    }
    val schemas = OpenApiSchemas(types)
    put("paths", buildJsonObject {
        operations.forEach { operation ->
            val path = "$prefix/$address/${operation.route}"
            put(path, buildJsonObject { put("post", operation.openApiOperation(schemas)) })
        }
    })
    put("components", buildJsonObject {
        put("schemas", buildJsonObject {
            schemas.components.entries.sortedBy { it.key }.forEach { (key, schema) -> put(key, schema) }
            put("GatewayFailure", gatewayFailureSchema())
        })
    })
}

private fun OperationDescription.openApiOperation(schemas: OpenApiSchemas): JsonObject = buildJsonObject {
    put("operationId", JsonPrimitive(route.replace('/', '.')))
    put("responses", buildJsonObject {
        when (interaction) {
            InteractionType.FIRE_AND_FORGET -> put("202", response("Accepted"))
            InteractionType.REQUEST_RESPONSE -> put("200", response("Successful response", schemas.schema(response)))
            InteractionType.REQUEST_STREAM -> put("200", ndjsonResponse(schemas.schema(response)))
        }
        put("400", failureResponse("Invalid request"))
        put("401", failureResponse("Authentication required"))
        put("500", failureResponse("Internal error"))
        put("503", failureResponse("Service unavailable"))
    })
    if (request !is TypeReference.VoidType) {
        put("requestBody", buildJsonObject {
            put("required", JsonPrimitive(true))
            put("content", content("application/json", schemas.schema(request)))
        })
    }
}

private fun response(description: String, type: JsonObject? = null): JsonObject = buildJsonObject {
    put("description", JsonPrimitive(description))
    if (type != null) put("content", content("application/json", type))
}

private fun ndjsonResponse(type: JsonObject): JsonObject = buildJsonObject {
    put("description", JsonPrimitive("Newline-delimited stream of next, complete, or error events"))
    put("content", content("application/x-ndjson", buildJsonObject {
        put("oneOf", buildJsonArray {
            add(taggedObject("next", "data", type))
            add(taggedObject("complete"))
            add(taggedObject("error", "error", reference("GatewayFailure")))
        })
        put("discriminator", buildJsonObject { put("propertyName", JsonPrimitive("type")) })
    }))
}

private fun taggedObject(type: String, valueName: String? = null, valueSchema: JsonElement? = null, discriminator: String = "type"): JsonObject =
    buildJsonObject {
        put("type", JsonPrimitive("object"))
        put("properties", buildJsonObject {
            put(discriminator, buildJsonObject { put("const", JsonPrimitive(type)) })
            if (valueName != null && valueSchema != null) put(valueName, valueSchema)
        })
        put("required", buildJsonArray {
            add(JsonPrimitive(discriminator))
            if (valueName != null) add(JsonPrimitive(valueName))
        })
    }

private fun failureResponse(description: String): JsonObject = buildJsonObject {
    put("description", JsonPrimitive(description))
    put("content", content("application/json", reference("GatewayFailure")))
}

private fun content(mediaType: String, schema: JsonElement): JsonObject = buildJsonObject {
    put(mediaType, buildJsonObject { put("schema", schema) })
}

/** Materialize each applied type once. Assign its component key before following recursive fields. */
private class OpenApiSchemas(types: List<TypeDescription>) {
    private val definitions = types.associateBy { it.name }
    private val keys = mutableMapOf<TypeReference.Named, String>()
    private val reserved = (definitions.keys + "GatewayFailure").toMutableSet()
    val components = mutableMapOf<String, JsonObject>()

    fun schema(type: TypeReference): JsonObject = when (type) {
        TypeReference.StringType -> primitiveSchema("string")
        TypeReference.NumberType -> primitiveSchema("number")
        TypeReference.BooleanType -> primitiveSchema("boolean")
        TypeReference.VoidType -> primitiveSchema("null")
        is TypeReference.Parameter -> error("Unbound type parameter ${type.name}")
        is TypeReference.Named -> reference(component(type))
        is TypeReference.ArrayType -> buildJsonObject {
            put("type", "array")
            put("items", schema(type.element))
        }
        is TypeReference.RecordType -> buildJsonObject {
            put("type", "object")
            put("additionalProperties", schema(type.value))
        }
        is TypeReference.Nullable -> buildJsonObject {
            put("anyOf", JsonArray(listOf(schema(type.value), primitiveSchema("null"))))
        }
    }

    private fun component(ref: TypeReference.Named): String {
        keys[ref]?.let { return it }
        val type = definitions.getValue(ref.name)
        require(type.typeParameters.size == ref.arguments.size) { "Invalid type arguments for ${ref.name}" }
        val parameters = type.typeParameters.zip(ref.arguments).toMap()
        val base = ref.key()
        var name = base
        var suffix = 2
        if (ref.arguments.isNotEmpty() || name == "GatewayFailure") {
            while (!reserved.add(name)) name = "${base}_${suffix++}"
        }
        keys[ref] = name
        components[name] = when (type) {
            is TypeDescription.ObjectType -> buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    type.properties.forEach { put(it.name, schema(it.type.resolve(parameters))) }
                })
                val required = type.properties.filterNot { it.optional }.map { JsonPrimitive(it.name) }
                if (required.isNotEmpty()) put("required", JsonArray(required))
            }
            is TypeDescription.StringUnion -> buildJsonObject {
                put("type", "string")
                put("enum", JsonArray(type.values.map(::JsonPrimitive)))
            }
            is TypeDescription.SealedUnion -> {
                val variants = type.variants.associate { variant ->
                    variant.serialName to component(variant.type.resolve(parameters) as TypeReference.Named)
                }
                buildJsonObject {
                    put("oneOf", buildJsonArray {
                        variants.forEach { (tag, key) ->
                            add(buildJsonObject {
                                put("allOf", JsonArray(listOf(reference(key), taggedObject(tag, discriminator = type.discriminator))))
                            })
                        }
                    })
                    put("discriminator", buildJsonObject {
                        put("propertyName", type.discriminator)
                        put("mapping", buildJsonObject {
                            variants.forEach { (tag, key) -> put(tag, "#/components/schemas/$key") }
                        })
                    })
                }
            }
            is TypeDescription.Alias -> schema(type.target.resolve(parameters))
        }
        return name
    }
}

private fun TypeReference.resolve(parameters: Map<String, TypeReference>): TypeReference = when (this) {
    is TypeReference.Parameter -> parameters.getValue(name)
    is TypeReference.Named -> copy(arguments = arguments.map { it.resolve(parameters) })
    is TypeReference.ArrayType -> copy(element = element.resolve(parameters))
    is TypeReference.RecordType -> copy(value = value.resolve(parameters))
    is TypeReference.Nullable -> copy(value = value.resolve(parameters))
    else -> this
}

private fun TypeReference.key(): String = when (this) {
    is TypeReference.Named -> name + arguments.joinToString("") { "_${it.key()}" }
    is TypeReference.ArrayType -> "Array_${element.key()}"
    is TypeReference.RecordType -> "Record_${value.key()}"
    is TypeReference.Nullable -> "Nullable_${value.key()}"
    is TypeReference.Parameter -> error("Unbound type parameter $name")
    TypeReference.StringType -> "String"
    TypeReference.NumberType -> "Number"
    TypeReference.BooleanType -> "Boolean"
    TypeReference.VoidType -> "Void"
}

private fun gatewayFailureSchema(): JsonObject = buildJsonObject {
    put("type", JsonPrimitive("object"))
    put("properties", buildJsonObject {
        put("code", primitiveSchema("string"))
        put("message", primitiveSchema("string"))
        put("details", buildJsonObject {
            put("type", JsonPrimitive("object"))
            put("additionalProperties", primitiveSchema("string"))
        })
    })
    put("required", JsonArray(listOf(JsonPrimitive("code"), JsonPrimitive("message"))))
}

private fun primitiveSchema(type: String): JsonObject = buildJsonObject { put("type", JsonPrimitive(type)) }

private fun reference(name: String): JsonObject = buildJsonObject {
    put("\$ref", JsonPrimitive("#/components/schemas/${name.replace("~", "~0").replace("/", "~1")}"))
}
