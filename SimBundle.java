import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Walks the same steps the shell walks when it picks up a bundle: fetch the manifest, compare
 * versions, download, verify the signature over the exact bytes, compare sha256, parse, then
 * activate by writing ui.json plus the pointer file. Nothing is assumed: every step prints.
 */
public class SimBundle {

    static final String PUBKEY_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEuTPFtOF5nxo2gur5+1ntOVU3aTvrVFQjJoN02ocPcn/AqWtiVJmaz6Ixw+MHnckDeMB7yk2gq4kBpFwZ/CwGvw==";
    static final String MANIFEST = "https://raw.githubusercontent.com/nafe3store1/walkie-bundles/main/latest.json";

    public static void main(String[] a) throws Exception {
        File dir = new File("/tmp/simbundle");
        dir.mkdirs();

        System.out.println("1. fetch manifest");
        String man = new String(get(MANIFEST + "?t=" + System.currentTimeMillis()), "UTF-8");
        int version = Integer.parseInt(num(man, "version"));
        String url = str(man, "url");
        String wantSha = str(man, "sha256");
        String sig = str(man, "sig");
        System.out.println("   manifest version " + version + ", url " + url);

        int active = 0;
        File ptr = new File(dir, "active");
        if (ptr.exists()) {
            active = Integer.parseInt(num(new String(Files.readAllBytes(ptr.toPath()), "UTF-8"), "version"));
        }
        System.out.println("2. active version on device: " + active);
        if (version <= active) {
            System.out.println("   nothing newer, keeping the current bundle");
            return;
        }

        System.out.println("3. download bundle");
        byte[] body = get(url);
        System.out.println("   " + body.length + " bytes");

        System.out.println("4. verify signature");
        byte[] der = Base64.getDecoder().decode(PUBKEY_B64);
        PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initVerify(key);
        s.update(body);
        boolean sigOk = s.verify(Base64.getDecoder().decode(sig));
        System.out.println("   signature " + (sigOk ? "valid" : "INVALID"));
        if (!sigOk) throw new IllegalStateException("rejected: bad signature");

        System.out.println("5. verify sha256");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest(body)) sb.append(String.format("%02x", x));
        boolean shaOk = sb.toString().equalsIgnoreCase(wantSha);
        System.out.println("   " + sb + " -> " + (shaOk ? "match" : "MISMATCH"));
        if (!shaOk) throw new IllegalStateException("rejected: hash mismatch");

        System.out.println("6. parse");
        String json = new String(body, "UTF-8");
        for (String screen : new String[]{"onboard", "home", "chat", "call"}) {
            if (!json.contains("\"" + screen + "\"")) throw new IllegalStateException("missing screen " + screen);
        }
        System.out.println("   screens present: onboard, home, chat, call");

        System.out.println("7. activate");
        File cur = new File(dir, "ui.json");
        if (cur.exists()) {
            Files.copy(cur.toPath(), new File(dir, "prev.json").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        FileOutputStream out = new FileOutputStream(cur);
        out.write(body);
        out.close();
        FileOutputStream p = new FileOutputStream(ptr);
        p.write(("{\"version\":" + version + "}").getBytes("UTF-8"));
        p.close();
        System.out.println("   active pointer now " + version + ", ui.json " + cur.length() + " bytes");

        System.out.println("8. read back what the shell would render");
        String active2 = new String(Files.readAllBytes(cur.toPath()), "UTF-8");
        System.out.println("   home header title present: " + active2.contains("\"ووكي توكي\""));
        System.out.println("DONE");
    }

    static String str(String json, String name) {
        int i = json.indexOf("\"" + name + "\"");
        int c = json.indexOf(':', i);
        int q1 = json.indexOf('"', c);
        int q2 = json.indexOf('"', q1 + 1);
        return json.substring(q1 + 1, q2);
    }

    static String num(String json, String name) {
        int i = json.indexOf("\"" + name + "\"");
        int c = json.indexOf(':', i) + 1;
        StringBuilder sb = new StringBuilder();
        for (int k = c; k < json.length(); k++) {
            char ch = json.charAt(k);
            if (ch >= '0' && ch <= '9') sb.append(ch);
            else if (sb.length() > 0) break;
        }
        return sb.length() == 0 ? "0" : sb.toString();
    }

    static byte[] get(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setRequestProperty("User-Agent", "walkie-app");
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }
}
