import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Same verification path the app runs, executed on the JVM to prove the published bundle
 * passes it: fetch manifest, fetch bundle, verify ECDSA, compare sha256.
 */
public class VerifyBundle {

    static final String PUBKEY_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEuTPFtOF5nxo2gur5+1ntOVU3aTvrVFQjJoN02ocPcn/AqWtiVJmaz6Ixw+MHnckDeMB7yk2gq4kBpFwZ/CwGvw==";
    static final String MANIFEST = "https://raw.githubusercontent.com/nafe3store1/walkie-bundles/main/latest.json";

    public static void main(String[] a) throws Exception {
        String man = new String(get(MANIFEST), "UTF-8");
        String version = field(man, "version");
        String url = field(man, "url");
        String wantSha = field(man, "sha256");
        String sig = field(man, "sig");
        byte[] body = get(url);
        byte[] sigBytes = Base64.getDecoder().decode(sig);

        byte[] der = Base64.getDecoder().decode(PUBKEY_B64);
        PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initVerify(key);
        s.update(body);
        boolean ok = s.verify(sigBytes);

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] h = md.digest(body);
        StringBuilder sb = new StringBuilder();
        for (byte x : h) sb.append(String.format("%02x", x));
        boolean shaOk = sb.toString().equalsIgnoreCase(wantSha);

        System.out.println("version  " + version);
        System.out.println("bytes    " + body.length);
        System.out.println("sha256   " + sb);
        System.out.println("sig ok   " + ok);
        System.out.println("hash ok  " + shaOk);

        // tamper test: a single changed byte must fail the signature
        byte[] bad = body.clone();
        bad[bad.length - 2] = (byte) (bad[bad.length - 2] ^ 0x01);
        Signature s2 = Signature.getInstance("SHA256withECDSA");
        s2.initVerify(key);
        s2.update(bad);
        System.out.println("tamper rejected " + (!s2.verify(sigBytes)));

        if (!ok || !shaOk) System.exit(1);
    }

    static String field(String json, String name) {
        int i = json.indexOf("\"" + name + "\"");
        int c = json.indexOf(':', i);
        int q1 = json.indexOf('"', c);
        int q2 = json.indexOf('"', q1 + 1);
        return json.substring(q1 + 1, q2);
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
