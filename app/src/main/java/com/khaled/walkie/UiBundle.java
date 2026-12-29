package com.khaled.walkie;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import android.util.Base64;

/**
 * The interface bundle: downloaded data that describes the screens.
 *
 * Order of trust, enforced in this order: signature over the exact bytes, then the declared
 * sha256, then a parse check, and only then the pointer moves. Any failure leaves the previous
 * bundle active. No code from the bundle is ever executed.
 */
public class UiBundle {

    public static final String MANIFEST = "https://raw.githubusercontent.com/nafe3store1/walkie-bundles/main/latest.json";
    public static final String PUBKEY_B64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEuTPFtOF5nxo2gur5+1ntOVU3aTvrVFQjJoN02ocPcn/AqWtiVJmaz6Ixw+MHnckDeMB7yk2gq4kBpFwZ/CwGvw==";

    /** Result of a check, for the diagnostics line. */
    public static class Status {
        public boolean updated;
        public String message = "";
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "bundle");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File activeFile(Context c) {
        return new File(dir(c), "active");
    }

    public static int activeVersion(Context c) {
        try {
            JSONObject o = new JSONObject(read(activeFile(c)));
            return o.optInt("version", 0);
        } catch (Exception e) {
            return 0;
        }
    }

    /** The screen definitions in force: the active bundle, else the one built into the APK. */
    public static JSONObject spec(Context c) {
        JSONObject fromDisk = tryLoad(new File(dir(c), "ui.json"));
        if (fromDisk != null) return fromDisk;
        JSONObject prev = tryLoad(new File(dir(c), "prev.json"));
        if (prev != null) return prev;
        return tryLoadAsset(c);
    }

    private static JSONObject tryLoad(File f) {
        try {
            if (!f.exists() || f.length() == 0) return null;
            JSONObject o = new JSONObject(read(f));
            if (o.optJSONObject("screens") == null) return null;
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject tryLoadAsset(Context c) {
        try {
            InputStream in = c.getAssets().open("ui.json");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return new JSONObject(new String(bos.toByteArray(), "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    /** Checks the published manifest; installs a newer, correctly signed bundle. Blocking. */
    public static Status check(Context c) {
        Status st = new Status();
        try {
            // cache-buster: the CDN in front of raw.githubusercontent can serve a stale
            // manifest for a few minutes after a publish
            JSONObject man = new JSONObject(http(MANIFEST + "?t=" + System.currentTimeMillis()));
            int version = man.optInt("version", 0);
            if (version <= activeVersion(c)) {
                st.message = "الباندل محدّث (" + activeVersion(c) + ")";
                return st;
            }
            String url = man.optString("url", "");
            String wantSha = man.optString("sha256", "");
            String sigB64 = man.optString("sig", "");
            if (url.isEmpty() || wantSha.isEmpty() || sigB64.isEmpty()) {
                st.message = "بيان الباندل ناقص";
                return st;
            }
            byte[] bytes = download(url);
            byte[] sig = Base64.decode(sigB64, Base64.DEFAULT);
            if (!verify(bytes, sig)) {
                st.message = "توقيع الباندل غلط — مرفوض";
                return st;
            }
            if (!sha256(bytes).equalsIgnoreCase(wantSha)) {
                st.message = "هاش الباندل مش مطابق — مرفوض";
                return st;
            }
            JSONObject parsed = new JSONObject(new String(bytes, "UTF-8"));
            if (parsed.optJSONObject("screens") == null) {
                st.message = "الباندل مش مفهوم — مرفوض";
                return st;
            }
            // activate: keep the old one as prev.json, then swap in the new one
            File cur = new File(dir(c), "ui.json");
            if (cur.exists()) copy(cur, new File(dir(c), "prev.json"));
            File tmp = new File(dir(c), "ui.json.new");
            write(tmp, bytes);
            if (!tmp.renameTo(cur)) {
                cur.delete();
                write(cur, bytes);
                tmp.delete();
            }
            JSONObject ptr = new JSONObject();
            ptr.put("version", version);
            write(activeFile(c), ptr.toString().getBytes("UTF-8"));
            st.updated = true;
            st.message = "الباندل اتحدّث لـ" + version;
            return st;
        } catch (Exception e) {
            st.message = "الباندل مش واصل — على القديم";
            return st;
        }
    }

    /** Rolls back to the previous bundle when the active one stops parsing. */
    public static boolean rollback(Context c) {
        File prev = new File(dir(c), "prev.json");
        if (!prev.exists()) return false;
        try {
            copy(prev, new File(dir(c), "ui.json"));
            prev.delete();
            JSONObject ptr = new JSONObject();
            ptr.put("version", 0);
            write(activeFile(c), ptr.toString().getBytes("UTF-8"));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------- crypto / io ----------------

    private static boolean verify(byte[] data, byte[] sig) {
        try {
            byte[] der = Base64.decode(PUBKEY_B64, Base64.DEFAULT);
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(key);
            s.update(data);
            return s.verify(sig);
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256(byte[] b) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] h = md.digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : h) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static String http(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "walkie-app");
        return new String(download(url), "UTF-8");
    }

    private static byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "walkie-app");
        c.setInstanceFollowRedirects(true);
        int code = c.getResponseCode();
        if (code < 200 || code >= 300) throw new Exception("http " + code);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        c.disconnect();
        return bos.toByteArray();
    }

    private static String read(File f) throws Exception {
        InputStream in = new java.io.FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static void write(File f, byte[] b) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        out.write(b);
        out.flush();
        out.close();
    }

    private static void copy(File from, File to) throws Exception {
        write(to, read(from).getBytes("UTF-8"));
    }
}
