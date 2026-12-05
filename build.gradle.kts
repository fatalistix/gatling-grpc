plugins {
    kotlin("jvm") version "2.5.0"
    `java-library`
    `maven-publish`
}

group = "io.github.fatalistix"
version = "0.1.0"

kotlin { jvmToolchain(21) }
java { withSourcesJar() }

dependencies {
    api("io.gatling:gatling-core-java:3.16.1")
    api(platform("io.grpc:grpc-bom:1.86.0"))
    api("io.grpc:grpc-api")
    runtimeOnly("io.grpc:grpc-netty-shaded")
}

publishing {
    publications {
        create<MavenPublication>("library") { from(components["java"]) }
    }
}
