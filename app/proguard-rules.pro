# WorkManager creates workers by class name, so the class name must survive R8.
-keep class net.reddec.mymemos.work.** { *; }

# OkHttp ships optional platform integrations that never load on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
