package test.gateway

import fixture.contract.IWireFixtureDescriptor
import fixture.contract.Item
import fixture.contract.Query
import kotlinx.serialization.json.jsonObject
import substrate.gateway.ktor.renderOpenApi
import substrate.protocol.contract.RpcFormat
import substrate.service.Response
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompatibilityTest {
    @Test
    fun `v1 wire identities and JSON values are stable`() {
        assertEquals("fixture.contract.IWireFixture", IWireFixtureDescriptor.address)
        assertEquals(
            listOf("acknowledge(kotlin.String)", "lookup(fixture.contract.Query)", "watch()"),
            IWireFixtureDescriptor.description.operations.map { it.route }.sorted(),
        )
        assertEquals(
            listOf("product-search/find-item", "product-search/watch", "product-search/ack"),
            CompatibilityApi.description.operations.map { it.route },
        )
        val id = "9007199254740993"
        assertEquals("""{"id":"9007199254740993","label":null}""", RpcFormat.encodeToString(Query(id, null)))
        val success = RpcFormat.encodeToString<Response<Item>>(Response.Success(Item.Stock(id)))
        val failure = RpcFormat.encodeToString<Response<Item>>(Response.Failure(emptyList()))
        assertEquals("""{"type":"substrate.service.Response.Success","value":{"type":"stock","id":"9007199254740993"}}""", success)
        assertEquals("""{"type":"substrate.service.Response.Failure","errors":[]}""", failure)
    }

    @Test
    fun `v1 document specializes nested response values and constrains serialized variant tags`() {
        val document = RpcFormat.parseToJsonElement(CompatibilityApi.renderOpenApi()).jsonObject
        val schemas = document.getValue("components").jsonObject.getValue("schemas").jsonObject
        val success = schemas.getValue("substrate.service.Response.Success_fixture.contract.Item").jsonObject
        assertTrue("#/components/schemas/fixture.contract.Item" in success.getValue("properties").jsonObject.getValue("value").toString())
        val response = schemas.getValue("substrate.service.Response_fixture.contract.Item").toString()
        assertTrue(""""const":"substrate.service.Response.Success"""" in response)
        assertTrue(""""const":"substrate.service.Response.Failure"""" in response)
        assertTrue(""""const":"stock"""" in schemas.getValue("fixture.contract.Item").toString())
    }
}
