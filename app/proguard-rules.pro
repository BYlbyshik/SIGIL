# OpenCV JNI resolves these class and member names from native code.
-keep class org.opencv.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
# Informational development traces never enter the production build.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
