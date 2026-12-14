package engine.pricing.service

import access.product.contract.IProductAccess
import access.product.contract.ProductCriteria
import access.product.contract.Product
import engine.pricing.contract.IPricingEngine
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

class PricingEngine(products: Lazy<IProductAccess>) : IPricingEngine {
    private val productAccess by products

    override suspend fun calculatePriceNok(productId: String): Int? {
        val product = productAccess.filter(ProductCriteria.id(productId)).singleOrNull()
        // Keep pricing visible as a child span in the tracing example.
        delay(300.milliseconds)
        return when (product) {
            is Product.Bike -> 3500
            is Product.Car -> 250000
            null -> null
        }
    }
}
