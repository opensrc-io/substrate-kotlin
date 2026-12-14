package substrate.host

import substrate.protocol.contract.IInterceptor
import substrate.protocol.contract.InterceptorCall
import substrate.protocol.contract.InterceptorChain
import substrate.protocol.contract.Message
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class HostCallTracker(private val state: () -> HostState) {
    private val mutex = Mutex()
    private val calls = mutableSetOf<Job>()
    private val idle = MutableStateFlow(true)
    private var closed = false

    suspend fun startCall(job: Job, allowedWhileDraining: Boolean) = mutex.withLock {
        val phase = state()
        if (closed || !(phase == HostState.READY || (phase == HostState.DRAINING && allowedWhileDraining))) {
            throw HostUnavailableException()
        }
        calls.add(job)
        idle.value = false
    }

    suspend fun finishCall(job: Job) = mutex.withLock {
        calls.remove(job)
        idle.value = calls.isEmpty()
    }

    suspend fun drain(timeout: Duration): Int {
        // Synchronize with a call that observed READY just before the state transition.
        val busy = mutex.withLock { calls.isNotEmpty() }
        if (busy) withTimeoutOrNull(timeout) { idle.first { it } }
        val outstanding = mutex.withLock {
            closed = true
            calls.toList()
        }
        outstanding.forEach { it.cancel() }
        // Give cooperative cancellation a bounded chance to run service finally blocks.
        if (outstanding.isNotEmpty()) withTimeoutOrNull(1.seconds) { idle.first { it } }
        return outstanding.size
    }
}

internal class HostLifecycleInterceptor(
    private val tracker: HostCallTracker,
    private val routes: Set<String>,
    private val allowedWhileDraining: (InterceptorCall) -> Boolean,
) : IInterceptor {
    override fun intercept(call: InterceptorCall, next: InterceptorChain): Flow<Message> = flow {
        // Cancel only this invocation on timeout, never the caller's parent job.
        coroutineScope {
            val job = coroutineContext.job
            tracker.startCall(job, allowedWhileDraining(call))
            try {
                val tracked = if (call.operation in routes) call else call.copy(operationLabel = "unknown")
                emitAll(next(tracked))
            } finally {
                withContext(NonCancellable) { tracker.finishCall(job) }
            }
        }
    }
}
