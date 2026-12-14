package substrate.protocol.contract.interceptors

import substrate.protocol.contract.CallDirection
import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.InterceptorCall
import substrate.protocol.contract.InterceptorChain
import substrate.protocol.contract.Message
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object Rot13Interceptor : IInterceptor {
    fun String.rot13(): String = map {
        when (it) {
            in 'A'..'Z' -> 'A' + (it - 'A' + 13) % 26
            in 'a'..'z' -> 'a' + (it - 'a' + 13) % 26
            else -> it
        }
    }.joinToString("")

    private fun transform(message: Message): Message = message.copy(
        header = message.header.rot13(),
        body = message.body.rot13()
    )

    override fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message> =
        next(call.copy(message = transform(call.message))).map(::transform)
}

internal object Encryption : IInterceptor {
    fun String.encrypt(): String = map { it + 3 }.joinToString("")
    fun String.decrypt(): String = map { it - 3 }.joinToString("")

    private fun encrypt(message: Message): Message =
        Message(header = message.header.encrypt(), body = message.body.encrypt())

    private fun decrypt(message: Message): Message =
        Message(header = message.header.decrypt(), body = message.body.decrypt())

    override fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message> {
        val request = when (call.direction) {
            CallDirection.CLIENT -> encrypt(call.message)
            CallDirection.SERVER -> decrypt(call.message)
        }
        return next(call.copy(message = request)).map { response ->
            when (call.direction) {
                CallDirection.CLIENT -> decrypt(response)
                CallDirection.SERVER -> encrypt(response)
            }
        }
    }
}
