# The UI is drawn entirely in Java and has no reflection-based model binding, but keeping the
# app's own classes makes the release build robust against future WebView/JS bridges.
-keep class cn.qwenpaw.android.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Reflection in MainActivity widens DrawerLayout's left edge for the home-screen swipe.
-keepclassmembers class androidx.drawerlayout.widget.DrawerLayout {
    private androidx.customview.widget.ViewDragHelper mLeftDragger;
    private static boolean sEdgeSizeUsingSystemGestureInsets;
}
-keepclassmembers class androidx.customview.widget.ViewDragHelper {
    public void setEdgeSize(int);
}
