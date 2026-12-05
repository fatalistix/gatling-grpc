package io.github.fatalistix.gatling.grpc

import io.gatling.javaapi.core.ActionBuilder
import io.gatling.javaapi.core.Session
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.MethodDescriptor.MethodType
import io.grpc.Status
import java.time.Duration
import io.gatling.core.action.builder.ActionBuilder as CoreActionBuilder

fun grpc(name: String): GrpcRequest {
    require(name.isNotBlank()) { "Request name must not be blank" }
    return GrpcRequest(name)
}

class GrpcRequest internal constructor(private val name: String) {
    fun <I : Any, O : Any> unary(method: MethodDescriptor<I, O>, payload: (Session) -> I) =
        request(method, MethodType.UNARY) { listOf(payload(it)) }

    fun <I : Any, O : Any> serverStreaming(method: MethodDescriptor<I, O>, payload: (Session) -> I) =
        request(method, MethodType.SERVER_STREAMING) { listOf(payload(it)) }

    fun <I : Any, O : Any> clientStreaming(method: MethodDescriptor<I, O>, payloads: (Session) -> Iterable<I>) =
        request(method, MethodType.CLIENT_STREAMING, payloads)

    fun <I : Any, O : Any> bidiStreaming(method: MethodDescriptor<I, O>, payloads: (Session) -> Iterable<I>) =
        request(method, MethodType.BIDI_STREAMING, payloads)

    private fun <I : Any, O : Any> request(
        method: MethodDescriptor<I, O>,
        type: MethodType,
        payloads: (Session) -> Iterable<I>,
    ): GrpcCall<I, O> {
        require(method.type == type) { "${method.fullMethodName} is ${method.type}, expected $type" }
        return GrpcCall(CallSpec(name, method, payloads))
    }
}

internal data class CallSpec<I : Any, O : Any>(
    val name: String,
    val method: MethodDescriptor<I, O>,
    val payloads: (Session) -> Iterable<I>,
    val timeout: Duration? = null,
    val metadata: List<(Session) -> Metadata> = emptyList(),
    val expectedStatus: Status.Code = Status.Code.OK,
    val checks: List<Pair<String, (O, Session) -> Boolean>> = emptyList(),
    val expectedCount: Int? = null,
    val saveKey: String? = null,
)

/** Immutable action builder usable directly in scenario.exec and CoreDsl.exec. */
class GrpcCall<I : Any, O : Any> internal constructor(private val spec: CallSpec<I, O>) : ActionBuilder {
    fun deadline(timeout: Duration) = GrpcCall(spec.copy(timeout = validatedDeadline(timeout)))

    fun headers(provider: (Session) -> Metadata) = GrpcCall(spec.copy(metadata = spec.metadata + provider))

    fun expectStatus(code: Status.Code) = GrpcCall(spec.copy(expectedStatus = code))

    /** Apply the predicate to every inbound message. A false result records the label as the error. */
    fun check(label: String, predicate: (O, Session) -> Boolean) =
        GrpcCall(spec.copy(checks = spec.checks + (label to predicate)))

    fun expectMessages(count: Int): GrpcCall<I, O> {
        require(count >= 0) { "Expected message count must be nonnegative" }
        return GrpcCall(spec.copy(expectedCount = count))
    }

    /** Save the last response after a successful RPC. An empty successful stream removes the key. */
    fun saveAs(key: String) = GrpcCall(spec.copy(saveKey = key))

    override fun asScala() = CoreActionBuilder { context, next ->
        val components = context.protocolComponentsRegistry().components(GrpcProtocolKey)
        GrpcAction(spec, components, context, next)
    }
}
