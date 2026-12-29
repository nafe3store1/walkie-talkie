package com.khaled.walkie;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;

public class Api {

    public static final String BASE = "https://walkie.systemsn3.workers.dev";
    private static final int TIMEOUT = 20000;

    public static class NetException extends Exception {
        public NetException(String m) { super(m); }
    }

    private static HttpURLConnection open(String path, String method, String token) throws Exception {
        URL u = new URL(BASE + path);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setRequestProperty("Accept", "application/json");
        if (token != null && !token.isEmpty()) c.setRequestProperty("X-Token", token);
        return c;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static JSONObject parse(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        String body = in == null ? "" : readAll(in);
        if (code < 200 || code >= 300) throw new NetException("HTTP " + code + " " + body);
        return new JSONObject(body);
    }

    public static JSONObject get(String path, String token) throws Exception {
        HttpURLConnection c = open(path, "GET", token);
        try {
            return parse(c);
        } finally {
            c.disconnect();
        }
    }

    public static JSONObject post(String path, JSONObject body, String token) throws Exception {
        HttpURLConnection c = open(path, "POST", token);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        byte[] data = body.toString().getBytes("UTF-8");
        c.setFixedLengthStreamingMode(data.length);
        OutputStream os = c.getOutputStream();
        os.write(data);
        os.flush();
        os.close();
        try {
            return parse(c);
        } finally {
            c.disconnect();
        }
    }

    // ---------------- endpoints ----------------

    public static JSONObject register(String phone, String name) throws Exception {
        JSONObject b = new JSONObject();
        b.put("phone", phone);
        b.put("name", name);
        return post("/register", b, null);
    }

    public static void addContact(String token, String phone, String name) throws Exception {
        JSONObject b = new JSONObject();
        b.put("phone", phone);
        b.put("name", name);
        post("/contact", b, token);
    }

    public static JSONArray contacts(String token) throws Exception {
        return get("/contacts", token).optJSONArray("contacts");
    }

    public static JSONObject send(String token, String to, String kind, String text, String audioId, int dur) throws Exception {
        JSONObject b = new JSONObject();
        b.put("to", to);
        b.put("kind", kind);
        b.put("text", text == null ? "" : text);
        if (audioId != null) b.put("audioId", audioId);
        b.put("dur", dur);
        return post("/send", b, token);
    }

    public static JSONObject inbox(String token, long since) throws Exception {
        return get("/inbox?since=" + since, token);
    }

    public static void ack(String token, List<Long> ids) throws Exception {
        JSONArray arr = new JSONArray();
        for (Long id : ids) arr.put(id.longValue());
        JSONObject b = new JSONObject();
        b.put("ids", arr);
        post("/ack", b, token);
    }

    public static JSONObject state(String token, List<Long> ids) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        return get("/state?ids=" + sb.toString(), token);
    }

    public static JSONObject thread(String token, String peer) throws Exception {
        return get("/thread?peer=" + URLEncoder.encode(peer, "UTF-8"), token);
    }

    public static JSONObject markDone(String token, long id, boolean done) throws Exception {
        JSONObject b = new JSONObject();
        b.put("id", id);
        b.put("done", done ? 1 : 0);
        return post("/done", b, token);
    }

    public static JSONArray requests(String token) throws Exception {
        return get("/requests", token).optJSONArray("requests");
    }

    public static JSONObject ring(String token, String to) throws Exception {
        JSONObject b = new JSONObject();
        b.put("to", to);
        return post("/call/ring", b, token);
    }

    public static JSONObject callPoll(String token, long since) throws Exception {
        return get("/call/poll?since=" + since, token);
    }

    public static void callAnswer(String token, String callId, String state) throws Exception {
        JSONObject b = new JSONObject();
        b.put("callId", callId);
        b.put("state", state);
        post("/call/answer", b, token);
    }

    // ---------------- audio ----------------

    public static void uploadAudio(String token, String audioId, File file) throws Exception {
        int chunkSize = 400000;
        long len = file.length();
        int chunks = (int) Math.max(1, Math.ceil(len / (double) chunkSize));
        byte[] all = new byte[(int) len];
        InputStream in = new java.io.FileInputStream(file);
        int off = 0;
        while (off < all.length) {
            int n = in.read(all, off, all.length - off);
            if (n <= 0) break;
            off += n;
        }
        in.close();
        for (int i = 0; i < chunks; i++) {
            int start = i * chunkSize;
            int size = Math.min(chunkSize, all.length - start);
            byte[] part = new byte[size];
            System.arraycopy(all, start, part, 0, size);
            HttpURLConnection c = open("/audio?id=" + audioId + "&idx=" + i + "&chunks=" + chunks, "POST", token);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setFixedLengthStreamingMode(size);
            OutputStream os = c.getOutputStream();
            os.write(part);
            os.flush();
            os.close();
            parse(c);
            c.disconnect();
        }
    }

    public static boolean downloadAudio(String token, String audioId, File dest) throws Exception {
        JSONObject info = get("/audio-info/" + audioId, token);
        int chunks = info.optInt("chunks", 1);
        return downloadAudioKnown(token, audioId, chunks, dest);
    }

    public static boolean downloadAudioKnown(String token, String audioId, int chunks, File dest) throws Exception {
        FileOutputStream fos = new FileOutputStream(dest);
        try {
            for (int i = 0; i < chunks; i++) {
                HttpURLConnection c = open("/audio/" + audioId + "?idx=" + i, "GET", token);
                int code = c.getResponseCode();
                if (code != 200) throw new NetException("audio chunk " + code);
                InputStream in = c.getInputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                in.close();
                c.disconnect();
            }
        } finally {
            fos.close();
        }
        return dest.length() > 0;
    }
}
