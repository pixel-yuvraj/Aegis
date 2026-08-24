import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.sqldelight)
}

// Android + iOS only (decision D2). The scaffold's jvm/js/wasmJs targets were removed:
// libsignal, SQLCipher and Tor have no browser story, and keeping them would force
// stub actuals for every crypto, storage and network expect declaration.
kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    android {
       namespace = "com.aegis.app.shared"
       compileSdk = libs.versions.android.compileSdk.get().toInt()
       minSdk = libs.versions.android.minSdk.get().toInt()

       compilerOptions {
           jvmTarget = JvmTarget.JVM_11
       }
       androidResources {
           enable = true
       }
       withHostTest {
           isIncludeAndroidResources = true
       }
       withDeviceTestBuilder {
           sourceSetTreeName = "test"
       }.configure {
           instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
       }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
            implementation(libs.sqldelight.androidDriver)
            implementation(libs.argon2kt)
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.sqldelight.runtime)
            implementation(libs.sqldelight.coroutines)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        // Local JVM tests. D2 removed the jvm() target, so this is the only fast test path:
        // it covers everything that needs no native library — the SHA-256/HMAC/HKDF vectors,
        // the slot record codec, the wrapping chain, and slot resolution — against test doubles
        // for the two pieces that cannot load on a host JVM (Keystore and argon2kt's .so).
        // getByName rather than an accessor: the androidLibrary plugin creates this source set,
        // and the kotlin DSL generates no convention accessor for it.
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlin.test)
        }
        // Emulator/device tests, for the two boundaries a host JVM cannot cross: the real Android
        // Keystore and argon2kt's native library. Nothing here is a duplicate of the host tests —
        // it is the coverage the host tests explicitly cannot provide.
        getByName("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.androidx.testExt.junit)
            implementation(libs.androidx.test.runner)
        }
        iosMain.dependencies {
            implementation(libs.sqldelight.nativeDriver)
        }
    }
}

sqldelight {
    databases {
        create("AegisDatabase") {
            packageName.set("com.aegis.app.storage.db")
            srcDirs.setFrom("src/commonMain/sqldelight")
            // TODO(phase 1): generateSchemaFile + verifyMigrations once the real schema
            // lands and there is a baseline .db to verify numbered .sqm migrations against.
        }
    }
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}
