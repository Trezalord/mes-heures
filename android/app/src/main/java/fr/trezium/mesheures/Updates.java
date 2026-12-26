package fr.trezium.mesheures;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONObject;

/**
 * Deux sortes de mises a jour :
 * - la page (web/index.html), telechargee sans rien demander et essayee a l'ouverture suivante ;
 * - l'APK, propose par un bouton, car Android demande toujours une confirmation.
 * Une page qui ne demarre pas est abandonnee et la precedente revient.
 */
class Updates {
    static final int BUILT_IN = BuildConfig.VERSION_CODE;
    private static final int TRIES = 3;
    private final Context ctx;
    private final SharedPreferences prefs;
    volatile int running;
    volatile boolean apkReady;

    /** Un seul exemplaire, meme si Android recree l'ecran : pas de double telechargement. */
    private static Updates one;
    static synchronized Updates of(Context c) { return one != null ? one : (one = new Updates(c)); }
    final java.util.concurrent.atomic.AtomicBoolean checking = new java.util.concurrent.atomic.AtomicBoolean();
    volatile long checked = -1;

    private Updates(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences("web", Context.MODE_PRIVATE);
    }
    private File page(int v) { return new File(ctx.getFilesDir(), "page-" + v + ".html"); }
    private int good() { int v = prefs.getInt("good", 0); return v > BUILT_IN && page(v).exists() ? v : BUILT_IN; }
    private int trial() { int v = prefs.getInt("trial", 0); return v > good() && page(v).exists() ? v : 0; }
    boolean waiting() { return trial() > 0 && running != trial(); }
    boolean onTrial() { return running > 0 && running == trial(); }

    /** Choisit la page a afficher. */
    synchronized void choose() {
        int t = trial();
        if (t > 0) {
            int n = prefs.getInt("tries", 0);
            if (n < TRIES) { prefs.edit().putInt("tries", n + 1).commit(); running = t; return; }
            reject();
        }
        running = good();
    }
    synchronized void accept() {
        if (!onTrial()) return;
        int old = good();
        prefs.edit().putInt("good", running).remove("trial").remove("tries").commit();
        if (old != BUILT_IN) page(old).delete();
    }
    synchronized void reject() {
        int t = prefs.getInt("trial", 0);
        prefs.edit().putInt("bad", t).remove("trial").remove("tries").commit();
        page(t).delete();
        Log.w("MesHeures", "page " + t + " abandonnee");
    }
    InputStream open() throws IOException {
        return running == BUILT_IN ? ctx.getAssets().open("index.html") : new FileInputStream(page(running));
    }

    /** A appeler hors du fil principal. */
    boolean check() {
        try {
            JSONObject j = new JSONObject(new String(get("version.json", 100_000), "UTF-8"));
            apkReady = j.getInt("native") > BuildConfig.NATIVE;
            int web = j.getInt("web"), known = Math.max(Math.max(good(), trial()), prefs.getInt("bad", 0));
            if (web > known && j.getInt("needs") <= BuildConfig.NATIVE) {
                byte[] b = get("index.html", 5_000_000);
                if (!sha(b).equals(j.getString("sha256"))) throw new IOException("page incomplete");
                synchronized (this) {
                    int before = prefs.getInt("trial", 0);
                    File tmp = new File(ctx.getFilesDir(), "page.tmp");
                    try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(b); o.getFD().sync(); }
                    if (!tmp.renameTo(page(web))) throw new IOException("ecriture impossible");
                    prefs.edit().putInt("trial", web).remove("tries").commit();
                    if (before > 0 && before != web && before != running) page(before).delete();
                }
                Log.i("MesHeures", "page " + web + " prete");
            }
            Log.i("MesHeures", "verification faite");
            return true;
        } catch (Exception e) { Log.i("MesHeures", "pas de mise a jour : " + e); return false; }
    }

    /** Telecharge l'APK, puis ouvre la confirmation d'Android. Android refuse un APK signe avec une autre cle. */
    void install(MainActivity act) throws Exception {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(ctx.getPackageName());
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            HttpURLConnection c = connect("mes-heures.apk");
            try (InputStream in = c.getInputStream(); OutputStream out = s.openWrite("apk", 0, -1)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            } finally { c.disconnect(); }
            String action = ctx.getPackageName() + ".INSTALL";
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context x, Intent i) {
                    int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                    if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                        if (ask != null) act.startActivity(ask);
                        return;
                    }
                    ctx.unregisterReceiver(this);
                    if (st != PackageInstaller.STATUS_SUCCESS) act.say("La mise à jour n'a pas été installée.");
                }
            };
            IntentFilter f = new IntentFilter(action);
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
            else ctx.registerReceiver(r, f);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(ctx, id, new Intent(action).setPackage(ctx.getPackageName()), flags).getIntentSender());
        } catch (Exception e) {
            try { pi.abandonSession(id); } catch (Exception ignored) { }
            throw e;
        }
    }

    private static HttpURLConnection connect(String name) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(BuildConfig.BASE + name).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }
    private static byte[] get(String name, int max) throws IOException {
        HttpURLConnection c = connect(name);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) { o.write(buf, 0, n); if (o.size() > max) throw new IOException("trop gros"); }
            return o.toByteArray();
        } finally { c.disconnect(); }
    }
    private static String sha(byte[] b) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", x));
        return s.toString();
    }
}
