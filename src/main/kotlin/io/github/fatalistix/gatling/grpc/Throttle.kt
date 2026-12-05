package io.github.fatalistix.gatling.grpc

import io.gatling.core.actor.ActorRef
import io.gatling.core.controller.throttle.Throttler
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import scala.Function0
import scala.runtime.BoxedUnit

internal object Throttle {
    // The Scala class's InnerClasses entry names Command$ as its enclosing type, but the
    // binary name has only one '$' between Command and ThrottledRequest. Neither javac nor
    // kotlinc can name it directly. Resolve the constructor once, only for throttled runs.
    private val request = MethodHandles.publicLookup().findConstructor(
        Class.forName("io.gatling.core.controller.throttle.Throttler\$Command\$ThrottledRequest")
            .asSubclass(Throttler.Command::class.java),
        MethodType.methodType(Void.TYPE, String::class.java, Function0::class.java),
    )

    fun submit(throttler: ActorRef<Throttler.Command>, scenario: String, start: () -> Unit) {
        val callback = Function0 {
            start()
            BoxedUnit.UNIT
        }
        throttler.`$bang`(request.invoke(scenario, callback) as Throttler.Command)
    }
}
