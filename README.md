# gatling-grpc

A Kotlin protocol plugin for load testing gRPC services with Gatling Community 3.16.1. Use generated gRPC Java method descriptors in normal Gatling scenarios. Unary, server streaming, client streaming, and bidirectional streaming calls all produce native Gatling request metrics and HTML reports.

## Run the example

Use JDK 21. The included wrapper downloads Gradle 9.9.3.

```sh
./gradlew :example:gatlingRun --simulation example.EchoSimulation
```

The example starts an echo server on a temporary loopback port, ramps up 20 users over two seconds, and runs four RPCs per user. Gatling prints the path to `example/build/reports/gatling/<run>/index.html`. Open it to see throughput, latency percentiles, errors, and the breakdown by request and group.

Run `./gradlew build` to build the library and execute both local verification simulations. The outcome simulation deliberately triggers four failures and asserts that Gatling records each one. The library JAR and sources are in `build/libs/`.

## Use the plugin in another project

Published versions are available from Maven Central. Add `mavenCentral()` to dependency resolution and add the library to the Gatling source set in `build.gradle.kts`. To try the current checkout locally, run `./gradlew publishToMavenLocal` here and add `mavenLocal()` to the consuming build.

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("io.gatling.gradle") version "3.16.1"
}

kotlin { jvmToolchain(21) }

dependencies {
    gatlingImplementation("io.github.fatalistix:gatling-grpc:0.1.0")
    // Also add your service's generated messages and gRPC stubs here.
}
```

The plugin uses grpc-java 1.86.0 and includes its shaded Netty transport at runtime. If you have a `.proto` file, the example build shows how to generate both the messages and method descriptors and make them available to simulations. [Example Gradle build](example/build.gradle.kts) · [Example service definition](example/src/main/proto/echo.proto)

Place a simulation under `src/gatling/kotlin`. This example uses the generated echo service and connects to a server listening on port 50051.

```kotlin
import example.proto.EchoGrpc
import example.proto.EchoMessage
import io.gatling.javaapi.core.CoreDsl.*
import io.gatling.javaapi.core.Simulation
import io.github.fatalistix.gatling.grpc.grpc
import io.github.fatalistix.gatling.grpc.grpcProtocol
import java.time.Duration

class ServiceSimulation : Simulation() {
    private val endpoint = grpcProtocol("127.0.0.1", 50051, tls = false)
        .deadline(Duration.ofSeconds(2))

    private val say = grpc("Say hello").unary(EchoGrpc.getSayMethod()) { session ->
        EchoMessage.newBuilder().setText("hello ${session.userId()}").build()
    }.check("echo matches user") { reply, session ->
        reply.text == "hello ${session.userId()}"
    }.saveAs("reply")

    init {
        val users = scenario("Echo users").exec(say)
        setUp(users.injectOpen(rampUsers(50).during(10)))
            .protocols(endpoint)
            .assertions(global().failedRequests().count().`is`(0L))
    }
}
```

Run it with `./gradlew gatlingRun --simulation ServiceSimulation`. Replace the endpoint, descriptor, and message builder with those for your service. Gatling handles injection profiles, groups, throttling, retry loops, and assertions.

## Calls and checks

| Call builder | Payload function returns | Responses |
| --- | --- | --- |
| `unary(method)` | One request | One |
| `serverStreaming(method)` | One request | Zero or more |
| `clientStreaming(method)` | An iterable of requests | One |
| `bidiStreaming(method)` | An iterable of requests | Zero or more |

Payload functions receive the Gatling session, so they can use feeder values and earlier responses. Each virtual user waits for the final RPC status while other users continue asynchronously. Streaming inputs can be lazy. The client sends as the transport becomes ready, half-closes when the iterable ends, and checks inbound messages as they arrive. Keep session functions and iterators nonblocking.

- `.check("label") { response, session -> ... }` checks each received message. Use `.expectMessages(n)` to check stream cardinality, including empty streams.
- `.saveAs("key")` stores the last message from a successful call for the next action. An empty successful stream removes the key.
- An RPC expects `Status.Code.OK` by default. Use `.expectStatus(Status.Code.NOT_FOUND)`, for example, when a particular error is the expected outcome.
- The default deadline is ten seconds. Set `.deadline(Duration)` on the protocol or override it on one action.
- Set `.headers { session -> Metadata().apply { put(key, value) } }` on the protocol or the action. The plugin appends action metadata after protocol metadata, preserving repeated values.
- `grpcProtocol(host, port)` enables TLS. For a custom trust store, mTLS, interceptors, or other channel options, use `grpcProtocol { /* build and return a fresh ManagedChannel */ }`. Each scenario shares a channel among its virtual users. The plugin closes the channel when the simulation terminates.

Gatling records one result per RPC, including a streaming RPC. Its latency covers the call through receipt of its final status. A failed check, unexpected status, expired deadline, or error building a payload records a KO and marks the session failed. Request names are literal report labels. The included simulations show grouping, session reuse, streaming, and failure assertions. [EchoSimulation](example/src/gatling/kotlin/example/EchoSimulation.kt) · [OutcomeSimulation](example/src/gatling/kotlin/example/OutcomeSimulation.kt)

## Release a version

GitHub Actions builds the library, runs `check` (including both local Gatling simulations), and verifies Maven packaging on pull requests and pushes to `main`. Pushing a `vX.Y.Z` tag runs those same checks, publishes signed artifacts to Maven Central, and creates a GitHub Release with generated notes and the binary, sources, and API documentation JARs.

For the first release, verify the `io.github.fatalistix` namespace in the Sonatype Central Portal, generate a user token, and publish the public half of your signing key to a supported keyserver. In GitHub, create the `maven-central` environment and add these environment secrets. [Namespace setup](https://central.sonatype.org/register/namespace/) · [Portal tokens](https://central.sonatype.org/publish/generate-portal-token/) · [GPG signing](https://central.sonatype.org/publish/requirements/gpg/)

| Secret | Value |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | Central Portal token username |
| `MAVEN_CENTRAL_PASSWORD` | Central Portal token password |
| `SIGNING_KEY` | ASCII-armored private key from `gpg --armor --export-secret-keys <key-id>` |
| `SIGNING_KEY_PASSWORD` | Private key passphrase, if set |

Set `libraryVersion` in `gradle.properties` and update the dependency example above when bumping the version. After merging the release commit and updating your local `main`, push its matching tag. For the initial `0.1.0` release, run the following.

```sh
git tag -a v0.1.0 -m "Release 0.1.0"
git push origin v0.1.0
```

If the GitHub Release job fails after Maven Central succeeds, use **Re-run failed jobs** to retry the GitHub Release job. Maven Central versions are immutable once published. [Maven Central immutability](https://central.sonatype.org/publish/requirements/immutability/)
