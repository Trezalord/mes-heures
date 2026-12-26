package fr.trezium.mesheures;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.AtomicFile;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net", HOME = "https://" + HOST + "/index.html";
    private static final int PICK = 1;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable watchdog = this::tooSlow;
    private WebView web;
    private Updates updates;
    private AtomicFile data;
    private ValueCallback<Uri[]> picker;
    private long left = -1;
    private volatile long checked = -1;
    private final AtomicBoolean checking = new AtomicBoolean();
    /** Appele a l'ouverture s'il y a du reseau, puis chaque fois qu'il revient. */
    private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { check(); }
    };
    private volatile boolean installing;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        updates = new Updates(this);
        data = new AtomicFile(new File(getFilesDir(), "heures.json"));
        show();
    }

    private void show() {
        ui.removeCallbacks(watchdog);
        if (web != null) web.destroy();
        updates.choose();
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (!HOST.equals(r.getUrl().getHost())) return null;
                try {
                    if ("/index.html".equals(r.getUrl().getPath())) return new WebResourceResponse("text/html", "utf-8", updates.open());
                } catch (IOException e) { Log.e("MesHeures", "page illisible", e); }
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception e) { /* aucune appli */ }
                return true;
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                if (v == web) recreate();
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK);
                } catch (Exception e) { picker = null; return false; }
                return true;
            }
        });
        setContentView(web);
        web.loadUrl(HOME);
        if (updates.onTrial()) ui.postDelayed(watchdog, 20000);
    }
    private void tooSlow() { if (updates.onTrial()) { updates.reject(); show(); } }

    @Override protected void onStart() {
        super.onStart();
        long now = SystemClock.elapsedRealtime();
        if (left > 0 && now - left > 30 * 60000 && updates.waiting()) show();
        left = -1;
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network);
    }
    /** Au plus une verification reussie par quart d'heure ; un echec est retente. */
    private void check() {
        if (checked >= 0 && SystemClock.elapsedRealtime() - checked < 15 * 60000 || !checking.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                for (int i = 0; i < 3; i++) {
                    if (updates.check()) { checked = SystemClock.elapsedRealtime(); break; }
                    SystemClock.sleep(5000);
                }
            } finally { checking.set(false); }
            if (updates.apkReady) js("window.majPrete&&majPrete()");
        }).start();
    }
    @Override protected void onStop() { super.onStop(); getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network); left = SystemClock.elapsedRealtime(); ui.removeCallbacks(watchdog); }
    @Override protected void onDestroy() { ui.removeCallbacksAndMessages(null); if (web != null) web.destroy(); web = null; super.onDestroy(); }
    @Override public void onBackPressed() {
        web.evaluateJavascript("!!(window.retour&&retour())", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }
    @Override protected void onActivityResult(int q, int r, Intent i) {
        if (q != PICK || picker == null) return;
        picker.onReceiveValue(r == RESULT_OK && i != null && i.getData() != null ? new Uri[]{i.getData()} : null);
        picker = null;
    }
    private void js(String s) { ui.post(() -> { if (web != null) web.evaluateJavascript(s, null); }); }
    void say(String s) { ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }
    private void chooser(Intent i) { ui.post(() -> startActivity(Intent.createChooser(i, null))); }

    /** Fonctions appelees par la page. */
    private class Bridge {
        /** La page a bien demarre. */
        @JavascriptInterface public void ok() {
            Log.i("MesHeures", "ok page " + updates.running);
            updates.accept();
            ui.removeCallbacks(watchdog);
        }
        @JavascriptInterface public String load() throws IOException {
            try { return new String(data.readFully(), StandardCharsets.UTF_8); } catch (FileNotFoundException e) { return ""; }
        }
        @JavascriptInterface public synchronized boolean save(String json) {
            FileOutputStream o = null;
            try {
                o = data.startWrite();
                o.write(json.getBytes(StandardCharsets.UTF_8));
                data.finishWrite(o);
                return true;
            } catch (IOException e) { if (o != null) data.failWrite(o); return false; }
        }
        /** Enregistre dans Telechargements (Android 10 et plus) et ouvre le menu de partage. */
        @JavascriptInterface public String file(String name, String mime, String b64) {
            String n = name.replaceAll("[^A-Za-z0-9._-]", "_");
            byte[] b = Base64.decode(b64, Base64.DEFAULT);
            try {
                File dir = new File(getCacheDir(), "share");
                dir.mkdirs();
                try (FileOutputStream o = new FileOutputStream(new File(dir, n))) { o.write(b); }
            } catch (IOException e) { return ""; }
            boolean kept = false;
            if (Build.VERSION.SDK_INT >= 29) try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, n);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri d = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                try (OutputStream o = getContentResolver().openOutputStream(d)) { o.write(b); }
                kept = true;
            } catch (Exception e) { Log.w("MesHeures", "telechargements", e); }
            Uri u = Uri.parse("content://" + getPackageName() + ".share/" + n);
            Intent i = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri(n, u));
            chooser(i);
            return kept ? "telechargements" : "partage";
        }
        @JavascriptInterface public void text(String t) { chooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)); }
        @JavascriptInterface public String info() throws Exception {
            return new JSONObject().put("page", updates.running).put("apk", BuildConfig.VERSION_NAME).put("android", Build.VERSION.RELEASE)
                    .put("telephone", Build.MANUFACTURER + " " + Build.MODEL).toString();
        }
        @JavascriptInterface public boolean apkReady() { return updates.apkReady; }
        @JavascriptInterface public void update() {
            if (installing) return;
            installing = true;
            say("Téléchargement de la mise à jour…");
            new Thread(() -> {
                try { updates.install(MainActivity.this); }
                catch (Exception e) { Log.w("MesHeures", "installation", e); say("Le téléchargement a échoué. Réessaie avec du réseau."); }
                installing = false;
            }).start();
        }
    }
}
