# Keep the @JavascriptInterface bridge methods so the web layer can call them.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
