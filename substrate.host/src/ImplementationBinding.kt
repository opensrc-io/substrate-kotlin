@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package substrate.host

import substrate.protocol.contract.IBinding
import substrate.protocol.contract.Message
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlin.concurrent.atomics.AtomicReference

/** Registration is startup-only; selection is atomic and read once per invocation. */
internal class ImplementationBinding(tag: String, binding: IBinding) : IBinding {
    private data class Target(val tag: String, val binding: IBinding)

    private val bindings = linkedMapOf(tag to binding)
    private val active = AtomicReference(Target(tag, binding))
    val activeTag: String get() = active.load().tag
    val tags: Set<String> get() = bindings.keys
    val size: Int get() = bindings.size

    fun register(tag: String, binding: IBinding) {
        bindings[tag] = binding
    }

    fun select(tag: String) {
        val binding = requireNotNull(bindings[tag]) { "Unknown implementation tag: $tag" }
        active.store(Target(tag, binding))
    }

    override suspend fun fireAndForget(operation: String, message: Message) =
        active.load().binding.fireAndForget(operation, message)

    override suspend fun requestResponse(operation: String, message: Message): Message =
        active.load().binding.requestResponse(operation, message)

    override fun requestStream(operation: String, message: Message): Flow<Message> = flow {
        emitAll(active.load().binding.requestStream(operation, message))
    }
}
