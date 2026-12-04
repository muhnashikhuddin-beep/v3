package com.kalender.falak;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.widget.Toast;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 101;
    private static final int REQ_FILE_CHOOSER = 102;

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private String pendingGeoOrigin;
    private GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingOpenTab = null;
    private boolean pageLoaded = false;
    private long lastBackExitMs = 0L;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        pendingOpenTab = extractTabFromIntent(getIntent());
        FalakWidgetProvider.ensureBackgroundSchedules(this);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setGeolocationEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);

        webView.addJavascriptInterface(new WebAppBridge(this, webView), "AndroidWidgetBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null) {
                    String scheme = uri.getScheme();
                    if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW, uri);
                            startActivity(i);
                            return true;
                        } catch (Exception ignored) {
                        }
                    }
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                pageLoaded = true;
                dispatchPendingOpenTab();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (hasLocationPermission()) {
                    callback.invoke(origin, true, false);
                } else {
                    pendingGeoOrigin = origin;
                    pendingGeoCallback = callback;
                    requestPermissions(new String[]{
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                    }, REQ_LOCATION);
                }
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;
                try {
                    Intent intent = fileChooserParams.createIntent();
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    return false;
                }
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        pendingOpenTab = extractTabFromIntent(intent);
        dispatchPendingOpenTab();
    }

    private String extractTabFromIntent(Intent intent) {
        if (intent == null) return null;
        String tab = intent.getStringExtra(FalakWidgetProvider.EXTRA_OPEN_TAB);
        if (tab != null && !tab.trim().isEmpty()) {
            return tab.trim();
        }
        return null;
    }

    private void dispatchPendingOpenTab() {
        if (!pageLoaded || webView == null || pendingOpenTab == null) return;
        final String target = pendingOpenTab;
        pendingOpenTab = null;
        webView.post(() -> webView.evaluateJavascript(
                "if (window.__androidOpenTab) { window.__androidOpenTab(" + JSONObject.quote(target) + "); }",
                null));
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION && pendingGeoCallback != null) {
            boolean granted = false;
            for (int r : grantResults) {
                if (r == PackageManager.PERMISSION_GRANTED) {
                    granted = true;
                    break;
                }
            }
            pendingGeoCallback.invoke(pendingGeoOrigin, granted, false);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                String dataStr = data.getDataString();
                if (dataStr != null) {
                    results = new Uri[]{Uri.parse(dataStr)};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    private void handleDoubleBackExit() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastBackExitMs < 2200L) {
            lastBackExitMs = 0L;
            finish();
        } else {
            lastBackExitMs = now;
            Toast.makeText(this, "Tekan kembali sekali lagi untuk keluar", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript("(window.__androidHandleBack ? window.__androidHandleBack() : 'EXIT')", value -> {
                if (value != null && value.contains("HANDLED")) {
                    lastBackExitMs = 0L;
                } else {
                    handleDoubleBackExit();
                }
            });
        } else {
            handleDoubleBackExit();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        FalakWidgetProvider.updateAllWidgets(this);
        FalakWidgetProvider.ensureBackgroundSchedules(this);
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    private static String cleanAdmin(String raw) {
        if (raw == null) return "";
        return raw.replaceFirst("(?i)^(Desa|Kelurahan|Kel\\.|Ds\\.|Kecamatan|Kec\\.|Kabupaten|Kab\\.)\\s+", "").trim();
    }

    public static class WebAppBridge {
        private final Context context;
        private final WebView webViewRef;

        public WebAppBridge(Context ctx, WebView wv) {
            this.context = ctx.getApplicationContext();
            this.webViewRef = wv;
        }

        @JavascriptInterface
        public void updateWidgetData(String jsonPayload) {
            if (jsonPayload == null || jsonPayload.isEmpty()) return;
            SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(FalakWidgetProvider.KEY_PAYLOAD, jsonPayload).apply();
            FalakWidgetProvider.updateAllWidgets(context);
        }

        @JavascriptInterface
        public void requestReverseGeocode(final double lat, final double lon) {
            new Thread(() -> {
                try {
                    if (!Geocoder.isPresent()) return;
                    Geocoder geocoder = new Geocoder(context, new Locale("id", "ID"));
                    @SuppressWarnings("deprecation")
                    List<Address> list = geocoder.getFromLocation(lat, lon, 1);
                    if (list == null || list.isEmpty()) return;
                    Address addr = list.get(0);
                    String desa = cleanAdmin(addr.getSubLocality());
                    String kec = cleanAdmin(addr.getLocality());
                    if (kec.isEmpty()) kec = cleanAdmin(addr.getSubAdminArea());
                    if (desa.isEmpty()) desa = cleanAdmin(addr.getFeatureName());

                    String label;
                    if (!desa.isEmpty() && !kec.isEmpty() && !desa.equalsIgnoreCase(kec)) {
                        label = desa + ", " + kec;
                    } else if (!desa.isEmpty()) {
                        label = desa;
                    } else {
                        label = kec;
                    }
                    if (!label.isEmpty() && webViewRef != null) {
                        final String finalLabel = label;
                        webViewRef.post(() -> webViewRef.evaluateJavascript(
                                "if (window.__onNativeVillageResolved) { window.__onNativeVillageResolved(" + JSONObject.quote(finalLabel) + "); }",
                                null));
                    }
                } catch (Exception ignored) {
                }
            }).start();
        }

        @JavascriptInterface
        public boolean saveTextFile(String filename, String content, String mimeType) {
            try {
                byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    cv.put(MediaStore.Downloads.MIME_TYPE, mimeType != null ? mimeType : "text/plain");
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        try (OutputStream os = context.getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                os.write(bytes);
                                os.flush();
                                return true;
                            }
                        }
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, filename);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        fos.write(bytes);
                        fos.flush();
                        return true;
                    }
                }
            } catch (Exception e) {
                return false;
            }
            return false;
        }
    }
}
