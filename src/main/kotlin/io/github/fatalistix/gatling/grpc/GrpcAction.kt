package io.github.fatalistix.gatling.grpc

import com.typesafe.scalalogging.Logger
import io.gatling.commons.stats.`KO$`
import io.gatling.commons.stats.`OK$`
import io.gatling.core.action.Action
import io.gatling.core.action.BlockExit
import io.gatling.core.structure.ScenarioContext
import io.gatling.javaapi.core.Session
import io.grpc.CallOptions
import io.grpc.ClientCall
import io.grpc.Metadata
import io.grpc.Status
import java.util.concurrent.TimeUnit
import scala.util.control.NonFatal
import scala.Option
import io.gatling.core.session.Session as CoreSession

internal class GrpcAction<I : Any, O : Any>(
    private val spec: CallSpec<I, O>,
    private val components: GrpcComponents,
    context: ScenarioContext,
    private val successor: Action,
) : Action {
    private val core = context.coreComponents()
    private val throttler = if (context.throttled()) core.throttler().get() else null
    private val log = Logger.apply(org.slf4j.LoggerFactory.getLogger(GrpcAction::class.java))

    override fun name() = spec.name
    private fun statsEngine() = core.statsEngine()
    private fun clock() = core.clock()
    override fun logger() = log
    override fun `com$typesafe$scalalogging$StrictLogging$_setter_$logger_$eq`(logger: Logger) = Unit

    override fun execute(session: CoreSession) {
        val exit = BlockExit.mustExit(session)
        if (exit.isDefined) {
            exit.get().exitBlock(statsEngine(), clock().nowMillis())
            return
        }
        if (throttler == null) {
            Exchange(session).start()
        } else {
            Throttle.submit(throttler, session.scenario()) {
                session.eventLoop().execute { Exchange(session).start() }
            }
        }
    }

    /** All state and callbacks for one call are confined to its virtual user's event loop. */
    private inner class Exchange(private val original: CoreSession) : ClientCall.Listener<O>() {
        private val session = Session(original)
        private val loop = original.eventLoop()
        private var started = clock().nowMillis()
        private lateinit var call: ClientCall<I, O>
        private lateinit var messages: Iterator<I>
        private var halfClosed = false
        private var finished = false
        private var count = 0L
        private var last: O? = null
        private var checkError: String? = null

        fun start() = guarded {
            val headers = Metadata()
            for (provider in components.protocol.metadata) headers.merge(provider(session))
            for (provider in spec.metadata) headers.merge(provider(session))
            messages = spec.payloads(session).iterator()
            val timeout = spec.timeout ?: components.protocol.timeout
            started = clock().nowMillis()
            val options = CallOptions.DEFAULT.withExecutor(loop)
                .withDeadlineAfter(timeout.toNanos(), TimeUnit.NANOSECONDS)
            call = components.channel.newCall(spec.method, options)
            call.start(this, headers)
            call.request(1)
            if (spec.method.type.clientSendsOneMessage()) {
                call.sendMessage(messages.next())
                closeOutbound()
            } else {
                pump()
            }
        }

        override fun onReady() {
            if (!spec.method.type.clientSendsOneMessage()) pump()
        }

        private fun pump() = guarded {
            if (halfClosed) return@guarded
            // Yield between batches so a large, fast producer cannot monopolize the event loop.
            var sent = 0
            while (messages.hasNext()) {
                if (!call.isReady) return@guarded
                if (sent == 32) {
                    loop.execute(::pump)
                    return@guarded
                }
                call.sendMessage(messages.next())
                sent++
            }
            closeOutbound()
        }

        private fun closeOutbound() {
            halfClosed = true
            call.halfClose()
        }

        override fun onMessage(message: O) = guarded {
            count++
            if (spec.saveKey != null) last = message
            if (checkError == null) {
                val failed = spec.checks.firstOrNull { (_, predicate) -> !predicate(message, session) }
                if (failed != null) checkError = "Check failed: ${failed.first}"
            }
            call.request(1)
        }

        override fun onClose(status: Status, trailers: Metadata) {
            val error = when {
                status.code != spec.expectedStatus -> "Expected ${spec.expectedStatus}, received ${status.code}" +
                    (status.description?.let { ": $it" } ?: "")
                checkError != null -> checkError
                status.isOk && spec.method.type.serverSendsOneMessage() && count != 1L ->
                    "Expected one response message, received $count"
                spec.expectedCount != null && count != spec.expectedCount.toLong() ->
                    "Expected ${spec.expectedCount} response messages, received $count"
                else -> null
            }
            finish(status.code.name, error)
        }

        private fun guarded(block: () -> Unit) {
            if (finished) return
            try {
                block()
            } catch (e: Throwable) {
                if (!NonFatal.apply(e)) throw e
                if (::call.isInitialized) call.cancel("Local gRPC action failed", e)
                finish(null, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
        }

        private fun finish(code: String?, error: String?) {
            if (finished) return
            finished = true
            val end = clock().nowMillis()
            statsEngine().logResponse(
                original.scenario(), original.groups(), spec.name, started, end,
                if (error == null) `OK$`.`MODULE$` else `KO$`.`MODULE$`,
                Option.apply(code), Option.apply(error),
            )
            val timed = original.logGroupRequestTimings(started, end)
            val key = spec.saveKey
            val updated = when {
                error != null -> timed.markAsFailed()
                key == null -> timed
                last == null -> timed.remove(key)
                else -> timed.set(key, last)
            }
            successor.`$bang`(updated)
        }
    }
}
