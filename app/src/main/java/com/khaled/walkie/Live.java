package com.khaled.walkie;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.util.Random;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Live push-to-talk audio over a WebSocket to the Cloudflare Durable Object room.
 * Sender: AudioRecord 16 kHz mono 16-bit, 20 ms frames (640 bytes).
 * Receiver: AudioTrack in streaming mode with a small jitter buffer.
 *
 * Not wired into the UI yet: the call screen still sends recorded clips.
 */
public class Live {

    public interface Listener {
        void onState(String state);
    }

    private static final String HOST = "walkie.systemsn3.workers.dev";
    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_BYTES = 640; // 20 ms of 16-bit mono

    private SSLSocket socket;
    private InputStream in;
    private OutputStream out;
    private volatile boolean open = false;
    private volatile boolean sending = false;
    private volatile boolean playing = false;

    private Thread micThread;
    private Thread playThread;
    private AudioRecord record;
    private AudioTrack track;
    private Listener listener;

    public boolean connect(String room, String who, Listener l) {
        this.listener = l;
        try {
            SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket s = (SSLSocket) f.createSocket();
            s.connect(new InetSocketAddress(HOST, 443), 12000);
            s.setSoTimeout(0);
            socket = s;
            in = s.getInputStream();
            out = s.getOutputStream();

            String key = newKey();
            String req = "GET /live?room=" + room + "&who=" + who + " HTTP/1.1\r\n"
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
                state("failed");
                return false;
            }
            String line;
            while ((line = readLine()) != null && !line.isEmpty()) {
                // skip headers
            }
            open = true;
            state("connected");
            return true;
        } catch (Exception e) {
            close();
            state("failed");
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

    private static String newKey() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
    }

    // ---------------- sending ----------------

    public void startMic() {
        if (!open || sending) return;
        sending = true;
        micThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufSize = Math.max(min, FRAME_BYTES * 4);
                    record = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    record.startRecording();
                    byte[] frame = new byte[FRAME_BYTES];
                    while (sending && open) {
                        int read = 0;
                        while (read < FRAME_BYTES) {
                            int n = record.read(frame, read, FRAME_BYTES - read);
                            if (n <= 0) break;
                            read += n;
                        }
                        if (read == FRAME_BYTES) sendFrame(frame);
                    }
                } catch (Exception e) {
                    // fall through to cleanup
                } finally {
                    try {
                        if (record != null) {
                            record.stop();
                            record.release();
                        }
                    } catch (Exception ignored) {
                    }
                    record = null;
                    sending = false;
                }
            }
        });
        micThread.start();
    }

    public void stopMic() {
        sending = false;
        if (micThread != null) {
            try {
                micThread.join(500);
            } catch (InterruptedException ignored) {
            }
            micThread = null;
        }
    }

    private synchronized void sendFrame(byte[] payload) {
        try {
            out.write(0x82); // FIN + binary
            int len = payload.length;
            if (len < 126) {
                out.write(0x80 | len);
            } else if (len < 65536) {
                out.write(0x80 | 126);
                out.write((len >> 8) & 0xff);
                out.write(len & 0xff);
            } else {
                return;
            }
            byte[] mask = new byte[4];
            new Random().nextBytes(mask);
            out.write(mask);
            byte[] masked = new byte[len];
            for (int i = 0; i < len; i++) masked[i] = (byte) (payload[i] ^ mask[i % 4]);
            out.write(masked);
            out.flush();
        } catch (Exception e) {
            open = false;
        }
    }

    // ---------------- receiving ----------------

    public void startPlay() {
        if (!open || playing) return;
        playing = true;
        playThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    track = new AudioTrack(AudioManager.STREAM_MUSIC, SAMPLE_RATE,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            Math.max(min, FRAME_BYTES * 8), AudioTrack.MODE_STREAM);
                    track.play();
                    while (playing && open) {
                        byte[] payload = readFrame();
                        if (payload == null) break;
                        if (payload.length > 1 && payload[0] == '{') continue; // control message
                        track.write(payload, 0, payload.length);
                    }
                } catch (Exception e) {
                    // fall through
                } finally {
                    try {
                        if (track != null) {
                            track.stop();
                            track.release();
                        }
                    } catch (Exception ignored) {
                    }
                    track = null;
                    playing = false;
                }
            }
        });
        playThread.start();
    }

    public void stopPlay() {
        playing = false;
        if (playThread != null) {
            try {
                playThread.join(500);
            } catch (InterruptedException ignored) {
            }
            playThread = null;
        }
    }

    private byte[] readFrame() {
        try {
            int b0 = in.read();
            if (b0 < 0) return null;
            int b1 = in.read();
            if (b1 < 0) return null;
            int opcode = b0 & 0x0f;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7f;
            if (len == 126) {
                len = ((in.read() & 0xff) << 8) | (in.read() & 0xff);
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xff);
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                readFully(mask);
            }
            byte[] payload = new byte[(int) len];
            readFully(payload);
            if (mask != null) {
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
            }
            if (opcode == 0x8) return null; // close
            if (opcode == 0x9) return new byte[0]; // ping, ignore
            return payload;
        } catch (Exception e) {
            return null;
        }
    }

    private void readFully(byte[] b) throws Exception {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new Exception("eof");
            off += n;
        }
    }

    // ---------------- lifecycle ----------------

    public void close() {
        open = false;
        stopMic();
        stopPlay();
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        socket = null;
    }

    private void state(final String s) {
        if (listener != null) listener.onState(s);
    }
}
