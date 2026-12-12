import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    application
}

application {
    mainClass.set("com.aegis.server.DevRelayKt")
}

// :server — the message relay. In phase 1 this is the minimal plaintext dev relay: a Ktor JVM
// process with in-memory accounts, enough endpoints that registration and login are end-to-end
// demoable against real :wire DTOs. The production relay (Postgres, encrypted ciphertext at rest,
// Tor onion service, Razorpay) is phase 2; this module grows there, it is not a throwaway — the
// routing and DTO surface carry over.
//
// D7: :server cannot depend on :shared (D2 removed its jvm() target), which is why it depends on
// the DTO-only :wire module instead. It speaks the one WireJson both sides share.
//
// No explicit jvm target: like :wire's jvm() target, the server compiles to the Gradle JVM's own
// version. Pinning Kotlin to 11 while Java compiled at 21 failed the build with an inconsistent
// target; matching :wire and letting both default is the consistent choice.
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}

dependencies {
    implementation(project(":wire"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.sqldelight.sqliteDriver)
    implementation(libs.postgresql)
    implementation(libs.hikaricp)
    implementation(libs.logback.classic)
}
