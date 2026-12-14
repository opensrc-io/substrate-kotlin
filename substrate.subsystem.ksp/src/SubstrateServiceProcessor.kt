package substrate.subsystem.ksp

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.validate
import substrate.rpc.schema.ksp.INDEX_PACKAGE
import substrate.rpc.schema.ksp.Interaction
import substrate.rpc.schema.ksp.KotlinOperation
import substrate.rpc.schema.ksp.serviceContracts
import substrate.rpc.schema.ksp.ModelException
import substrate.rpc.schema.ksp.ServiceModelBuilder
import java.io.OutputStreamWriter

class SubstrateServiceProcessor(environment: SymbolProcessorEnvironment) : SymbolProcessor {
    private val codeGenerator: CodeGenerator = environment.codeGenerator
    private val logger: KSPLogger = environment.logger
    private var indexPackageAnchored = false
    private var generated = false

    @OptIn(KspExperimental::class)
    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (generated) return emptyList()
        val service = resolver.getClassDeclarationByName(resolver.getKSNameFromString("substrate.service.IService"))
            ?: return emptyList()
        val sourceFiles = resolver.getAllFiles().toList()
        val generatedDependencies = Dependencies(aggregating = true, *sourceFiles.toTypedArray())
        if (!indexPackageAnchored) {
            generateIndexPackageAnchor(resolver, generatedDependencies)
            indexPackageAnchored = true
            return emptyList()
        }
        val contracts = resolver.serviceContracts(logger)
        if (contracts.any { !it.validate(apiFeatures = apiFeatures) }) return contracts
        contracts
            .filter { contract ->
                resolver.getClassDeclarationByName(
                    resolver.getKSNameFromString(descriptorQualifiedName(contract)),
                ) == null
            }
            .forEach { contract -> generate(contract, generatedDependencies) }
        generateGatewayProjectionProvider(resolver, sourceFiles, generatedDependencies)
        generated = true
        return emptyList()
    }

    @OptIn(KspExperimental::class)
    private fun generateGatewayProjectionProvider(
        resolver: Resolver,
        sourceFiles: List<com.google.devtools.ksp.symbol.KSFile>,
        dependencies: Dependencies,
    ) {
        val projections = sourceFiles.asSequence()
            .flatMap { file -> file.declarations.asSequence() }
            .filterIsInstance<KSPropertyDeclaration>()
            .filter { property ->
                property.type.resolve().declaration.qualifiedName?.asString() == GATEWAY_PROJECTION
            }
            .sortedBy { property -> property.qualifiedName?.asString() }
            .toList()
        if (projections.isEmpty()) return

        val invalid = projections.firstOrNull { property ->
            Modifier.PRIVATE in property.modifiers || property.isMutable
        }
        if (invalid != null) {
            logger.error(
                "Gateway projection ${invalid.qualifiedName?.asString()} must be a non-private val because the generated build index must reference one static projection.",
                invalid,
            )
            return
        }

        val providerName = "SubstrateGatewayProjectionProvider${resolver.getModuleName().asString().toIdentifier()}"
        val providerQualifiedName = "$GATEWAY_INDEX_PACKAGE.$providerName"
        val output = codeGenerator.createNewFile(dependencies, GATEWAY_INDEX_PACKAGE, providerName)
        OutputStreamWriter(output).use { writer ->
            writer.write(
                """package $GATEWAY_INDEX_PACKAGE

public class $providerName : substrate.gateway.contract.GatewayProjectionProvider {
    override val projections: List<substrate.gateway.contract.GatewayProjection> = listOf(
${projections.joinToString("\n") { property -> "        ${property.qualifiedName!!.asString()}," }}
    )
}
""",
            )
        }

        val serviceFile = codeGenerator.createNewFileByPath(
            dependencies,
            "META-INF/services/$GATEWAY_PROJECTION_PROVIDER",
            extensionName = "",
        )
        OutputStreamWriter(serviceFile).use { writer -> writer.write("$providerQualifiedName\n") }
    }

    @OptIn(KspExperimental::class)
    private fun generateIndexPackageAnchor(resolver: Resolver, dependencies: Dependencies) {
        val anchorName = "SubstrateServiceIndexAnchor${resolver.getModuleName().asString().toIdentifier()}"
        val output = codeGenerator.createNewFile(dependencies, INDEX_PACKAGE, anchorName)
        OutputStreamWriter(output).use { writer ->
            writer.write(
                """package $INDEX_PACKAGE

internal object $anchorName
""",
            )
        }
    }

    private fun generate(contract: KSClassDeclaration, dependencies: Dependencies) {
        val packageName = contract.packageName.asString()
        val contractName = contract.simpleName.asString()
        val descriptorName = "${contractName}Descriptor"
        val address = contract.qualifiedName!!.asString()
        val packageDeclaration = packageName.takeIf { it.isNotBlank() }?.let { "package $it\n" }.orEmpty()
        val model = try {
            ServiceModelBuilder().analyze(contract)
        } catch (exception: ModelException) {
            logger.error(exception.message.orEmpty(), exception.node)
            return
        }
        val functions = model.operations
        val operationProperties = functions.zip(operationPropertyNames(functions.map { it.wire.name }, DESCRIPTOR_MEMBERS))
        val description = ServiceDescriptionRenderer().render(model.schema)
        val output = codeGenerator.createNewFile(
            dependencies,
            packageName,
            descriptorName,
        )
        OutputStreamWriter(output).use { writer ->
            writer.write("""$packageDeclaration

import substrate.protocol.contract.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private class ${contractName}Proxy(
    private val binding: IBinding,
) : $contractName {
    override val log = substrate.logging.Log("${address}Proxy")
${functions.joinToString("\n") { clientMethod(it) }}
}

public object $descriptorName : ServiceDescriptor<$contractName> {
    override val contract = $contractName::class
    override val description = $description
${operationProperties.joinToString("\n") { (function, propertyName) -> operationProperty(contractName, function, propertyName) }}
    override fun createClient(binding: IBinding): $contractName = ${contractName}Proxy(binding)
    override fun bind(instance: $contractName): IBinding = object : IBinding {
        override suspend fun fireAndForget(operation: String, message: Message) {
            when (operation) {
${functions.filter { it.wire.interaction == Interaction.FIRE_AND_FORGET }.joinToString("\n") { serverBranch(it) }}
                else -> error("No fire-and-forget operation: ${'$'}operation")
            }
        }
        override suspend fun requestResponse(operation: String, message: Message): Message = when (operation) {
${functions.filter { it.wire.interaction == Interaction.REQUEST_RESPONSE }.joinToString("\n") { serverBranch(it) }}
            else -> error("No request-response operation: ${'$'}operation")
        }
        override fun requestStream(operation: String, message: Message): Flow<Message> = when (operation) {
${functions.filter { it.wire.interaction == Interaction.REQUEST_STREAM }.joinToString("\n") { serverBranch(it) }}
            else -> error("No request-stream operation: ${'$'}operation")
        }
    }
}
""")
        }
    }

    private fun descriptorQualifiedName(contract: KSClassDeclaration): String =
        contract.packageName.asString().takeIf(String::isNotBlank)?.let { "$it." }.orEmpty() +
            "${contract.simpleName.asString()}Descriptor"

    private fun operationProperty(
        contractName: String,
        operation: KotlinOperation,
        propertyName: String,
    ): String {
        val request = operation.requestType ?: "kotlin.Unit"
        return "    public val $propertyName: OperationDescriptor<$contractName, $request, ${operation.responseType}> = " +
            "OperationDescriptor(address, description.operations.first { it.route == \"${operation.wire.route}\" })"
    }

    private fun clientMethod(operation: KotlinOperation): String {
        val wire = operation.wire
        val params = wire.parameterName?.let { "$it: ${operation.requestType}" }.orEmpty()
        val payload = wire.parameterName?.let { "$it.encodeToMessage()" } ?: "emptyMessage()"
        val args = "(\"${wire.route}\", $payload)"
        val method = "${wire.name}($params)"
        return when (wire.interaction) {
            Interaction.FIRE_AND_FORGET -> "    override suspend fun $method { binding.fireAndForget$args }"
            Interaction.REQUEST_STREAM ->
                "    override fun $method: ${operation.returnType} = binding.requestStream$args.map { it.decode<${operation.responseType}>() }"
            Interaction.REQUEST_RESPONSE -> if (operation.returnType == "kotlin.Unit") {
                "    override suspend fun $method { binding.requestResponse$args }"
            } else {
                "    override suspend fun $method: ${operation.returnType} = binding.requestResponse$args.decode()"
            }
        }
    }

    private fun serverBranch(operation: KotlinOperation): String {
        val argument = operation.requestType?.let { "message.decodeRequest<$it>()" }.orEmpty()
        val call = "instance.${operation.wire.name}($argument)"
        val body = when (operation.wire.interaction) {
            Interaction.FIRE_AND_FORGET -> call
            Interaction.REQUEST_RESPONSE -> "$call.encodeToMessage()"
            Interaction.REQUEST_STREAM -> "$call.map { it.encodeToMessage() }"
        }
        return "                    \"${operation.wire.route}\" -> $body"
    }

    private fun String.toIdentifier(): String {
        val identifier = split(Regex("[^A-Za-z0-9]+"))
            .filter(String::isNotEmpty)
            .joinToString("") { part -> part.replaceFirstChar(Char::uppercaseChar) }
            .ifEmpty { "Module" }
        return if (identifier.first().isLetter()) identifier else "Module$identifier"
    }

    private companion object {
        const val GATEWAY_INDEX_PACKAGE = "substrate.gateway.index"
        const val GATEWAY_PROJECTION = "substrate.gateway.contract.GatewayProjection"
        const val GATEWAY_PROJECTION_PROVIDER = "substrate.gateway.contract.GatewayProjectionProvider"
        val DESCRIPTOR_MEMBERS = setOf("contract", "address", "description", "createClient", "bind")
    }
}
