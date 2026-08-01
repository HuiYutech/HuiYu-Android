package com.huiyu.android;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * 慧语精算 Android 版：WebView 外壳，等价于现有鸿蒙 App。
 * 加载站点 https://www.huiyusis.cn:1100，还原移动端 UA、麦克风权限与 HuiYuDownload 导出桥。
 */
public class MainActivity extends AppCompatActivity {

    private static final String SITE_URL = "https://www.huiyusis.cn:1100";
    private static final int REQ_MIC = 1001;

    private WebView webView;
    private PermissionRequest pendingPermissionRequest;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webview);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        // 默认缓存模式：遵循服务端 Cache-Control。
        // 服务端已分层配置：入口 index.html = no-store（每次必拉最新），
        // 业务 JS/CSS = max-age=3600 + ETag 且带 ?v=时间戳（构建即刷新，改动立刻生效），
        // 字体/第三方库 = 30 天 immutable，API = no-store。
        // 所以不必禁用缓存：既不会加载到旧版，又能让 9.4MB 导出字体、Vue 库、
        // 打包 chunk 在首次之后走本地缓存，冷启动基本零下载。
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        // 移动端 UA（含 Android / Mobile 关键字 + HuiYuApp/1.0 标记），
        // 服务端据此返回移动版界面并触发 App 专属适配。
        ws.setUserAgentString(
                "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/114.0.0.0 Mobile Safari/537.36 HuiYuApp/1.0");

        webView.setWebViewClient(new WebViewClient());

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    // 修复竞态：系统级麦克风权限未授予时，先缓存网页请求并弹出系统授权框，
                    // 等 onRequestPermissionsResult 真正授权落盘后再 request.grant()；
                    // 否则卓易通等兼容层会在权限尚未生效时就放行 getUserMedia → NotReadableError。
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            && ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.RECORD_AUDIO)
                                != PackageManager.PERMISSION_GRANTED) {
                        pendingPermissionRequest = request;
                        ActivityCompat.requestPermissions(MainActivity.this,
                                new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                    } else {
                        // 权限已授予（含启动时已申请的情形），直接放行网页请求。
                        request.grant(request.getResources());
                    }
                });
            }
        });

        // JS 桥：与鸿蒙端 HuiYuDownload 对象保持一致。
        webView.addJavascriptInterface(new HuiYuDownload(), "HuiYuDownload");

        // 不再冷启动清缓存：入口 HTML 与 API 均为 no-store，静态资源带 ?v= 版本号，
        // 已保证「永远加载最新」；清缓存只会让字体/JS 每次重下（约 10MB+）。

        // 启动即申请麦克风权限（网页内 getUserMedia 才能拿到音频流）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        }

        webView.loadUrl(SITE_URL);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                          @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // 系统麦克风授权真正落定后，再决定放行或拒绝网页的 getUserMedia 请求（消除竞态）。
        if (requestCode == REQ_MIC && pendingPermissionRequest != null) {
            PermissionRequest req = pendingPermissionRequest;
            pendingPermissionRequest = null;
            try {
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    req.grant(req.getResources());
                } else {
                    req.deny();
                }
            } catch (Exception e) {
                // 请求可能已超时失效，忽略。
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    /**
     * 镜像鸿蒙端 HuiYuDownload 桥：
     *  - saveBase64(filename, mimeType, base64)：把网页传来的 base64 图片/PDF 保存到本机；
     *  - clearSession()：退出账号时清除 WebView 会话 cookie / 缓存。
     */
    private class HuiYuDownload {
        @JavascriptInterface
        public void saveBase64(String filename, String mimeType, String base64) {
            try {
                byte[] data = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                ContentResolver cr = getContentResolver();
                if (mimeType != null && mimeType.startsWith("image/")) {
                    saveToImages(cr, data, filename, mimeType);
                } else {
                    saveToDownloads(cr, data, filename, mimeType);
                }
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "已保存: " + filename, Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "保存失败: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }

        @JavascriptInterface
        public void clearSession() {
            runOnUiThread(() -> {
                // 只清 cookie（Flask 会话登录态就在这里），不清缓存：
                // 缓存里只有静态资源（字体/JS/CSS），不含用户数据
                // （入口 HTML 与 API 响应服务端均为 no-store，本就不落盘）。
                // 顺带清缓存会让下次登录重下约 10MB，得不偿失。
                android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
                cm.removeAllCookies(null);
                cm.flush();
            });
        }

        private void saveToImages(ContentResolver cr, byte[] data, String filename, String mimeType) throws Exception {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/HuiYu");
            }
            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            try (OutputStream os = cr.openOutputStream(uri)) {
                os.write(data);
            }
            scan(uri);
        }

        private void saveToDownloads(ContentResolver cr, byte[] data, String filename, String mimeType) throws Exception {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/HuiYu");
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                try (OutputStream os = cr.openOutputStream(uri)) {
                    os.write(data);
                }
                scan(uri);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HuiYu");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File out = new File(dir, filename);
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(data);
                }
                scan(Uri.fromFile(out));
            }
        }

        private void scan(Uri uri) {
            Intent scan = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, uri);
            sendBroadcast(scan);
        }
    }
}
