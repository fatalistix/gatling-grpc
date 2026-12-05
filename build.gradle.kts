plugins {
    kotlin("jvm") version "2.5.0"
    `java-library`
    `maven-publish`
    id("org.jetbrains.dokka") version "2.3.0"
    id("com.vanniktech.maven.publish.base") version "0.37.0"
}

group = "io.github.fatalistix"
version = providers.gradleProperty("libraryVersion").get()

kotlin { jvmToolchain(21) }
java { withSourcesJar() }

val dokkaHtmlJar = tasks.register<Jar>("dokkaHtmlJar") {
    archiveClassifier.set("javadoc")
    from(tasks.dokkaGeneratePublicationHtml.flatMap { it.outputDirectory })
}

tasks.withType<Jar>().configureEach {
    from("LICENSE") { into("META-INF") }
}

dependencies {
    api("io.gatling:gatling-core-java:3.16.1")
    api(platform("io.grpc:grpc-bom:1.86.0"))
    api("io.grpc:grpc-api")
    runtimeOnly("io.grpc:grpc-netty-shaded")
}

publishing {
    publications {
        create<MavenPublication>("library") {
            from(components["java"])
            artifact(dokkaHtmlJar)

            pom {
                name.set("gatling-grpc")
                description.set("A Kotlin protocol plugin for load testing gRPC services with Gatling.")
                url.set("https://github.com/fatalistix/gatling-grpc")
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("fatalistix")
                        name.set("fatalistix")
                        url.set("https://github.com/fatalistix")
                    }
                }
                scm {
                    url.set("https://github.com/fatalistix/gatling-grpc")
                    connection.set("scm:git:https://github.com/fatalistix/gatling-grpc.git")
                    developerConnection.set("scm:git:ssh://git@github.com/fatalistix/gatling-grpc.git")
                }
            }
        }
    }
}

if (providers.gradleProperty("centralPublishing").isPresent) {
    mavenPublishing {
        publishToMavenCentral()
        signAllPublications()
    }
}
