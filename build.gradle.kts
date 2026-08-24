// SQLDelight 2.1.0's Gradle plugin declares kotlin-gradle-plugin 2.0.20, which loses to
// nothing on the buildscript classpath and silently downgrades KGP from 2.4.10. Under
// KGP 2.0.20, AGP 9's `com.android.kotlin.multiplatform.library` plugin cannot register
// its DSL, so `android { }` inside `kotlin { }` falls through to the long-deprecated
// `android()` KMP target function and every property in the block fails to resolve.
//
// Forcing the version here keeps the plugin usable. Must stay in step with
// `kotlin` in gradle/libs.versions.toml — the version catalog is not available
// inside a buildscript block, so this cannot reference libs.versions.kotlin.
buildscript {
    configurations.classpath {
        resolutionStrategy.force("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.10")
    }
}

plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.sqldelight) apply false
}
