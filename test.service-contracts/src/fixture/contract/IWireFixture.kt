package fixture.contract

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import substrate.service.FireAndForget
import substrate.service.IService
import substrate.service.Response

/** Versioned compatibility sample for clients and gateways. Keep public IDs as decimal strings. */
interface IWireFixture : IService {
    suspend fun lookup(query: Query): Response<Item>
    fun watch(): Flow<Item>
    @FireAndForget
    suspend fun acknowledge(id: String)
}

@Serializable
data class Query(val id: String, val label: String?)

@Serializable
sealed interface Item {
    @Serializable
    @SerialName("stock")
    data class Stock(val id: String) : Item
}
