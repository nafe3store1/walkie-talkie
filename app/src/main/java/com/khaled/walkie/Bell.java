package com.khaled.walkie;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.security.SecureRandom;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Doorbell: a small always-on WebSocket to this user's room on the server.
 * The server pings it the moment a message arrives, so the app stops asking
 * "anything new?" every second and just fetches when it is told to.
 * If the socket drops, the service keeps polling as a fallback.
 */
public class Bell {

    private static final String HOST = "walkie.systemsn3.workers.dev";

    public interface Listener {
        void onRing();
        void onState(boolean connected);
    }

    private SSLSocket socket;
    private InputStream in;
    private OutputStream out;
    private volatile boolean open = false;
    private volatile boolean running = false;
    private Thread thread;
    private Listener listener;

    public boolean connected() {
        return open;
    }

    public void start(final String room, final String who, Listener l) {
        if (running) return;
        listener = l;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                int backoff = 1000;
                while (running) {
                    try {
                        if (connect(room, who)) {
                            backoff = 1000;
                            if (listener != null) listener.onState(true);
                            readLoop();
                        }
                    } catch (Exception ignored) {
                    }
                    open = false;
                    if (listener != null) listener.onState(false);
                    if (!running) break;
                    try {
                        Thread.sleep(backoff);
                    } catch (InterruptedException e) {
                        break;
                    }
                    backoff = Math.min(backoff * 2, 30000);
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private boolean connect(String room, String who) {
        try {
            SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket s = (SSLSocket) f.createSocket();
            s.connect(new InetSocketAddress(HOST, 443), 12000);
            s.setSoTimeout(0);
            socket = s;
            in = s.getInputStream();
            out = s.getOutputStream();

            byte[] rnd = new byte[16];
            new SecureRandom().nextBytes(rnd);
            String key = android.util.Base64.encodeToString(rnd, android.util.Base64.NO_WRAP);
            String req = "GET /live?room=" + java.net.URLEncoder.encode(room, "UTF-8")
                    + "&who=" + java.net.URLEncoder.encode(who, "UTF-8") + " HTTP/1.1\r\n"
                    + "Host: " + HOST + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n\r\n";
            out.write(req.getBytes("UTF-8"));
            out.flush();

            String status = readLine();
            if (status == null || !status.contains("101")) {
                close();
                return false;
            }
            String line;
            while ((line = readLine()) != null && !line.isEmpty()) {
                // headers
            }
            open = true;
            return true;
        } catch (Exception e) {
            close();
            return false;
        }
    }

    private String readLine() throws Exception {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
        }
        return sb.toString();
    }

    private void readLoop() {
        try {
            while (running && open) {
                int b0 = in.read();
                if (b0 < 0) break;
                int b1 = in.read();
                if (b1 < 0) break;
                int opcode = b0 & 0x0f;
                long len = b1 & 0x7f;
                if (len == 126) {
                    len = ((in.read() & 0xff) << 8) | (in.read() & 0xff);
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xff);
                }
                byte[] payload = new byte[(int) len];
                int off = 0;
                while (off < payload.length) {
                    int n = in.read(payload, off, payload.length - off);
                    if (n < 0) return;
                    off += n;
                }
                if (opcode == 0x8) return;
                if (opcode == 0x1) {
                    String s = new String(payload, "UTF-8");
                    if (s.contains("notify") && listener != null) listener.onRing();
                }
            }
        } catch (Exception ignored) {
        }
    }

    public void stop() {
        running = false;
        close();
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private void close() {
        open = false;
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        socket = null;
    }
}
