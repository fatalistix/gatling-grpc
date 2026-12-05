import com.google.protobuf.gradle.*
import io.gatling.gradle.GatlingRunTask

plugins {
    kotlin("jvm")
    id("io.gatling.gradle") version "3.16.1"
    id("com.google.protobuf") version "0.10.1"
}

kotlin { jvmToolchain(21) }

configurations.gatlingImplementation { extendsFrom(configurations.implementation.get()) }

dependencies {
    implementation(platform("io.grpc:grpc-bom:1.86.0"))
    implementation("io.grpc:grpc-protobuf")
    implementation("io.grpc:grpc-stub")
    gatlingImplementation(project(":"))
    gatlingImplementation("io.grpc:grpc-netty-shaded")
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:3.25.9" }
    plugins {
        id("grpc") { artifact = "io.grpc:protoc-gen-grpc-java:1.86.0" }
    }
    generateProtoTasks {
        ofSourceSet("main").configureEach { plugins { id("grpc") } }
    }
}

val verifySimulations = tasks.register<GatlingRunTask>("verifySimulations") {
    group = "verification"
    description = "Run the local gRPC simulations and enforce their Gatling assertions."
    dependsOn(tasks.named("gatlingClasses"))
    gatlingRuntimeClasspath = sourceSets["gatling"].runtimeClasspath
    gatlingReportDir = layout.buildDirectory.dir("reports/gatling").get().asFile
    runAllSimulations = true
    nonInteractive = true
}

tasks.check { dependsOn(verifySimulations) }
