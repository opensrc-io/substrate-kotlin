package substrate.rpc.typescript.ksp

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.validate
import substrate.rpc.schema.ksp.serviceContracts
import substrate.rpc.schema.ksp.ModelException
import substrate.rpc.schema.ksp.ServiceModelBuilder
import java.io.OutputStreamWriter

internal class SubstrateTypeScriptProcessor(environment: SymbolProcessorEnvironment) : SymbolProcessor {
    private val codeGenerator: CodeGenerator = environment.codeGenerator
    private val logger: KSPLogger = environment.logger
    private val renderer = TypeScriptRenderer()
    private var generated = false

    @OptIn(KspExperimental::class)
    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (generated) return emptyList()
        val contracts = resolver.serviceContracts(logger)
        val invalid = contracts.filterNot { it.validate(apiFeatures = apiFeatures) }
        if (invalid.isNotEmpty()) return invalid
        contracts.forEach(::generate)
        generated = true
        return emptyList()
    }

    private fun generate(contract: KSClassDeclaration) {
        val model = try {
            ServiceModelBuilder().build(contract)
        } catch (exception: ModelException) {
            logger.error(exception.message.orEmpty(), exception.node)
            return
        }
        val output = codeGenerator.createNewFile(
            contract.containingFile?.let { Dependencies(false, it) } ?: Dependencies.ALL_FILES,
            contract.packageName.asString(),
            contract.simpleName.asString(),
            "ts",
        )
        OutputStreamWriter(output).use { writer -> writer.write(renderer.render(model)) }
    }
}
