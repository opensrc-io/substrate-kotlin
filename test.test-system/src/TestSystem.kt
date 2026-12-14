import access.product.contract.IProductAccess
import access.product.service.ProductAccessEmulator
import engine.pricing.contract.IPricingEngine
import engine.pricing.service.PricingEngine
import substrate.host.Host
import substrate.host.IHost
import substrate.host.IHost.Companion.registerService
import substrate.logging.Log
import substrate.protocol.contract.IInterceptor
import substrate.protocol.rsocket.RSOCKET_PROTOCOL_ID
import substrate.proxy.factory.create
import substrate.protocol.rsocket.RSocketProxyFactory
import substrate.subsystem.development
import substrate.telemetry.otel.TelemetryResource
import substrate.telemetry.otel.TelemetryRuntime
import substrate.telemetry.otel.export.otlp.OtlpHttpMetricExporter
import substrate.telemetry.otel.export.otlp.OtlpHttpSpanExporter
import substrate.telemetry.otel.metric.RpcMetrics
import substrate.telemetry.otel.trace.BatchSpanProcessor
import kotlinx.coroutines.runBlocking
import manager.sales.contract.ISalesManager
import manager.sales.service.SalesManager

suspend fun startTestSystem(
    interceptors: List<IInterceptor> = emptyList(),
): IHost {
    val host = Host.development(
        name = "Test System",
        allowImplementationSwitching = true,
        interceptors = interceptors,
    )
    // The services below hold this factory, so its connections live exactly as long as the host.
    val proxyFactory = RSocketProxyFactory.forHost(host)
    host.onStop { proxyFactory.close() }

    // The listeners use ephemeral ports, so resolve their addresses only after startup.
    val products = lazy { proxyFactory.create<IProductAccess>() }
    val pricing = lazy { proxyFactory.create<IPricingEngine>() }
    host.registerService<IProductAccess> { ProductAccessEmulator().apply { seedTestData() } }
        .registerService<IPricingEngine> { PricingEngine(products) }
        .registerService<ISalesManager> { SalesManager(products, pricing) }
        .start()

    Log("Host").info {
        "Service Explorer: http://localhost:${host.port(RSOCKET_PROTOCOL_ID)}/"
    }

    return host
}

fun main(): Unit = runBlocking {
    val telemetryExporter = OtlpHttpSpanExporter(endpoint = "http://localhost:4318/v1/traces")
    val telemetryProcessor = BatchSpanProcessor(
        exporter = telemetryExporter,
        onDroppedSpans = { dropped ->
            Log("OpenTelemetry").warn {
                "Dropped ${dropped.count} spans (${dropped.reason}): ${dropped.cause?.message}"
            }
        },
    )
    val rpcMetrics = RpcMetrics(
        exporter = OtlpHttpMetricExporter(endpoint = "http://localhost:4318/v1/metrics"),
        onExportFailure = { error ->
            Log("OpenTelemetry").warn(error) { "Failed to export RPC metrics" }
        },
    )
    val telemetry = TelemetryRuntime(
        spanProcessor = telemetryProcessor,
        resource = TelemetryResource(
            serviceName = "test-system",
            serviceNamespace = "substrate",
            serviceVersion = "0.1.1",
            deploymentEnvironmentName = "local",
        ),
        rpcMetrics = rpcMetrics,
    )
    val system = startTestSystem(
        interceptors = listOf(telemetry.rpcInterceptor(logRpcCalls = true)),
    )
    val proxyFactory = RSocketProxyFactory.forHost(system)

    try {
        proxyFactory.create<ISalesManager>().listProducts().collect {
            Log.info { it }
        }

        Log.info { "press any key to close" }
        val _ = readln()
    } finally {
        proxyFactory.close()
        system.stop()
        telemetry.shutdown()
    }
}
