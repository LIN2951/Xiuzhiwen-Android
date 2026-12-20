package com.weizhie.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {

    private static final String START_URL = "https://weizhie.wgz00112.workers.dev/";
    private static final String HOST = "weizhie.wgz00112.workers.dev";
    private static final int REQ_FILE = 1001;
    private static final int REQ_STORAGE = 1002;

    // 缓存页面里通过 URL.createObjectURL 生成的 Blob，保证「备份导出」之类的下载能拿到数据
    private static final String HOOK_JS =
            "(function(){if(window.__wzhHook)return;window.__wzhHook=1;"
                    + "var m={},k=[],o=URL.createObjectURL;"
                    + "URL.createObjectURL=function(b){var u=o.call(URL,b);"
                    + "try{m[u]=b;k.push(u);if(k.length>5){delete m[k.shift()];}}catch(e){}return u;};"
                    + "window.__wzhBlobs=m;})();";

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;

    private String pendingName;
    private String pendingMime;
    private byte[] pendingData;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFitsSystemWindows(true);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new Bridge(), "Android");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // 页面内嵌框架（如验证码）的跳转一律留在应用内
                if (!request.isForMainFrame()) {
                    return false;
                }
                Uri u = request.getUrl();
                String scheme = u.getScheme() == null ? "" : u.getScheme();
                if (scheme.equals("http") || scheme.equals("https")) {
                    if (isInAppHost(u.getHost())) {
                        return false;
                    }
                } else if (scheme.equals("blob") || scheme.equals("data")
                        || scheme.equals("about") || scheme.equals("javascript")) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException ignored) {
                    // 没有可处理的应用，忽略
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                view.evaluateJavascript(HOOK_JS, null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                view.evaluateJavascript(HOOK_JS, null);
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                            + "<body style='background:#000;color:#fff;font-family:sans-serif;text-align:center;padding-top:30vh'>"
                            + "<h3>网络连接失败</h3><p style='color:#999'>请检查网络后重试</p>"
                            + "<p><a style='color:#fff;border:1px solid #fff;border-radius:20px;padding:10px 28px;text-decoration:none' href='"
                            + START_URL + "'>重新加载</a></p></body></html>";
                    view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                handleDownload(url, userAgent, contentDisposition, mimeType);
            }
        });

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(START_URL);
        }
    }

    // 本站以及 Discord 登录页都在应用内打开，否则登录后无法回到应用
    private static boolean isInAppHost(String host) {
        if (host == null) {
            return false;
        }
        return host.equals(HOST)
                || host.equals("discord.com") || host.endsWith(".discord.com")
                || host.equals("discordapp.com") || host.endsWith(".discordapp.com");
    }

    // ---------------------------------------------------------------- 下载 / 导出

    private void handleDownload(String url, String userAgent, String cd, String mime) {
        String name = URLUtil.guessFileName(url, cd, mime);
        if (mime == null || mime.isEmpty()) {
            mime = "application/octet-stream";
        }
        if (url.startsWith("blob:")) {
            String js = "(function(){var u=" + JSONObject.quote(url) + ",n=" + JSONObject.quote(name)
                    + ",t=" + JSONObject.quote(mime) + ";"
                    + "function send(b){var r=new FileReader();r.onloadend=function(){var s=String(r.result);"
                    + "Android.saveBase64(n,t,s.substring(s.indexOf(',')+1));};r.readAsDataURL(b);}"
                    + "var b=window.__wzhBlobs&&window.__wzhBlobs[u];"
                    + "if(b){send(b);return;}"
                    + "var x=new XMLHttpRequest();x.open('GET',u,true);x.responseType='blob';"
                    + "x.onload=function(){send(x.response);};x.send();})();";
            webView.evaluateJavascript(js, null);
        } else if (url.startsWith("data:")) {
            int comma = url.indexOf(',');
            if (comma > 0) {
                String meta = url.substring(0, comma);
                String body = url.substring(comma + 1);
                byte[] data = meta.contains(";base64")
                        ? Base64.decode(body, Base64.DEFAULT)
                        : Uri.decode(body).getBytes();
                saveFile(name, mime, data);
            }
        } else {
            try {
                android.app.DownloadManager.Request req =
                        new android.app.DownloadManager.Request(Uri.parse(url));
                req.setMimeType(mime);
                req.addRequestHeader("User-Agent", userAgent);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) {
                    req.addRequestHeader("Cookie", cookie);
                }
                req.setNotificationVisibility(
                        android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                android.app.DownloadManager dm =
                        (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                dm.enqueue(req);
                toast("开始下载：" + name);
            } catch (Exception e) {
                toast("下载失败：" + e.getMessage());
            }
        }
    }

    private class Bridge {
        @JavascriptInterface
        public void saveBase64(String name, String mime, String base64) {
            try {
                final byte[] data = Base64.decode(base64, Base64.DEFAULT);
                final String n = name;
                final String m = mime;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        saveFile(n, m, data);
                    }
                });
            } catch (Exception e) {
                toast("保存失败：" + e.getMessage());
            }
        }
    }

    private void saveFile(String name, String mime, byte[] data) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingName = name;
            pendingMime = mime;
            pendingData = data;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) {
                    throw new IllegalStateException("无法创建文件");
                }
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(data);
                }
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                try (FileOutputStream os = new FileOutputStream(new File(dir, name))) {
                    os.write(data);
                }
            }
            toast("已保存到「下载」文件夹：" + name);
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_STORAGE) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                    && pendingData != null) {
                saveFile(pendingName, pendingMime, pendingData);
            } else {
                toast("没有存储权限，无法保存文件");
            }
            pendingName = null;
            pendingMime = null;
            pendingData = null;
        }
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(
                        WebChromeClient.FileChooserParams.parseResult(resultCode, data));
                filePathCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
        webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            ((ViewGroup) webView.getParent()).removeView(webView);
            webView.destroy();
        }
        super.onDestroy();
    }
}
