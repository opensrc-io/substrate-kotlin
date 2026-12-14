package substrate.proxy.factory

import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.ServiceEndpoint
import substrate.protocol.contract.ServiceDescriptor
import substrate.service.IService

interface IProxyFactory {
    fun <T : IService> create(descriptor: ServiceDescriptor<T>): T

    /**
     * Returns a lightweight view whose proxies connect to [endpoint]. The view shares this factory's
     * transport, immutable interceptor configuration, binding cache, and lifecycle.
     */
    fun at(endpoint: ServiceEndpoint): IProxyFactory

    /** Adds interceptors before the first proxy is created. Configuration is then frozen. */
    fun addInterceptors(vararg i: IInterceptor): IProxyFactory
    fun addInterceptors(i: List<IInterceptor>): IProxyFactory

    /**
     * Releases the connections shared by the proxies this factory created. Proxies outlive the
     * factory as objects but cannot make calls once it is closed. Closing any endpoint view closes
     * the shared factory; repeated calls are harmless, and no new view or proxy may then be created.
     */
    fun close()
}

inline fun <reified T : IService> IProxyFactory.create(): T = missingSubstrateCompilerPlugin()

@PublishedApi
internal fun missingSubstrateCompilerPlugin(): Nothing = error(
    "Typed Substrate proxy creation requires the substrate.rpc.compiler plugin; " +
        "without it, pass the generated service descriptor explicitly",
)
