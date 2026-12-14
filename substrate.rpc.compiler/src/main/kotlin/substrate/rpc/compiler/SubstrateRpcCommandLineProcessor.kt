package substrate.rpc.compiler

import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi

const val SUBSTRATE_RPC_PLUGIN_ID = "substrate.rpc.compiler"

@OptIn(ExperimentalCompilerApi::class)
class SubstrateRpcCommandLineProcessor : CommandLineProcessor {
    override val pluginId: String = SUBSTRATE_RPC_PLUGIN_ID
    override val pluginOptions: Collection<AbstractCliOption> = emptyList()
}
