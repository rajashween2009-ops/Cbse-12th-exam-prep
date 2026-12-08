# Keep WebView JavaScript bridge interface method explicitly
-keepclassmembers class com.cbse.boardprephub2027.web.BackupDownloadBridge {
    @android.webkit.JavascriptInterface <methods>;
}
