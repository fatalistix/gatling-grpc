package io.github.fatalistix.gatling.grpc

import io.gatling.core.CoreComponents
import io.gatling.core.config.GatlingConfiguration
import io.gatling.core.protocol.Protocol
import io.gatling.core.protocol.ProtocolComponents
import io.gatling.core.protocol.ProtocolKey
import io.gatling.javaapi.core.ProtocolBuilder
import io.gatling.javaapi.core.Session
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import io.grpc.Metadata
import java.time.Duration
import scala.runtime.BoxedUnit
import io.gatling.core.session.Session as CoreSession
import scala.Function1 as ScalaFunction

/** Configure a shared HTTP/2 channel. TLS uses the JVM's trusted certificates. */
fun grpcProtocol(host: String, port: Int, tls: Boolean = true): GrpcProtocol {
    require(host.isNotBlank()) { "Host must not be blank" }
    require(port in 1..65535) { "Port must be between 1 and 65535" }
    return grpcProtocol {
        ManagedChannelBuilder.forAddress(host, port).apply {
            if (tls) useTransportSecurity() else usePlaintext()
        }.build()
    }
}

/** The factory must return a fresh channel. Gatling closes it at simulation termination. */
fun grpcProtocol(channelFactory: () -> ManagedChannel): GrpcProtocol =
    GrpcProtocol(channelFactory, Duration.ofSeconds(10), emptyList())

class GrpcProtocol internal constructor(
    internal val channelFactory: () -> ManagedChannel,
    internal val timeout: Duration,
    internal val metadata: List<(Session) -> Metadata>,
) : ProtocolBuilder, Protocol {
    override fun protocol(): Protocol = this

    fun deadline(timeout: Duration): GrpcProtocol =
        GrpcProtocol(channelFactory, validatedDeadline(timeout), metadata)

    fun headers(provider: (Session) -> Metadata): GrpcProtocol =
        GrpcProtocol(channelFactory, timeout, metadata + provider)
}

internal fun validatedDeadline(timeout: Duration): Duration {
    require(!timeout.isNegative && !timeout.isZero) { "Deadline must be positive" }
    timeout.toNanos() // Reject durations that cannot be represented by gRPC's deadline API.
    return timeout
}

internal class GrpcComponents(val protocol: GrpcProtocol, val channel: ManagedChannel) : ProtocolComponents {
    override fun onStart(): ScalaFunction<CoreSession, CoreSession> = CoreSession.Identity()
    override fun onExit(): ScalaFunction<CoreSession, BoxedUnit> = ProtocolComponents.NoopOnExit()
}

internal object GrpcProtocolKey : ProtocolKey<GrpcProtocol, GrpcComponents> {
    @Suppress("UNCHECKED_CAST")
    override fun protocolClass() = GrpcProtocol::class.java as Class<Protocol>

    override fun defaultProtocolValue(configuration: GatlingConfiguration): GrpcProtocol =
        error("Configure the gRPC endpoint with .protocols(grpcProtocol(...))")

    override fun newComponents(core: CoreComponents) = ScalaFunction<GrpcProtocol, GrpcComponents> { protocol ->
        val channel = protocol.channelFactory()
        core.actorSystem().registerOnTermination { channel.shutdownNow() }
        GrpcComponents(protocol, channel)
    }
}
