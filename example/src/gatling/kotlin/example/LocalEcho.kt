package example

import example.proto.EchoGrpc
import example.proto.EchoMessage
import io.gatling.javaapi.core.Simulation
import io.github.fatalistix.gatling.grpc.grpcProtocol
import io.grpc.ManagedChannelBuilder
import io.grpc.Status
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import io.grpc.stub.StreamObserver
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit

internal fun message(text: String): EchoMessage = EchoMessage.newBuilder().setText(text).build()

private class EchoService : EchoGrpc.EchoImplBase() {
    override fun say(request: EchoMessage, reply: StreamObserver<EchoMessage>) {
        if (request.text.isEmpty()) {
            reply.onError(Status.INVALID_ARGUMENT.withDescription("text is required").asRuntimeException())
        } else {
            reply.onNext(request)
            reply.onCompleted()
        }
    }

    override fun expand(request: EchoMessage, reply: StreamObserver<EchoMessage>) {
        request.text.forEach { reply.onNext(message(it.toString())) }
        reply.onCompleted()
    }

    override fun collect(reply: StreamObserver<EchoMessage>): StreamObserver<EchoMessage> {
        val text = StringBuilder()
        return object : StreamObserver<EchoMessage> {
            override fun onNext(value: EchoMessage) { text.append(value.text) }
            override fun onError(error: Throwable) = Unit
            override fun onCompleted() {
                reply.onNext(message(text.toString()))
                reply.onCompleted()
            }
        }
    }

    override fun chat(reply: StreamObserver<EchoMessage>) = object : StreamObserver<EchoMessage> {
        override fun onNext(value: EchoMessage) = reply.onNext(value)
        override fun onError(error: Throwable) = Unit
        override fun onCompleted() = reply.onCompleted()
    }
}

abstract class LocalEcho : Simulation() {
    private val server = lazy {
        NettyServerBuilder.forAddress(InetSocketAddress("127.0.0.1", 0))
            .addService(EchoService()).build().start()
    }

    protected val endpoint = grpcProtocol {
        ManagedChannelBuilder.forAddress("127.0.0.1", server.value.port).usePlaintext().build()
    }

    override fun after() {
        if (server.isInitialized()) server.value.shutdownNow().awaitTermination(5, TimeUnit.SECONDS)
    }
}
