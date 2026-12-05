package example

import example.proto.EchoGrpc
import io.gatling.javaapi.core.CoreDsl.*
import io.github.fatalistix.gatling.grpc.grpc
import io.grpc.Status
import java.time.Duration

/** Exercises Gatling's KO accounting, exit behavior, throttling, and stream edge cases. */
class OutcomeSimulation : LocalEcho() {
    init {
        val say = EchoGrpc.getSayMethod()
        val invalid = grpc("Invalid input").unary(say) { message("") }
        val checked = grpc("Response mismatch").unary(say) { message("abc") }
            .check("expected xyz") { reply, _ -> reply.text == "xyz" }
        val short = grpc("Expired deadline").unary(say) { message("abc") }
            .deadline(Duration.ofNanos(1))
        val badPayload = grpc("Bad payload").unary(say) { error("missing payload") }
        val failures = scenario("Failure outcomes").exec(invalid, checked, short, badPayload)
            .exitHereIfFailed()
            .exec(grpc("Unreachable after KO").unary(say) { message("unexpected") })

        val expected = grpc("Expected rejection").unary(say) { message("") }
            .expectStatus(Status.Code.INVALID_ARGUMENT)
        val empty = grpc("Empty stream").bidiStreaming(EchoGrpc.getChatMethod()) { emptyList() }
            .expectMessages(0)
        val large = grpc("Many messages").bidiStreaming(EchoGrpc.getChatMethod()) {
            (1..256).asSequence().map { message(it.toString()) }.asIterable()
        }.expectMessages(256)
        val success = scenario("Expected outcomes").exec(expected, empty, large)

        setUp(failures.injectOpen(atOnceUsers(1)), success.injectOpen(atOnceUsers(1)))
            .protocols(endpoint)
            .throttle(jumpToRps(20), holdFor(20))
            .assertions(
                global().allRequests().count().`is`(7L),
                global().successfulRequests().count().`is`(3L),
                *listOf("Invalid input", "Response mismatch", "Expired deadline", "Bad payload")
                    .map { details(it).failedRequests().count().`is`(1L) }.toTypedArray(),
            )
    }
}
