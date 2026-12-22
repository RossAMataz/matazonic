# Matazonic release rules.
# Keep line numbers so crash reports still make sense.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp / Okio optional platform bits
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# Guava references annotations that aren't shipped
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn afu.org.checkerframework.**
-dontwarn java.lang.reflect.AnnotatedType

# Media3 session service is created by the system
-keep class com.matazonic.tv.PlaybackService { *; }
-keep class com.matazonic.tv.MatazonicApp { *; }
