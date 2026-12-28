package com.khaled.walkie;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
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

/** Checks GitHub Releases for a newer build and installs it from inside the app. */
public class Updater {

    public static final String REPO = "nafe3store1/walkie-talkie";
    public static final int VERSION_CODE = 10;
    public static final String VERSION_NAME = "1.9";
    private static boolean running = false;

    public static void checkAndInstall(final Activity act, final boolean manual) {
        if (running) return;
        running = true;
        if (manual) toast(act, "بنتأكد لو في نسخة جديدة…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject rel = new JSONObject(http("https://api.github.com/repos/" + REPO + "/releases/latest"));
                    final String tag = rel.optString("tag_name", "");
                    JSONArray assets = rel.optJSONArray("assets");
                    String apkUrl = null;
                    String apkName = "walkie.apk";
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.getJSONObject(i);
                            String n = a.optString("name", "");
                            if (n.endsWith(".apk")) {
                                apkUrl = a.optString("browser_download_url");
                                apkName = n;
                                break;
                            }
                        }
                    }
                    if (apkUrl == null) {
                        if (manual) toastOn(act, "مفيش نسخة جديدة متاحة");
                        return;
                    }
                    String clean = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                    if (!isNewer(clean, VERSION_NAME)) {
                        if (manual) toastOn(act, "أنت على أحدث نسخة (" + VERSION_NAME + ")");
                        return;
                    }
                    final String url = apkUrl;
                    final String fname = apkName;
                    File dir = new File(act.getCacheDir(), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    final File out = new File(dir, fname);
                    download(url, out);
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            toastOn(act, "نسخة " + tag + " جاهزة — جاري التثبيت");
                            install(act, out);
                        }
                    });
                } catch (Exception e) {
                    if (manual) toastOn(act, "مش عارفين نوصل بجيت هب دلوقتي");
                } finally {
                    running = false;
                }
            }
        }).start();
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
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "walkie-app");
        c.setInstanceFollowRedirects(true);
        InputStream in = c.getInputStream();
        FileOutputStream fos = new FileOutputStream(out);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        fos.close();
        in.close();
        c.disconnect();
    }

    private static void install(Context c, File apk) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        c.startActivity(i);
    }

    private static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }

    private static void toastOn(final Activity a, final String s) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(a, s, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
