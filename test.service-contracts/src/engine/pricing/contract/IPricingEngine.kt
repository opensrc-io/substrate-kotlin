package engine.pricing.contract

import substrate.service.IService

interface IPricingEngine : IService {
    suspend fun calculatePriceNok(productId: String): Int?
}
