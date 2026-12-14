package substrate.service

/**
 * Build-time index of Substrate contracts declared by one module.
 *
 * The index is generated in contract modules by substrate.contract.ksp. Application
 * and contract code never needs to reference it directly.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
annotation class SubstrateServiceIndex(vararg val services: String)
