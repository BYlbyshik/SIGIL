# Error Prone's annotation refers to a javac-only enum; it is never used on Android.
-dontwarn javax.lang.model.element.Modifier
-keepclasseswithmembers class androidx.test.** { *; }
-keepclasseswithmembers class org.junit.** { *; }
-keepclasseswithmembers class junit.** { *; }
-keepclasseswithmembers @org.junit.runner.RunWith class * { *; }
-keepattributes *Annotation*
