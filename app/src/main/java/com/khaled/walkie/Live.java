package com.khaled.walkie;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.util.Random;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Live push-to-talk over a WebSocket to the Cloudflare room.
 *
 * Half duplex like a real walkie-talkie: the room grants the "floor" to one
 * side at a time. While I hold the floor I transmit and the other side is muted;
 * when I let go the floor is free and I can hear the other side.
 * The whole call is written to a local WAV so it stays in the conversation.
 */
public class Live {

    public interface Listener {
        void onState(String state);      // connecting | connected | failed | closed
        void onFloor(boolean granted);   // I got the floor / lost it
        void onBusy();                   // someone else is talking
        void onPeerTalking(boolean talking);
    }

    private static final String HOST = "walkie.systemsn3.workers.dev";
    private static final int SAMPLE_RATE = 16000;
    private static final int REC_RATE = 8000;
    private static final int FRAME_BYTES = 640; // 20 ms, 16-bit mono

    private SSLSocket socket;
    private InputStream in;
    private OutputStream out;
    private volatile boolean open = false;
    private volatile boolean sending = false;
    private volatile boolean playing = false;
    private volatile boolean muted = true;
    private volatile boolean pressing = false;
    private volatile boolean haveFloor = false;
    public volatile int sentFrames = 0;
    public volatile int recvFrames = 0;
    public volatile int playedFrames = 0;
    public volatile int mutedDrops = 0;
    public volatile int trackErrors = 0;
    public volatile boolean micOpen = false;

    private String who = "";
    private Thread micThread;
    private Thread playThread;
    private AudioRecord record;
    private AudioTrack track;
    private Listener listener;

    private File wav;
    private RandomAccessFile wavFile;
    private long wavBytes = 0;

    public File recording() {
        return wav;
    }

    public boolean connect(String room, String who, Listener l) {
        this.listener = l;
        this.who = who;
        try {
            SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket s = (SSLSocket) f.createSocket();
            s.connect(new InetSocketAddress(HOST, 443), 12000);
            s.setSoTimeout(0);
            socket = s;
            in = s.getInputStream();
            out = s.getOutputStream();

            String key = newKey();
            String req = "GET /live?room=" + java.net.URLEncoder.encode(room, "UTF-8") + "&who=" + java.net.URLEncoder.encode(who, "UTF-8") + " HTTP/1.1\r\n"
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
                // headers
            }
            open = true;
            state("connected");
            startPlay();
            startKeepAlive();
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

    // ---------------- floor control ----------------

    public void press() {
        if (!open) return;
        pressing = true;
        // open the microphone right away so it is warm by the time the floor is granted
        startMic();
        sendText("{\"t\":\"floor\",\"who\":\"" + who + "\"}");
    }

    public void release() {
        pressing = false;
        if (haveFloor) {
            haveFloor = false;
            stopMic();
            sendText("{\"t\":\"release\",\"who\":\"" + who + "\"}");
            muted = false;
        }
        if (listener != null) listener.onFloor(false);
    }

    private synchronized void sendText(String s) {
        try {
            byte[] payload = s.getBytes("UTF-8");
            out.write(0x81);
            if (payload.length < 126) {
                out.write(0x80 | payload.length);
            } else {
                out.write(0x80 | 126);
                out.write((payload.length >> 8) & 0xff);
                out.write(payload.length & 0xff);
            }
            byte[] mask = new byte[4];
            new Random().nextBytes(mask);
            out.write(mask);
            for (int i = 0; i < payload.length; i++) out.write(payload[i] ^ mask[i % 4]);
            out.flush();
        } catch (Exception e) {
            open = false;
        }
    }

    // ---------------- sending ----------------

    private void startMic() {
        if (!open || sending) return;
        sending = true;
        muted = true; // half duplex: I don't hear while I talk
        micThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufSize = Math.max(min, FRAME_BYTES * 4);
                    record = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    record.startRecording();
                    micOpen = true;
                    byte[] frame = new byte[FRAME_BYTES];
                    while (sending && open) {
                        int read = 0;
                        while (read < FRAME_BYTES) {
                            int n = record.read(frame, read, FRAME_BYTES - read);
                            if (n <= 0) break;
                            read += n;
                        }
                        if (read == FRAME_BYTES) {
                            sendBinary(frame);
                            appendWav(frame);
                            sentFrames++;
                        }
                    }
                } catch (Exception e) {
                    state("mic-denied");
                } finally {
                    try {
                        if (record != null) {
                            record.stop();
                            record.release();
                        }
                    } catch (Exception ignored) {
                    }
                    record = null;
                    micOpen = false;
                    sending = false;
                }
            }
        });
        micThread.start();
    }

    private void stopMic() {
        sending = false;
        if (micThread != null) {
            try {
                micThread.join(400);
            } catch (InterruptedException ignored) {
            }
            micThread = null;
        }
    }

    private synchronized void sendBinary(byte[] payload) {
        try {
            out.write(0x82);
            int len = payload.length;
            out.write(0x80 | 126);
            out.write((len >> 8) & 0xff);
            out.write(len & 0xff);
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

    private Thread keepAlive;

    private void startKeepAlive() {
        keepAlive = new Thread(new Runnable() {
            @Override
            public void run() {
                while (open) {
                    try {
                        Thread.sleep(20000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (open) sendText("{\"t\":\"ping\",\"who\":\"" + who + "\"}");
                }
            }
        });
        keepAlive.setDaemon(true);
        keepAlive.start();
    }

    private void startPlay() {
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
                    track.setStereoVolume(1f, 1f);
                    track.play();
                    while (playing && open) {
                        byte[] payload = readFrame();
                        if (payload == null) break;
                        if (payload.length == 0) continue;
                        recvFrames++;
                        if (payload.length > 1 && payload[0] == '{') {
                            handleControl(new String(payload, "UTF-8"));
                            continue;
                        }
                        if (!muted) {
                            if (recvFrames - playedFrames > 25) {
                                try {
                                    track.pause();
                                    track.flush();
                                    track.play();
                                    playedFrames = recvFrames - 2;
                                } catch (Exception ignored) {
                                }
                            }
                            int wrote = track.write(payload, 0, payload.length);
                            if (wrote <= 0) trackErrors++;
                            else playedFrames++;
                            appendWav(payload);
                        } else {
                            mutedDrops++;
                        }
                    }
                } catch (Exception e) {
                    // cleanup below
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

    private void handleControl(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            String t = o.optString("t");
            if ("granted".equals(t)) {
                haveFloor = true;
                if (!pressing) {
                    // pressed and released before the answer arrived
                    haveFloor = false;
                    sendText("{\"t\":\"release\",\"who\":\"" + who + "\"}");
                    return;
                }
                if (listener != null) listener.onFloor(true);
                startMic();
            } else if ("busy".equals(t)) {
                haveFloor = false;
                pressing = false;
                stopMic();
                muted = false; // not my turn: I should hear the other side
                if (listener != null) listener.onBusy();
            } else if ("peer-talking".equals(t)) {
                muted = false;
                if (listener != null) listener.onPeerTalking(true);
            } else if ("floor-free".equals(t)) {
                muted = false;
                if (listener != null) listener.onPeerTalking(false);
            }
        } catch (Exception ignored) {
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
            if (opcode == 0x8) return null;
            if (opcode == 0x9) return new byte[0];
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

    // ---------------- call recording (WAV) ----------------

    public void startRecording(File dir) {
        try {
            if (!dir.exists()) dir.mkdirs();
            wav = new File(dir, "call-" + System.currentTimeMillis() + ".wav");
            wavFile = new RandomAccessFile(wav, "rw");
            wavFile.setLength(0);
            wavFile.write(new byte[44]);
            wavBytes = 0;
        } catch (Exception e) {
            wavFile = null;
        }
    }

    private synchronized void appendWav(byte[] pcm) {
        if (wavFile == null) return;
        try {
            // 16 kHz in, 8 kHz stored: average each pair of samples, halves the file
            byte[] half = new byte[pcm.length / 2];
            for (int i = 0, j = 0; i + 3 < pcm.length; i += 4, j += 2) {
                int a = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
                int b = (short) ((pcm[i + 2] & 0xff) | (pcm[i + 3] << 8));
                int m = (a + b) / 2;
                half[j] = (byte) (m & 0xff);
                half[j + 1] = (byte) ((m >> 8) & 0xff);
            }
            wavFile.seek(44 + wavBytes);
            wavFile.write(half);
            wavBytes += half.length;
        } catch (Exception ignored) {
        }
    }

    /** Closes the WAV and returns its length in seconds (0 if nothing was recorded). */
    public int finishRecording() {
        if (wavFile == null) return 0;
        try {
            long dataLen = wavBytes;
            wavFile.seek(0);
            byte[] header = wavHeader((int) dataLen);
            wavFile.write(header);
            wavFile.close();
        } catch (Exception ignored) {
        }
        wavFile = null;
        int seconds = (int) Math.ceil(wavBytes / (double) (REC_RATE * 2));
        if (seconds < 1) {
            if (wav != null && wav.exists()) wav.delete();
            wav = null;
            return 0;
        }
        return seconds;
    }

    private static byte[] wavHeader(int dataLen) {
        byte[] h = new byte[44];
        int fileLen = dataLen + 36;
        int byteRate = REC_RATE * 2;
        h[0] = 'R'; h[1] = 'I'; h[2] = 'F'; h[3] = 'F';
        putInt(h, 4, fileLen);
        h[8] = 'W'; h[9] = 'A'; h[10] = 'V'; h[11] = 'E';
        h[12] = 'f'; h[13] = 'm'; h[14] = 't'; h[15] = ' ';
        putInt(h, 16, 16);
        h[20] = 1; h[21] = 0;          // PCM
        h[22] = 1; h[23] = 0;          // mono
        putInt(h, 24, REC_RATE);
        putInt(h, 28, byteRate);
        h[32] = 2; h[33] = 0;          // block align
        h[34] = 16; h[35] = 0;         // bits
        h[36] = 'd'; h[37] = 'a'; h[38] = 't'; h[39] = 'a';
        putInt(h, 40, dataLen);
        return h;
    }

    private static void putInt(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }

    // ---------------- lifecycle ----------------

    public void close() {
        open = false;
        pressing = false;
        haveFloor = false;
        stopMic();
        playing = false;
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
