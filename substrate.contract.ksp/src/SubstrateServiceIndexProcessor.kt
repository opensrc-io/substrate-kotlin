package substrate.contract.ksp

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import substrate.rpc.schema.ksp.INDEX_PACKAGE
import substrate.rpc.schema.ksp.serviceContracts
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import java.io.OutputStreamWriter

class SubstrateServiceIndexProcessor(environment: SymbolProcessorEnvironment) : SymbolProcessor {
    private val codeGenerator: CodeGenerator = environment.codeGenerator
    private val logger = environment.logger
    private var generated = false

    @OptIn(KspExperimental::class)
    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (generated) return emptyList()
        val contracts = resolver.serviceContracts(logger, includeDependencies = false)

        if (contracts.isNotEmpty()) {
            val moduleId = resolver.getModuleName().asString().toIdentifier()
            val indexName = "SubstrateServiceIndex$moduleId"
            val dependencies = Dependencies(
                aggregating = true,
                *contracts.mapNotNull(KSClassDeclaration::containingFile).toTypedArray(),
            )
            val output = codeGenerator.createNewFile(dependencies, INDEX_PACKAGE, indexName)
            OutputStreamWriter(output).use { writer ->
                val services = contracts.joinToString(",\n") { contract ->
                    "    \"${contract.qualifiedName!!.asString()}\""
                }
                writer.write(
                    """package $INDEX_PACKAGE

import substrate.service.SubstrateServiceIndex

@SubstrateServiceIndex(
$services,
)
public object $indexName
""",
                )
            }
        }

        generated = true
        return emptyList()
    }

    private fun String.toIdentifier(): String {
        val identifier = split(Regex("[^A-Za-z0-9]+"))
            .filter(String::isNotEmpty)
            .joinToString("") { part -> part.replaceFirstChar(Char::uppercaseChar) }
            .ifEmpty { "Module" }
        return if (identifier.first().isLetter()) identifier else "Module$identifier"
    }
}
