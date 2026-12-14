package substrate.protocol.jsonrpc

import substrate.host.IHost
import substrate.protocol.contract.IClientProtocol
import substrate.proxy.factory.IProxyFactory
import substrate.proxy.factory.ProxyFactoryBase

class JsonRpcProxyFactory private constructor(
    private val delegate: ProxyFactoryBase,
) : IProxyFactory by delegate {
    constructor(
        port: Int,
        host: String = "localhost",
    ) : this(JsonRpcClientProtocol(host, port))

    private constructor(
        protocol: IClientProtocol,
    ) : this(ProxyFactoryBase(protocol))

    companion object {
        fun forHost(host: IHost): JsonRpcProxyFactory =
            JsonRpcProxyFactory(
                JsonRpcClientProtocol(baseUrl = { "http://localhost:${host.port(JSON_RPC_PROTOCOL_ID)}" }),
            )
                .apply { addInterceptors(host.interceptors) }
    }
}
