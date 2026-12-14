package substrate.rpc.schema.ksp

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSClassDeclaration

const val INDEX_PACKAGE = "substrate.service.index"
private const val INDEX_ANNOTATION = "substrate.service.SubstrateServiceIndex"
private val FRAMEWORK_MARKERS = setOf("substrate.service.IService", "substrate.service.IUtility")

/** Index local declarations only. Consumers also resolve contracts from dependency indexes. */
@OptIn(KspExperimental::class)
fun Resolver.serviceContracts(logger: KSPLogger, includeDependencies: Boolean = true): List<KSClassDeclaration> {
    val marker = getClassDeclarationByName(getKSNameFromString("substrate.service.IService"))
        ?.asStarProjectedType() ?: return emptyList()
    val local = getAllFiles().flatMap { file -> file.declarations.filterIsInstance<KSClassDeclaration>() }
        .flatMap { it.withNestedClasses() }
    val indexed = if (!includeDependencies) emptySequence() else getDeclarationsFromPackage(INDEX_PACKAGE)
        .filterIsInstance<KSClassDeclaration>()
        .flatMap(::indexedServiceNames)
        .mapNotNull { getClassDeclarationByName(getKSNameFromString(it)) }

    return (local + indexed)
        .filter { it.classKind == ClassKind.INTERFACE && it.qualifiedName?.asString() !in FRAMEWORK_MARKERS }
        .filter { marker.isAssignableFrom(it.asStarProjectedType()) }
        .filter {
            if (it.parentDeclaration != null) logger.error("Substrate service interfaces must be top-level", it)
            it.parentDeclaration == null
        }
        .distinctBy { it.qualifiedName?.asString() }
        .sortedBy { it.qualifiedName?.asString() }
        .toList()
}

private fun KSClassDeclaration.withNestedClasses(): Sequence<KSClassDeclaration> = sequence {
    yield(this@withNestedClasses)
    declarations.filterIsInstance<KSClassDeclaration>().forEach { yieldAll(it.withNestedClasses()) }
}

private fun indexedServiceNames(index: KSClassDeclaration): Sequence<String> =
    index.annotations
        .filter { annotation ->
            annotation.annotationType.resolve().declaration.qualifiedName?.asString() == INDEX_ANNOTATION
        }
        .flatMap { annotation ->
            annotation.arguments.asSequence().flatMap { argument ->
                (argument.value as? List<*>)?.asSequence()?.filterIsInstance<String>() ?: emptySequence()
            }
        }
