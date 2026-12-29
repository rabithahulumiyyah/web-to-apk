package id.webtoapk.template;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    WebView web;
    ProgressBar progress;
    ProgressBar circularProgress;
    LinearLayout errorBox, splash;
    SwipeRefreshLayout swipeRefresh;
    Button shareButton;
    FrameLayout rootLayout;
    ProBridge proBridge;
    ValueCallback<Uri[]> fileCallback;
    Uri cameraPhotoUri;
    PermissionRequest pendingWebPermission;
    GeolocationPermissions.Callback pendingGeoCallback;
    String pendingGeoOrigin;
    boolean pageSettled;
    boolean splashTimeElapsed;
    boolean ratePromptShown;
    String initialHost = "";
    static final int FILE_REQ = 42;
    static final int WEB_PERMISSION_REQ = 43;
    static final int GEO_PERMISSION_REQ = 44;

    boolean proGroup(String group) {
        for (String g : BuildConfig.PRO_GROUPS.split(",")) {
            if (g.trim().equals(group)) return true;
        }
        return false;
    }

    boolean hasPermission(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static String decode(String value) {
        try {
            return new String(Base64.decode(value, Base64.DEFAULT), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    void maybeHideSplash() {
        if (splash == null) return;
        if (!BuildConfig.FEATURE_SPLASH || (pageSettled && splashTimeElapsed)) {
            splash.setVisibility(View.GONE);
        }
    }

    void setLoadingVisible(boolean visible) {
        String style = BuildConfig.FEATURE_LOADING_STYLE;
        if (progress != null) {
            progress.setVisibility(visible && ("linear".equals(style) || "both".equals(style))
                    ? View.VISIBLE : View.GONE);
        }
        if (circularProgress != null) {
            circularProgress.setVisibility(visible && ("circular".equals(style) || "both".equals(style))
                    ? View.VISIBLE : View.GONE);
        }
    }

    boolean isInternalHost(String host) {
        if (host == null || initialHost.isEmpty()) return true;
        host = host.toLowerCase();
        return host.equals(initialHost) || host.endsWith("." + initialHost)
                || initialHost.endsWith("." + host);
    }

    void applySystemBars() {
        if (!BuildConfig.FEATURE_IMMERSIVE && BuildConfig.APPEARANCE_STATUS_BAR) return;
        Window window = getWindow();
        if (window == null) return;
        View decorView = window.getDecorView();
        if (decorView == null) return;
        // PhoneWindow.getInsetsController() dapat melempar NPE di sebagian
        // ROM (terbukti HyperOS) bila dipanggil sebelum DecorView terpasang,
        // walaupun hasil controller sudah diperiksa null. Jalankan sesudah
        // setContentView dan antrekan ke DecorView agar window siap.
        decorView.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            Window currentWindow = getWindow();
            if (currentWindow == null || currentWindow.getDecorView() == null) return;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = currentWindow.getInsetsController();
                if (controller == null) return;
                if (BuildConfig.FEATURE_IMMERSIVE) {
                    controller.hide(WindowInsets.Type.statusBars()
                            | WindowInsets.Type.navigationBars());
                } else if (!BuildConfig.APPEARANCE_STATUS_BAR) {
                    controller.hide(WindowInsets.Type.statusBars());
                }
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            } else if (BuildConfig.FEATURE_IMMERSIVE) {
                currentWindow.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            } else if (!BuildConfig.APPEARANCE_STATUS_BAR) {
                currentWindow.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }
        });
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applySystemBars();
    }

    void maybeShowRatePrompt() {
        int threshold = BuildConfig.FEATURE_RATE_PROMPT_AFTER;
        if (threshold <= 0 || ratePromptShown || isFinishing()) return;
        SharedPreferences prefs = getSharedPreferences("vexnesia", MODE_PRIVATE);
        if (prefs.getBoolean("rate_done", false)) return;
        int launches = prefs.getInt("launch_count", 0);
        int nextPrompt = prefs.getInt("rate_next_prompt", threshold);
        if (launches < nextPrompt) return;
        ratePromptShown = true;
        new AlertDialog.Builder(this)
                .setTitle("Suka aplikasi ini?")
                .setMessage("Beri nilai untuk " + BuildConfig.APP_NAME + " di Google Play.")
                .setPositiveButton("Nilai Sekarang", (dialog, which) -> {
                    prefs.edit().putBoolean("rate_done", true).apply();
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("market://details?id=" + getPackageName())));
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                                    "https://play.google.com/store/apps/details?id=" + getPackageName())));
                        } catch (Exception ignored) {}
                    }
                })
                .setNeutralButton("Nanti", (dialog, which) ->
                        prefs.edit().putInt("rate_next_prompt", launches + 3).apply())
                .setNegativeButton("Jangan Tampilkan Lagi", (dialog, which) ->
                        prefs.edit().putBoolean("rate_done", true).apply())
                .show();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);

        SharedPreferences prefs = getSharedPreferences("vexnesia", MODE_PRIVATE);
        prefs.edit().putInt("launch_count", prefs.getInt("launch_count", 0) + 1).apply();

        int theme = Color.parseColor(BuildConfig.THEME_COLOR);
        getWindow().setStatusBarColor(theme);
        getWindow().setNavigationBarColor(theme);
        // Sembunyi bilah status diterapkan applySystemBars() sesudah
        // setContentView; jangan sentuh WindowInsetsController di sini.
        if (Build.VERSION.SDK_INT >= 28
                && !"default".equals(BuildConfig.APPEARANCE_CAMERA_CUTOUT)) {
            WindowManager.LayoutParams cutoutParams = getWindow().getAttributes();
            switch (BuildConfig.APPEARANCE_CAMERA_CUTOUT) {
                case "short_edges":
                    cutoutParams.layoutInDisplayCutoutMode = WindowManager
                            .LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    break;
                case "never":
                    cutoutParams.layoutInDisplayCutoutMode = WindowManager
                            .LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
                    break;
                case "always":
                    cutoutParams.layoutInDisplayCutoutMode =
                            Build.VERSION.SDK_INT >= 30
                                    ? WindowManager.LayoutParams
                                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                                    : WindowManager.LayoutParams
                                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    break;
                default:
                    cutoutParams.layoutInDisplayCutoutMode = WindowManager
                            .LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
                    break;
            }
            getWindow().setAttributes(cutoutParams);
        }
        if (BuildConfig.FEATURE_KEEP_AWAKE) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        try {
            String host = Uri.parse(BuildConfig.WEBSITE_URL).getHost();
            initialHost = host == null ? "" : host.toLowerCase();
        } catch (Exception ignored) {}

        FrameLayout root = new FrameLayout(this);
        rootLayout = root;
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        if (BuildConfig.OFFLINE_ASSETS) {
            // HTML tempel/unggahan dibundel di assets/www dan dibuka offline.
            s.setAllowFileAccess(true);
            s.setAllowContentAccess(true);
            s.setAllowFileAccessFromFileURLs(true);
            s.setAllowUniversalAccessFromFileURLs(false);
        }
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(BuildConfig.FEATURE_ZOOM);
        s.setBuiltInZoomControls(BuildConfig.FEATURE_ZOOM);
        s.setDisplayZoomControls(false);
        s.setTextZoom(BuildConfig.FEATURE_TEXT_SIZE);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(BuildConfig.PERM_LOCATION || proGroup("location"));
        String customUa = decode(BuildConfig.FEATURE_USER_AGENT_B64).trim();
        if (!customUa.isEmpty()) {
            s.setUserAgentString(customUa);
        } else if (BuildConfig.APPEARANCE_DESKTOP_MODE) {
            s.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36 Vexnesia/1.0");
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
        } else {
            s.setUserAgentString(s.getUserAgentString() + " Vexnesia/1.0");
        }
        if (BuildConfig.FEATURE_FORCE_DARK
                && WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(s, WebSettingsCompat.FORCE_DARK_ON);
        }
        if (BuildConfig.FEATURE_CLEAR_CACHE) {
            web.clearCache(true);
            web.clearHistory();
        }
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri uri = req.getUrl();
                String url = uri.toString();
                String scheme = uri.getScheme();
                if ("file".equals(scheme)) {
                    // Hanya aset offline milik aplikasi sendiri yang boleh
                    // dinavigasi; jalur file lain di HP ditolak.
                    return !(BuildConfig.OFFLINE_ASSETS
                            && url.startsWith("file:///android_asset/www/"));
                }
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    if (BuildConfig.FEATURE_EXTERNAL_BROWSER && !isInternalHost(uri.getHost())) {
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(intent);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this,
                                    "Browser tujuan tidak ditemukan.", Toast.LENGTH_LONG).show();
                        }
                        return true;
                    }
                    return false;
                }
                try {
                    Intent i;
                    if (url.startsWith("intent://")) i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                    else i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this,
                            "Aplikasi tujuan tidak ditemukan.", Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap fav) {
                if (proBridge != null) proBridge.injectJs();
                pageSettled = false;
                setLoadingVisible(true);
                errorBox.setVisibility(View.GONE);
            }

            @Override public void onPageFinished(WebView v, String url) {
                if (proBridge != null) proBridge.injectJs();
                pageSettled = true;
                setLoadingVisible(false);
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                maybeHideSplash();
                new Handler(Looper.getMainLooper()).postDelayed(
                        MainActivity.this::maybeShowRatePrompt, 1200);
            }

            @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    pageSettled = true;
                    setLoadingVisible(false);
                    if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                    maybeHideSplash();
                    errorBox.setVisibility(View.VISIBLE);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                setLoadingVisible(p < 100);
                if (p >= 100 && swipeRefresh != null) swipeRefresh.setRefreshing(false);
            }

            @Override public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }

            @Override public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermission == request) pendingWebPermission = null;
            }

            @Override public void onGeolocationPermissionsShowPrompt(
                    String origin, GeolocationPermissions.Callback callback) {
                if (!BuildConfig.PERM_LOCATION && !proGroup("location")) {
                    callback.invoke(origin, false, false);
                    return;
                }
                if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                        || hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                    callback.invoke(origin, true, false);
                    return;
                }
                pendingGeoOrigin = origin;
                pendingGeoCallback = callback;
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, GEO_PERMISSION_REQ);
            }

            @Override public boolean onShowFileChooser(
                    WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                if (!BuildConfig.PERM_FILES && !BuildConfig.PERM_CAMERA
                        && !proGroup("files") && !proGroup("camera_audio")) {
                    cb.onReceiveValue(null);
                    Toast.makeText(MainActivity.this,
                            "Upload file tidak diaktifkan untuk aplikasi ini.",
                            Toast.LENGTH_LONG).show();
                    return true;
                }
                fileCallback = cb;
                cameraPhotoUri = null;
                try {
                    Intent captureIntent = (BuildConfig.PERM_CAMERA
                            || proGroup("camera_audio"))
                            ? createCameraCaptureIntent() : null;
                    Intent intent;
                    if (BuildConfig.PERM_FILES || proGroup("files")) {
                        Intent pickerIntent = params.createIntent();
                        if (captureIntent != null) {
                            intent = new Intent(Intent.ACTION_CHOOSER);
                            intent.putExtra(Intent.EXTRA_INTENT, pickerIntent);
                            intent.putExtra(Intent.EXTRA_TITLE, "Pilih file atau ambil foto");
                            intent.putExtra(Intent.EXTRA_INITIAL_INTENTS,
                                    new Intent[]{captureIntent});
                        } else {
                            intent = pickerIntent;
                        }
                    } else {
                        if (captureIntent == null) {
                            throw new IllegalStateException("Kamera tidak tersedia");
                        }
                        intent = captureIntent;
                    }
                    startActivityForResult(intent, FILE_REQ);
                    return true;
                } catch (Exception e) {
                    fileCallback = null;
                    cameraPhotoUri = null;
                    Toast.makeText(MainActivity.this,
                            "Pemilih file tidak bisa dibuka.", Toast.LENGTH_LONG).show();
                    return false;
                }
            }
        });

        web.setDownloadListener((url, ua, disposition, mime, len) -> {
            try {
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mime);
                r.addRequestHeader("User-Agent", ua);
                String name = URLUtil.guessFileName(url, disposition, mime);
                r.setTitle(name);
                r.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "Unduhan dimulai.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {}
            }
        });

        swipeRefresh = new SwipeRefreshLayout(this);
        swipeRefresh.setEnabled(BuildConfig.FEATURE_PULL_REFRESH);
        swipeRefresh.setColorSchemeColors(theme);
        swipeRefresh.setOnRefreshListener(() -> web.reload());
        swipeRefresh.addView(web, new SwipeRefreshLayout.LayoutParams(-1, -1));
        if (BuildConfig.APPEARANCE_ACTION_BAR) {
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            LinearLayout actionBar = new LinearLayout(this);
            actionBar.setOrientation(LinearLayout.HORIZONTAL);
            actionBar.setGravity(Gravity.CENTER_VERTICAL);
            actionBar.setBackgroundColor(theme);
            actionBar.setPadding(dp(4), dp(6), dp(16), dp(6));
            Button backButton = new Button(this);
            backButton.setText("\u2039");
            backButton.setTextSize(22);
            backButton.setTextColor(Color.WHITE);
            backButton.setBackgroundColor(Color.TRANSPARENT);
            backButton.setContentDescription("Kembali");
            backButton.setOnClickListener(v -> onBackPressed());
            actionBar.addView(backButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView actionTitle = new TextView(this);
            actionTitle.setText(BuildConfig.APP_NAME);
            actionTitle.setTextColor(Color.WHITE);
            actionTitle.setTextSize(18);
            actionTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            actionTitle.setSingleLine(true);
            actionTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            actionBar.addView(actionTitle, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            column.addView(actionBar, new LinearLayout.LayoutParams(-1,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            column.addView(swipeRefresh, new LinearLayout.LayoutParams(-1, 0, 1f));
            root.addView(column, new FrameLayout.LayoutParams(-1, -1));
        } else {
            root.addView(swipeRefresh, new FrameLayout.LayoutParams(-1, -1));
        }
        if (!BuildConfig.APPEARANCE_REMOVE_WATERMARK) {
            TextView watermark = new TextView(this);
            watermark.setText("Dibuat dengan Vexnesia");
            watermark.setTextSize(10);
            watermark.setTextColor(0xCCFFFFFF);
            watermark.setBackgroundColor(0x66000000);
            watermark.setPadding(dp(8), dp(3), dp(8), dp(3));
            FrameLayout.LayoutParams watermarkParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
            watermarkParams.setMargins(dp(10), dp(10), dp(10), dp(10));
            root.addView(watermark, watermarkParams);
        }

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.getProgressDrawable().setColorFilter(theme, android.graphics.PorterDuff.Mode.SRC_IN);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP));

        circularProgress = new ProgressBar(this);
        FrameLayout.LayoutParams circularParams =
                new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER);
        root.addView(circularProgress, circularParams);
        setLoadingVisible(true);

        shareButton = new Button(this);
        shareButton.setText("Bagikan");
        shareButton.setAllCaps(false);
        shareButton.setTextColor(Color.WHITE);
        shareButton.setBackgroundColor(theme);
        shareButton.setPadding(dp(18), dp(10), dp(18), dp(10));
        shareButton.setVisibility(BuildConfig.FEATURE_SHARE ? View.VISIBLE : View.GONE);
        shareButton.setOnClickListener(v -> {
            String current = web.getUrl();
            if (current == null || current.isEmpty()) current = BuildConfig.WEBSITE_URL;
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, BuildConfig.APP_NAME);
            send.putExtra(Intent.EXTRA_TEXT, BuildConfig.APP_NAME + "\n" + current);
            startActivity(Intent.createChooser(send, "Bagikan aplikasi"));
        });
        FrameLayout.LayoutParams shareParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        shareParams.setMargins(dp(16), dp(16), dp(16), dp(20));
        root.addView(shareButton, shareParams);

        splash = new LinearLayout(this);
        splash.setOrientation(LinearLayout.VERTICAL);
        splash.setGravity(Gravity.CENTER);
        splash.setPadding(dp(32), dp(32), dp(32), dp(32));
        try {
            splash.setBackgroundColor(Color.parseColor(BuildConfig.FEATURE_SPLASH_COLOR));
        } catch (Exception e) {
            splash.setBackgroundColor(theme);
        }
        ImageView splashIcon = new ImageView(this);
        try {
            splashIcon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        } catch (Exception ignored) {}
        splashIcon.setContentDescription(BuildConfig.APP_NAME);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(96), dp(96));
        iconParams.bottomMargin = dp(20);
        splash.addView(splashIcon, iconParams);
        TextView splashTitle = new TextView(this);
        splashTitle.setText(BuildConfig.APP_NAME);
        splashTitle.setTextColor(Color.WHITE);
        splashTitle.setTextSize(28);
        splashTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        splashTitle.setGravity(Gravity.CENTER);
        splash.addView(splashTitle);
        ProgressBar splashProgress = new ProgressBar(this);
        LinearLayout.LayoutParams splashProgressParams =
                new LinearLayout.LayoutParams(dp(44), dp(44));
        splashProgressParams.topMargin = dp(22);
        splash.addView(splashProgress, splashProgressParams);
        splash.setVisibility(BuildConfig.FEATURE_SPLASH ? View.VISIBLE : View.GONE);
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));

        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorBox.setPadding(dp(28), dp(28), dp(28), dp(28));
        errorBox.setBackgroundColor(BuildConfig.FEATURE_FORCE_DARK ? 0xFF111827 : 0xFFF3EFE2);
        errorBox.setVisibility(View.GONE);
        String offlineTitle = decode(BuildConfig.FEATURE_OFFLINE_TITLE_B64).trim();
        String offlineMessage = decode(BuildConfig.FEATURE_OFFLINE_MESSAGE_B64).trim();
        TextView errorTitle = new TextView(this);
        errorTitle.setText(offlineTitle.isEmpty() ? "Tidak bisa membuka halaman" : offlineTitle);
        errorTitle.setTextSize(22);
        errorTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        errorTitle.setTextColor(BuildConfig.FEATURE_FORCE_DARK ? Color.WHITE : 0xFF14231E);
        errorTitle.setGravity(Gravity.CENTER);
        errorBox.addView(errorTitle);
        TextView errorMessage = new TextView(this);
        errorMessage.setText(offlineMessage.isEmpty()
                ? "Periksa koneksi internetmu, lalu coba lagi." : offlineMessage);
        errorMessage.setTextSize(15);
        errorMessage.setTextColor(BuildConfig.FEATURE_FORCE_DARK ? 0xFFD1D5DB : 0xFF5D6E64);
        errorMessage.setGravity(Gravity.CENTER);
        errorMessage.setPadding(0, dp(10), 0, dp(18));
        errorBox.addView(errorMessage);
        Button retry = new Button(this);
        retry.setText("Coba Lagi");
        retry.setAllCaps(false);
        retry.setOnClickListener(v -> {
            errorBox.setVisibility(View.GONE);
            web.reload();
        });
        errorBox.addView(retry, new LinearLayout.LayoutParams(-1, dp(52)));
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
        applySystemBars();
        proBridge = new ProBridge(this, web, root);
        proBridge.attach();
        if (b != null) web.restoreState(b);
        else web.loadUrl(BuildConfig.WEBSITE_URL);

        int splashMs = Math.max(0, BuildConfig.FEATURE_SPLASH_DURATION) * 1000;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            splashTimeElapsed = true;
            maybeHideSplash();
        }, splashMs);
        // Jangan biarkan splash mengunci aplikasi bila website sangat lambat.
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            pageSettled = true;
            splashTimeElapsed = true;
            maybeHideSplash();
        }, Math.max(splashMs, 8000));
    }

    void handleWebPermissionRequest(PermissionRequest request) {
        List<String> androidPermissions = new ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && (BuildConfig.PERM_CAMERA || proGroup("camera_audio"))) {
                androidPermissions.add(Manifest.permission.CAMERA);
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && (BuildConfig.PERM_MICROPHONE || proGroup("camera_audio"))) {
                androidPermissions.add(Manifest.permission.RECORD_AUDIO);
            }
        }
        if (androidPermissions.isEmpty()) {
            request.deny();
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String permission : androidPermissions) {
            if (!hasPermission(permission)) missing.add(permission);
        }
        if (missing.isEmpty()) {
            grantWebResources(request);
        } else {
            pendingWebPermission = request;
            requestPermissions(missing.toArray(new String[0]), WEB_PERMISSION_REQ);
        }
    }

    void grantWebResources(PermissionRequest request) {
        List<String> granted = new ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && (BuildConfig.PERM_CAMERA || proGroup("camera_audio"))
                    && hasPermission(Manifest.permission.CAMERA)) {
                granted.add(resource);
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && (BuildConfig.PERM_MICROPHONE || proGroup("camera_audio"))
                    && hasPermission(Manifest.permission.RECORD_AUDIO)) {
                granted.add(resource);
            }
        }
        if (granted.isEmpty()) request.deny();
        else request.grant(granted.toArray(new String[0]));
    }

    Intent createCameraCaptureIntent() throws IOException {
        File dir = new File(getCacheDir(), "camera");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Folder kamera tidak bisa dibuat");
        File photo = File.createTempFile("foto-", ".jpg", dir);
        cameraPhotoUri = FileProvider.getUriForFile(
                this, getPackageName() + ".fileprovider", photo);
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, cameraPhotoUri);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (proBridge != null) proBridge.captureLaunchIntent(intent);
    }

    @Override protected void onDestroy() {
        if (proBridge != null) proBridge.destroy();
        super.onDestroy();
    }

    @Override public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (proBridge != null && proBridge.onRequestPermissionsResult(requestCode)) {
            return;
        }
        if (requestCode == WEB_PERMISSION_REQ && pendingWebPermission != null) {
            PermissionRequest request = pendingWebPermission;
            pendingWebPermission = null;
            grantWebResources(request);
        } else if (requestCode == GEO_PERMISSION_REQ && pendingGeoCallback != null) {
            boolean granted = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    || hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION);
            pendingGeoCallback.invoke(pendingGeoOrigin, granted, false);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
        }
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (proBridge != null && proBridge.onActivityResult(req, res, data)) {
            return;
        }
        if (req == FILE_REQ && fileCallback != null) {
            Uri[] result = null;
            if (res == RESULT_OK) {
                if (data != null && data.getClipData() != null) {
                    result = new Uri[data.getClipData().getItemCount()];
                    for (int i = 0; i < result.length; i++) {
                        result[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data != null && data.getData() != null) {
                    result = new Uri[]{data.getData()};
                } else if (cameraPhotoUri != null) {
                    result = new Uri[]{cameraPhotoUri};
                }
            }
            fileCallback.onReceiveValue(result);
            fileCallback = null;
            cameraPhotoUri = null;
        }
    }

    @Override public void onBackPressed() {
        if (errorBox.getVisibility() == View.VISIBLE) {
            errorBox.setVisibility(View.GONE);
            web.reload();
        } else if (web.canGoBack()) {
            web.goBack();
        } else if (BuildConfig.FEATURE_EXIT_CONFIRMATION) {
            new AlertDialog.Builder(this)
                    .setTitle("Keluar dari aplikasi?")
                    .setMessage("Kamu akan keluar dari " + BuildConfig.APP_NAME + ".")
                    .setNegativeButton("Tetap di Sini", null)
                    .setPositiveButton("Keluar", (dialog, which) -> finish())
                    .show();
        } else {
            super.onBackPressed();
        }
    }
}
