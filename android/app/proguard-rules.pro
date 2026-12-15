# Default ProGuard rules. The prototype is not minified, but keep the
# accessibility service and ML Kit entry points safe if R8 is ever enabled.
-keep class com.focusproof.app.blocking.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
