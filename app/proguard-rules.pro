-keep class com.kostebek.dpi.net.NativeBridge { *; }
-keep interface com.kostebek.dpi.net.NativeCallback { *; }
-keepclassmembers class * implements com.kostebek.dpi.net.NativeCallback {
    public boolean protectSocket(int);
    public byte[] resolveDoh(byte[], java.lang.String);
}
-keep class com.kostebek.dpi.model.** { *; }
-keepclassmembers enum com.kostebek.dpi.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
