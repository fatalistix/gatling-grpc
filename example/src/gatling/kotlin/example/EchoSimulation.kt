package example

import example.proto.EchoGrpc
import example.proto.EchoMessage
import io.gatling.javaapi.core.CoreDsl.*
import io.github.fatalistix.gatling.grpc.grpc

class EchoSimulation : LocalEcho() {
    private val say = grpc("Say").unary(EchoGrpc.getSayMethod()) { session ->
        message("hello ${session.userId()}")
    }.check("echo matches user") { reply, session -> reply.text == "hello ${session.userId()}" }
        .saveAs("reply")

    private val collect = grpc("Collect").clientStreaming(EchoGrpc.getCollectMethod()) { session ->
        listOf(session.get<EchoMessage>("reply")!!, message("!"))
    }.check("assembled reply") { reply, session -> reply.text == "hello ${session.userId()}!" }

    private val expand = grpc("Expand").serverStreaming(EchoGrpc.getExpandMethod()) { message("abc") }
        .expectMessages(3)
    private val chat = grpc("Chat").bidiStreaming(EchoGrpc.getChatMethod()) {
        listOf(message("a"), message("b"))
    }.expectMessages(2)

    init {
        val users = scenario("Echo users").exec(group("Conversation").on(exec(say, collect, expand, chat)))
        setUp(users.injectOpen(rampUsers(20).during(2))).protocols(endpoint)
            .assertions(global().allRequests().count().`is`(80L), global().failedRequests().count().`is`(0L))
    }
}
