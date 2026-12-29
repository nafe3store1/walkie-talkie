package com.khaled.walkie;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** In-app updates: read GitHub Releases, download the APK, hand it to the installer. */
public class Updater {

    public static final String REPO = "nafe3store1/walkie-talkie";
    public static final int VERSION_CODE = 18;
    public static final String VERSION_NAME = "3.2";

    public interface Callback {
        /** newer == false means this build is already the latest. */
        void onChecked(String latestVersion, boolean newer, boolean downloaded);
        void onFailed(String why);
    }

    private static boolean busy = false;

    public static String currentVersion() {
        return VERSION_NAME;
    }

    /** Looks at the latest release; never downloads on its own. */
    public static void check(final Context ctx, final Callback cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final Release rel = latest();
                    final String clean = rel.version;
                    final boolean newer = isNewer(clean, VERSION_NAME);
                    final String url = rel.url;
                    final String name = rel.name;
                    if (url != null) remember(ctx, url, name);
                    final boolean have = cachedFile(ctx, clean) != null;
                    main(new Runnable() {
                        @Override
                        public void run() {
                            cb.onChecked(clean, newer, have);
                        }
                    });
                } catch (Exception e) {
                    main(new Runnable() {
                        @Override
                        public void run() {
                            cb.onFailed("مش عارفين نوصل بجيت هب دلوقتي");
                        }
                    });
                }
            }
        }).start();
    }

    /** Downloads the pending release, then installs it. */
    public static void downloadAndInstall(final Activity act, final Callback cb) {
        if (busy) return;
        busy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Release rel = latest();
                    String clean = rel.version;
                    String url = rel.url;
                    if (url == null) throw new Exception("no apk");
                    File out = new File(ApkProvider.cacheDir(act), "walkie-" + clean + ".apk");
                    if (!out.exists() || out.length() == 0) download(url, out);
                    final File apk = out;
                    main(new Runnable() {
                        @Override
                        public void run() {
                            cb.onChecked("", false, true);
                            ApkProvider.install(act, apk);
                        }
                    });
                } catch (Exception e) {
                    main(new Runnable() {
                        @Override
                        public void run() {
                            cb.onFailed("التنزيل فشل — جرّب تاني");
                        }
                    });
                } finally {
                    busy = false;
                }
            }
        }).start();
    }

    /** Installs an APK already sitting in the cache. */
    public static void installCached(Activity act) {
        File f = ApkProvider.cached(act);
        if (f == null) {
            toast(act, "مفيش نسخة متنزّلة");
            return;
        }
        ApkProvider.install(act, f);
    }

    public static void installFile(Activity act, File f) {
        ApkProvider.install(act, f);
    }

    /** Called at start: drop installers we already handed over. */
    public static void cleanOld(Context ctx) {
        File dir = ApkProvider.cacheDir(ctx);
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (System.currentTimeMillis() - f.lastModified() > 24L * 60 * 60 * 1000) f.delete();
        }
    }

    public static File cachedFile(Context ctx, String version) {
        File f = new File(ApkProvider.cacheDir(ctx), "walkie-" + version + ".apk");
        return (f.exists() && f.length() > 0) ? f : null;
    }

    // ---------------- helpers ----------------

    /** tag + apk url for the newest release; API first, redirect fallback when the API is rate limited. */
    private static class Release {
        String version = "";
        String url;
        String name = "walkie.apk";
    }

    private static Release latest() throws Exception {
        Release r = new Release();
        try {
            JSONObject rel = new JSONObject(http("https://api.github.com/repos/" + REPO + "/releases/latest"));
            String tag = rel.optString("tag_name", "");
            r.version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            r.url = apkUrl(rel);
            r.name = apkName(rel);
            if (r.version.length() > 0 && r.url != null) return r;
        } catch (Exception ignored) {
        }
        // fallback: the html endpoint redirects to /releases/tag/<tag>, no rate limit
        String loc = redirect("https://github.com/" + REPO + "/releases/latest");
        int i = loc.indexOf("/releases/tag/");
        if (i < 0) throw new Exception("no release");
        String tag = loc.substring(i + "/releases/tag/".length());
        if (tag.indexOf('/') >= 0) tag = tag.substring(0, tag.indexOf('/'));
        r.version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
        r.name = "walkie-" + r.version + ".apk";
        r.url = "https://github.com/" + REPO + "/releases/download/" + tag + "/" + r.name;
        return r;
    }

    private static String redirect(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "walkie-app");
        c.setInstanceFollowRedirects(false);
        int code = c.getResponseCode();
        String loc = c.getHeaderField("Location");
        c.disconnect();
        if (loc == null || (code != 301 && code != 302 && code != 303 && code != 307 && code != 308)) {
            throw new Exception("no redirect");
        }
        return loc;
    }

    private static String apkUrl(JSONObject rel) {
        JSONArray assets = rel.optJSONArray("assets");
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a != null && a.optString("name", "").endsWith(".apk")) return a.optString("browser_download_url");
        }
        return null;
    }

    private static String apkName(JSONObject rel) {
        JSONArray assets = rel.optJSONArray("assets");
        if (assets == null) return "walkie.apk";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a != null && a.optString("name", "").endsWith(".apk")) return a.optString("name");
        }
        return "walkie.apk";
    }

    private static void remember(Context c, String url, String name) {
        c.getSharedPreferences("walkie", Context.MODE_PRIVATE).edit()
                .putString("pendingApkUrl", url).putString("pendingApkName", name).apply();
    }

    public static String pendingUrl(Context c) {
        return c.getSharedPreferences("walkie", Context.MODE_PRIVATE).getString("pendingApkUrl", "");
    }

    private static boolean isNewer(String remote, String local) {
        try {
            String[] a = remote.split("\\.");
            String[] b = local.split("\\.");
            for (int i = 0; i < Math.max(a.length, b.length); i++) {
                int x = i < a.length ? Integer.parseInt(a[i].replaceAll("[^0-9]", "0")) : 0;
                int y = i < b.length ? Integer.parseInt(b[i].replaceAll("[^0-9]", "0")) : 0;
                if (x > y) return true;
                if (x < y) return false;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static String http(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "walkie-app");
        InputStream in = c.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        c.disconnect();
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static void download(String url, File out) throws Exception {
        File part = new File(out.getParentFile(), out.getName() + ".part");
        if (part.exists()) part.delete();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "walkie-app");
        c.setInstanceFollowRedirects(true);
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("http " + code);
            InputStream in = c.getInputStream();
            FileOutputStream fos = new FileOutputStream(part);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            fos.flush();
            fos.close();
            in.close();
            if (part.length() == 0) throw new Exception("empty");
            if (out.exists()) out.delete();
            if (!part.renameTo(out)) throw new Exception("rename");
        } catch (Exception e) {
            part.delete();
            throw e;
        } finally {
            c.disconnect();
        }
    }

    private static void main(Runnable r) {
        new Handler(Looper.getMainLooper()).post(r);
    }

    private static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }
}
