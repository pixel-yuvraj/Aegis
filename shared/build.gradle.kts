import java.lang.reflect.Field
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.sqldelight)
    alias(libs.plugins.kotlinSerialization)
}

// Android + iOS only (decision D2). The scaffold's jvm/js/wasmJs targets were removed:
// libsignal, SQLCipher and Tor have no browser story, and keeping them would force
// stub actuals for every crypto, storage and network expect declaration.
kotlin {
    android {
       namespace = "com.aegis.app.shared"
       compileSdk = libs.versions.android.compileSdk.get().toInt()
       minSdk = libs.versions.android.minSdk.get().toInt()

       // libsignal-android 0.86.5 requires core library desugaring on every Android variant that
       // carries it. In this AGP-9 KMP DSL the switch is a property on the android extension
       // (KotlinMultiplatformAndroidLibraryExtension.enableCoreLibraryDesugaring), not the
       // compileOptions { isCoreLibraryDesugaringEnabled } of the traditional plugin. The matching
       // runtime is added to the coreLibraryDesugaring configuration in the dependencies {} block.
       enableCoreLibraryDesugaring = true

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

       // Strip the desktop and *_testing natives the transitive libsignal-client jar carries
       // (see the libsignal dependency comment above). The device-test APK this target produces
       // was 702 MB without these.
       packaging {
           jniLibs {
               excludes += "**/libsignal_jni_testing.so"
           }
           resources {
               excludes += "**/*.dylib"
               excludes += "**/*.dll"
           }
       }
    }

    sourceSets {
        androidMain.dependencies {
            implementation("com.google.mlkit:language-id:17.0.6")
            implementation("com.google.mlkit:translate:17.0.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
            implementation(libs.sqldelight.androidDriver)
            implementation(libs.sqlcipher.android)
            implementation(libs.argon2kt)
            implementation(libs.ktor.client.okhttp)
            // The Signal Protocol. Android-only by necessity: this is an AAR with JNI .so files and
            // has no Kotlin/Native build, which is why `protocol/`'s commonMain side is a plain
            // interface over ByteArrays and every org.signal.* type stays inside androidMain.
            //
            // AGPLv3 (D10) — see the licence note on this entry in gradle/libs.versions.toml and
            // LICENSE at the repo root.
            //
            // The transitive `libsignal-client` jar carries native builds for every platform,
            // including *_testing builds. Packaging excludes below strip the desktop .dylib/.dll and
            // the *_testing .so from both the app APK and the device-test APK. Measured 2026-08-30:
            // without them the debug app APK was 702 MB and the androidDeviceTest APK 702 MB, of
            // which ~443 MB was those files.
            implementation(libs.libsignal.android)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.security.crypto)
            implementation(libs.onnxruntime.android)
            implementation(libs.androidx.activity.compose)
            implementation(libs.zxingCore)
            implementation(libs.androidxCameraCamera2)
            implementation(libs.androidxCameraLifecycle)
            implementation(libs.androidxCameraView)
            implementation(libs.mlkitBarcodeScanning)
            implementation(libs.tor.android)
            implementation(libs.androidx.webkit)
            implementation("org.mozilla.geckoview:geckoview-omni:115.+")
        }
        commonMain.dependencies {
            // The relay's data contract (D7). `api`, not `implementation`: the DTOs appear in this
            // module's own public signatures — `SignalProtocolEngine` takes a `PreKeyBundleResponse`
            // and returns a `PreKeyBundleUpload` and a `CipherText` — so a consumer that cannot see
            // them cannot call it.
            api(project(":wire"))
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
            // The relay client (net/). Ktor client resolves the platform engine from the classpath:
            // okhttp on Android (androidMain), darwin on iOS (iosMain). ContentNegotiation with the
            // shared WireJson is the one config both client and server use.
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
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
            implementation(libs.sqldelight.sqliteDriver)
        }
        // Emulator/device tests, for the two boundaries a host JVM cannot cross: the real Android
        // Keystore and argon2kt's native library. Nothing here is a duplicate of the host tests —
        // it is the coverage the host tests explicitly cannot provide.
        getByName("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.androidx.testExt.junit)
            implementation(libs.androidx.test.runner)
        }
    }
}

// AGP 9.0.1 workaround: the instrumented-test variant of the KMP android library plugin
// (com.android.kotlin.multiplatform.library) hardcodes enableGlobalSynthetics=false and
// enableApiModeling=false on its KmpAndroidTestImpl component, and there is no DSL knob to
// override it. The main module gets both from android.enableApiModelingAndGlobalSynthetics in
// gradle.properties, but the device-test component ignores that flag entirely. With core library
// desugaring enabled (required by libsignal-android's AAR metadata), dexing libsignal-client's
// Java 17 records then fails inside :shared:mergeExtDexAndroidDeviceTest with "Attempt to create a
// global synthetic for 'Record desugaring' without a global-synthetics consumer".
//
// This flips the two flags on the internal component before AGP registers the dexing transforms,
// so the device-test variant gets the same global-synthetics dexing pipeline as the main module.
// Reflection on AGP internals is deliberate and contained to this build file; if a future AGP
// fixes the hardcoding, the block below becomes a no-op (the reflection just stops finding the
// fields) and can be deleted.
androidComponents {
    onVariants { variant ->
        fun findField(cls: Class<*>, name: String): Field? {
            var c: Class<*>? = cls
            while (c != null) {
                try {
                    return c.getDeclaredField(name)
                } catch (_: NoSuchFieldException) {
                    c = c.superclass
                }
            }
            return null
        }
        try {
            // Unwrap the analytics wrapper to reach the internal KmpVariantImpl.
            var target: Any = variant
            findField(target.javaClass, "delegate")?.let { delegateField ->
                delegateField.isAccessible = true
                target = delegateField.get(variant) as? Any ?: return@onVariants
            }
            val deviceTest = target.javaClass.methods
                .firstOrNull { it.name == "getAndroidDeviceTest" && it.parameterCount == 0 }
                ?.invoke(target) ?: return@onVariants
            listOf("enableGlobalSynthetics", "enableApiModeling").forEach { fieldName ->
                findField(deviceTest.javaClass, fieldName)?.let { field ->
                    field.isAccessible = true
                    field.set(deviceTest, true)
                }
            }
        } catch (e: Exception) {
            logger.warn("Aegis build: could not enable global synthetics for androidDeviceTest (${e.message})")
        }
    }
}

sqldelight {
    databases {
        create("AegisDatabase") {
            packageName.set("com.aegis.app.storage.db")
            srcDirs.setFrom("src/commonMain/sqldelight")
            generateAsync.set(false)
            deriveSchemaFromMigrations.set(false)
            // Schema-file emission and migration verification are OFF, and not by preference.
            //
            // Both tasks run in a Gradle worker daemon and open a real SQLite database through
            // org.xerial:sqlite-jdbc. Gradle 9.1 starts worker daemons with a sanitized environment
            // on Windows — the worker's own java.library.path comes out as
            // "<jdk>\bin;C:\WINDOWS\Sun\Java\bin;C:\WINDOWS\system32;C:\WINDOWS;." with no PATH
            // entries — so TEMP is unset, Windows GetTempPath falls back to C:\WINDOWS, and
            // sqlite-jdbc fails to extract its native library there with AccessDeniedException on
            // C:\WINDOWS\sqlite-<uuid>-sqlitejdbc.dll.lck. It then falls through to
            // System.loadLibrary("sqlitejdbc"), which is not on that path either, and the task dies
            // with UnsatisfiedLinkError on NativeDB._open_utf8.
            //
            // There is no supported fix from here: SqlDelightWorkerTask calls
            // workerExecutor.processIsolation { it.classpath.from(classpath) } and exposes no
            // forkOptions, so org.sqlite.tmpdir cannot be set on the worker JVM. Daemon-level
            // -D flags and JAVA_TOOL_OPTIONS were both tried and reach the daemon, not the worker.
            //
            // What replaces the lost coverage: AegisStoreTest in androidHostTest creates this
            // schema against a real SQLite database through JdbcSqliteDriver, in a Gradle test JVM
            // that does inherit the environment. That covers "the schema is valid SQL and the
            // adapters round-trip". It does not cover migrations, of which there are none yet —
            // when the first .sqm lands, either revisit this (a newer SQLDelight may expose
            // forkOptions) or assert AegisDatabase.Schema.migrate() in that same test.
            verifyMigrations.set(false)
        }
    }
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
    // Runtime for enableCoreLibraryDesugaring above. String-invoked rather than a generated
    // accessor: the coreLibraryDesugaring configuration is created by AGP once the flag is set,
    // and the string form does not depend on an accessor having been generated for it.
    "coreLibraryDesugaring"(libs.desugar.jdk.libs)
}
