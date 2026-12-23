# Add project specific ProGuard rules here.
-keep class dev.magnitude.android.nativebridge.** { *; }
-keepclasseswithmembers class dev.magnitude.android.nativebridge.** {
    native <methods>;
}
-keepattributes *Annotation*
-keepclassmembers class kotlinx.serialization.json.** { *; }
