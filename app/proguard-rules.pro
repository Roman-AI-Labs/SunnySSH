# SunnySSH release rules.
-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature,Exceptions

# JSch loads cipher/key classes reflectively.
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
# JSch keeps its own com.jcraft.jsch.bc.* bridge classes; R8 traces the BouncyCastle
# lightweight classes they reference directly, so the rest of BC can be shrunk.
-dontwarn org.bouncycastle.**
-dontwarn com.sun.jna.**

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# kotlinx.serialization JSON (manual JsonObject usage, keep core for safety)
-keep class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**
