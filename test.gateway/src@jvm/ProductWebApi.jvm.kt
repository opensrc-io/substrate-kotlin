package test.gateway

import access.product.contract.IProductAccessDescriptor
import fixture.contract.IWireFixtureDescriptor
import substrate.gateway.contract.gateway
import substrate.gateway.contract.named
import substrate.gateway.endpointSource
import substrate.host.EndpointSource
import substrate.protocol.contract.IClientProtocol
import manager.sales.contract.ISalesManagerDescriptor

val ProductWebApi = gateway("product-web") {
    expose(IProductAccessDescriptor) {
        only(filter, generateRandowProduct)
    }
    expose(ISalesManagerDescriptor) { only(listProducts) }
}

val AliasedProductWebApi = gateway("product-web", version = 2) {
    expose(IProductAccessDescriptor) {
        only(filter.named("find"))
    }
}

val CompatibilityApi = gateway("compatibility", version = 1) {
    expose(IWireFixtureDescriptor, asName = "product-search") {
        only(lookup.named("find-item"), watch.named("watch"), acknowledge.named("ack"))
    }
}

fun productWebRemoteEndpointSource(protocol: IClientProtocol): EndpointSource = ProductWebApi.endpointSource {
    remote(IProductAccessDescriptor, protocol)
    remote(ISalesManagerDescriptor, protocol)
}
