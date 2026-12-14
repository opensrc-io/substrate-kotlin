package substrate.protocol.contract.interceptors

import substrate.context.Context
import substrate.protocol.contract.CallDirection
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.InterceptorCall
import substrate.protocol.contract.InterceptorChain
import substrate.protocol.contract.Message
import substrate.protocol.contract.context
import substrate.protocol.contract.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Propagates the ambient [Context] through the reserved context message header. */
class ContextInterceptor : IInterceptor {
    override fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message> = flow {
        val context = when (call.direction) {
            CallDirection.CLIENT -> Context.current()
            CallDirection.SERVER -> call.message.context()
        }
        val message = when (call.direction) {
            CallDirection.CLIENT -> call.message.withContext(context.takeUnless(Context::isEmpty))
            CallDirection.SERVER -> call.message
        }

        emitAll(next(call.copy(message = message)).flowOn(context))
    }
}
