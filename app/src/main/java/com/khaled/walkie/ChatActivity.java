package com.khaled.walkie;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One conversation: text, requests, notes and voice. Screens come from the bundle. */
public class ChatActivity extends Activity implements SyncService.Listener, Renderer.Data, Renderer.Act {

    private String peer;
    private String peerName;
    private Prefs prefs;
    private Db db;
    private Renderer.Screen screen;
    private String kind = "text";
    private Recorder recorder;
    private boolean recording = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        peer = getIntent().getStringExtra("peer");
        prefs = new Prefs(this);
        db = new Db(this);
        peerName = db.contactName(peer);
        if (peerName == null) peerName = peer;
        build();
        paint();
    }

    private void build() {
        JSONObject spec = UiBundle.spec(this);
        JSONObject screens = spec == null ? null : spec.optJSONObject("screens");
        JSONObject chat = screens == null ? null : screens.optJSONObject("chat");
        if (chat == null) {
            Toast.makeText(this, "ملف الواجهة مش موجود", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        screen = Renderer.build(this, chat, spec.optJSONObject("theme"), this, this);
        setContentView(screen.root);
        screen.refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SyncService.foreground = true;
        SyncService.listener = this;
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        SyncService.foreground = false;
        if (SyncService.listener == this) SyncService.listener = null;
    }

    @Override
    public void onBackPressed() {
        Intent home = new Intent(this, HomeActivity.class);
        home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(home);
        finish();
    }

    @Override
    public void onDataChanged(final String changedPeer) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        });
    }

    @Override
    public void onIncomingCall(String callId, String from, String name) {
    }

    // ---------------- data for the renderer ----------------

    @Override
    public Map<String, String> vars() {
        Map<String, String> v = new HashMap<String, String>();
        v.put("peer", peer == null ? "" : peer);
        v.put("peerName", peerName == null ? "" : peerName);
        v.put("kind", kind);
        v.put("micLabel", recording ? "■ إيقاف" : "●");
        v.put("micStyle", recording ? "red" : "");
        v.put("hint", hintFor(kind));
        return v;
    }

    private String hintFor(String k) {
        if (recording) return "جاري التسجيل… دوس إيقاف لما تخلص";
        if ("request".equals(k)) return "اكتب طلبك…";
        if ("note".equals(k)) return "اكتب ملاحظتك…";
        return "اكتب رسالتك…";
    }

    @Override
    public List<Map<String, String>> rows(String source) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        if (!"messages".equals(source)) return out;
        List<Db.Msg> msgs = db.thread(peer);
        for (Db.Msg m : msgs) {
            Map<String, String> r = new HashMap<String, String>();
            r.put("mine", m.dir == 1 ? "1" : "0");
            String tag = "";
            if ("request".equals(m.kind)) tag = "• طلب";
            else if ("note".equals(m.kind)) tag = "• ملاحظة";
            r.put("tag", tag);
            if (m.audio != null && !m.audio.isEmpty()) {
                r.put("voice", "▶  صوت " + Ui.dur(m.dur));
                r.put("audio", m.audio);
                r.put("text", "");
            } else {
                r.put("voice", "");
                r.put("text", m.body == null ? "" : m.body);
            }
            String status = "";
            if (m.dir == 1) {
                if (m.state == Db.STATE_PENDING) status = "في الطابور — هيتبعت أول ما النت يرجع";
                else if (m.state == Db.STATE_SENT) status = "اتبعت · وصل؟";
                else if (m.state == Db.STATE_ACKED) status = "وصل ✓";
            }
            r.put("meta", Ui.clock(m.created) + (status.isEmpty() ? "" : " · " + status));
            out.add(r);
        }
        return out;
    }

    @Override
    public List<Map<String, String>> chips(String source) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        String[] labels = {"نص", "طلب", "ملاحظة"};
        String[] values = {"text", "request", "note"};
        for (int i = 0; i < labels.length; i++) {
            Map<String, String> c = new HashMap<String, String>();
            c.put("label", labels[i]);
            c.put("value", values[i]);
            c.put("on", values[i].equals(kind) ? "1" : "0");
            out.add(c);
        }
        return out;
    }

    // ---------------- actions from the renderer ----------------

    @Override
    public void run(String action, Map<String, String> ctx) {
        if ("sendText".equals(action)) {
            sendText(ctx.get("input"));
        } else if ("startCall".equals(action)) {
            startCall();
        } else if ("pickKind".equals(action)) {
            kind = ctx.get("value");
            paint();
        } else if ("toggleRecord".equals(action) || "startVoice".equals(action) || "stopVoice".equals(action)) {
            toggleRecording();
        } else if ("playVoice".equals(action)) {
            String path = ctx.get("audio");
            if (path != null && !path.isEmpty()) Player.play(new File(path), null);
        }
    }

    // ---------------- screen state ----------------

    private void refresh() {
        if (screen == null) return;
        screen.refresh();
    }

    private void paint() {
        if (screen == null) return;
        screen.paintChips();
        if (screen.input != null) screen.input.setHint(hintFor(kind));
        if (screen.side != null) {
            screen.side.setText(recording ? "■ إيقاف" : "●");
            screen.side.setBackground(Ui.round(recording ? Ui.RED : Ui.HEADER, this, 18));
        }
        refresh();
    }

    private void sendText(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return;
        db.insertOutgoing(peer, kind, text, "", 0);
        if (screen != null && screen.input != null) screen.input.setText("");
        SyncService.nudge();
        refresh();
        SyncService.start(this);
    }

    private void startCall() {
        Intent i = new Intent(this, CallActivity.class);
        i.putExtra("peer", peer);
        i.putExtra("incoming", false);
        startActivity(i);
    }

    private void toggleRecording() {
        if (!recording) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 21);
                Toast.makeText(this, "اسمح للتطبيق بالمايك عشان تسجل", Toast.LENGTH_LONG).show();
                return;
            }
            recorder = new Recorder();
            if (!recorder.start(this)) {
                Toast.makeText(this, "مش قادرين نفتح المايك — اسمح للتطبيق بالتسجيل", Toast.LENGTH_LONG).show();
                return;
            }
            recording = true;
            paint();
        } else {
            recording = false;
            int dur = recorder.stop();
            File f = recorder.file();
            paint();
            if (f != null && f.exists()) {
                db.insertOutgoing(peer, "voice", "", f.getAbsolutePath(), dur);
                SyncService.nudge();
                refresh();
                SyncService.start(this);
            }
        }
    }
}
