# The UI is drawn entirely in Java and has no reflection-based model binding, but keeping the
# app's own classes makes the release build robust against future WebView/JS bridges.
-keep class cn.qwenpaw.android.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
