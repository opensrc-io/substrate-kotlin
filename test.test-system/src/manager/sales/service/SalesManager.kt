package manager.sales.service

import access.product.contract.IProductAccess
import access.product.contract.ProductCriteria
import engine.pricing.contract.IPricingEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import manager.sales.contract.ISalesManager
import manager.sales.contract.Product

class SalesManager(
    products: Lazy<IProductAccess>,
    pricing: Lazy<IPricingEngine>,
) : ISalesManager {
    private val productAccess by products
    private val pricingEngine by pricing

    // Nested calls deliberately exercise trace propagation in the reference system.
    override fun listProducts(): Flow<Product> = flow {
        productAccess.filter(ProductCriteria()).forEach { product ->
            val price = pricingEngine.calculatePriceNok(product.id)
            emit(product.toManager(price))
        }
    }
}
