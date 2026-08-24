import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
}

// :wire — the relay's over-the-wire vocabulary and nothing else (decision D7).
//
// Three targets, not two: android and ios so the client can share these types across the
// expect/actual boundary, and **jvm** so :server can depend on the exact same DTOs rather than
// hand-copying a parallel set that drifts. That jvm() target is the whole reason this module exists
// as a separate thing from :shared — :shared cannot add jvm() (D2 removed it, and libsignal/SQLCipher/
// Tor have no JVM-server story), so the wire types had to move somewhere jvm-capable.
//
// The rule that keeps this module honest: **no crypto, no storage, no platform code, no `expect`.**
// Everything here is a `@Serializable data class` or a value type over one. That is what lets it
// target three platforms with zero `actual`s and lets an auditor read the entire client/server
// contract without touching a keystore or a database. If something here needs a platform API, it
// does not belong here.
kotlin {
    jvm()

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { it.binaries.framework { baseName = "Wire"; isStatic = true } }

    android {
        namespace = "com.aegis.wire"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
