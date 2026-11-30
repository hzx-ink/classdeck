# WebView JS bridge 的入口不能被混淆
-keepclassmembers class io.openmaic.mobile.** {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class io.openmaic.mobile.** { *; }
