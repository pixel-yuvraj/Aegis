# Aegis Production ProGuard & R8 Optimization Rules

# Preserve line numbers and source file attributes for Play Console crash symbolication
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# 1. Aegis Wire Module DTOs & kotlinx.serialization
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
    @kotlinx.serialization.SerialName *;
}
-keep class com.aegis.wire.** { *; }

# 2. Aegis Application & Protocol Engine
-keep class com.aegis.app.di.** { *; }
-keep class com.aegis.app.protocol.** { *; }
-keep class com.aegis.app.storage.** { *; }
-keep class app.cash.sqldelight.** { *; }

# 3. libsignal JNI Native Bindings
-keep class org.signal.libsignal.** { *; }
-keepclassmembers class org.signal.libsignal.** {
    native <methods>;
    *;
}

# 4. Argon2kt Password KDF JNI
-keep class com.lambdapioneer.argon2kt.** { *; }
-keepclassmembers class com.lambdapioneer.argon2kt.** {
    native <methods>;
    *;
}

# 5. SQLCipher Database Encryption JNI
-keep class net.zetetic.database.sqlcipher.** { *; }
-keepclassmembers class net.zetetic.database.sqlcipher.** {
    native <methods>;
    *;
}

# 6. Ktor Network Client & Deserialization
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
