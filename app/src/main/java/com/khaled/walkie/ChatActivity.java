package com.khaled.walkie;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

public class ChatActivity extends Activity implements SyncService.Listener {

    private String peer;
    private String peerName;
    private Prefs prefs;
    private Db db;
    private LinearLayout list;
    private ScrollView scroll;
    private EditText input;
    private TextView mic;
    private TextView kindText;
    private String kind = "text";
    private Recorder recorder;
    private boolean recording = false;
    private TextView[] chips;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        peer = getIntent().getStringExtra("peer");
        prefs = new Prefs(this);
        db = new Db(this);
        peerName = db.contactName(peer);
        if (peerName == null) peerName = peer;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = Ui.header(this, peerName, peer);
        TextView callBtn = Ui.pillButton(this, "اتصل", Ui.ACCENT, Ui.WHITE);
        callBtn.setTextSize(13);
        callBtn.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        callBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(ChatActivity.this, CallActivity.class);
                i.putExtra("peer", peer);
                i.putExtra("incoming", false);
                startActivity(i);
            }
        });
        header.addView(callBtn);
        root.addView(header, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // kind chips
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), 0);
        chips = new TextView[3];
        String[] labels = {"نص", "طلب", "ملاحظة"};
        String[] values = {"text", "request", "note"};
        for (int i = 0; i < 3; i++) {
            final String val = values[i];
            final TextView chip = Ui.pillButton(this, labels[i], Ui.WHITE, Ui.MUTED);
            chip.setTextSize(13);
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = Ui.dp(this, 8);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    kind = val;
                    paintChips();
                }
            });
            chipsRow.addView(chip, clp);
            chips[i] = chip;
        }
        root.addView(chipsRow);

        // input row
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 12));

        input = new EditText(this);
        input.setHint("اكتب رسالتك…");
        input.setTextSize(15);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.MUTED);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setTypeface(Ui.tf(this));
        input.setBackground(Ui.round(Ui.WHITE, this, 20));
        input.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ilp.rightMargin = Ui.dp(this, 8);
        inputRow.addView(input, ilp);

        TextView send = Ui.pillButton(this, "إرسال", Ui.ACCENT, Ui.WHITE);
        send.setTextSize(14);
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendText();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.rightMargin = Ui.dp(this, 8);
        inputRow.addView(send, slp);

        mic = Ui.pillButton(this, "●", Ui.HEADER, Ui.WHITE);
        mic.setTextSize(18);
        mic.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        mic.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleRecording();
            }
        });
        inputRow.addView(mic);

        root.addView(inputRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        paintChips();
        refresh();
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
        // never leave the user stranded: the contact list is always the way back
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

    private void paintChips() {
        String[] values = {"text", "request", "note"};
        for (int i = 0; i < chips.length; i++) {
            boolean on = values[i].equals(kind);
            chips[i].setBackground(Ui.round(on ? Ui.HEADER : Ui.WHITE, this, 18));
            chips[i].setTextColor(on ? Ui.WHITE : Ui.MUTED);
        }
        input.setHint("text".equals(kind) ? "اكتب رسالتك…" : ("request".equals(kind) ? "اكتب طلبك…" : "اكتب ملاحظتك…"));
    }

    private void sendText() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        db.insertOutgoing(peer, kind, text, "", 0);
        input.setText("");
        SyncService.nudge();
        refresh();
        SyncService.start(this);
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
            mic.setText("■ إيقاف");
            mic.setBackground(Ui.round(Ui.RED, this, 18));
            input.setHint("جاري التسجيل… دوس إيقاف لما تخلص");
        } else {
            recording = false;
            int dur = recorder.stop();
            File f = recorder.file();
            mic.setText("●");
            mic.setBackground(Ui.round(Ui.HEADER, this, 18));
            paintChips();
            if (f != null && f.exists()) {
                db.insertOutgoing(peer, "voice", "", f.getAbsolutePath(), dur);
                SyncService.nudge();
                refresh();
                SyncService.start(this);
            }
        }
    }

    private void refresh() {
        if (list == null) return;
        list.removeAllViews();
        List<Db.Msg> msgs = db.thread(peer);
        if (msgs.isEmpty()) {
            TextView empty = Ui.text(this, "ابدأ الكلام — دوس ● وسجّل أول صوت.", 14, Ui.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(this, 40), 0, 0);
            list.addView(empty);
            return;
        }
        for (Db.Msg m : msgs) list.addView(bubble(m));
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private View bubble(final Db.Msg m) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(m.dir == 1 ? Gravity.RIGHT : Gravity.LEFT);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wlp.bottomMargin = Ui.dp(this, 6);
        wrap.setLayoutParams(wlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(Ui.round(m.dir == 1 ? Ui.BUBBLE_MINE : Ui.WHITE, this, 14));
        col.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = Ui.dp(this, 40);
        col.setLayoutParams(clp);

        if (!"text".equals(m.kind)) {
            String tag = "request".equals(m.kind) ? "طلب" : ("note".equals(m.kind) ? "ملاحظة" : "");
            if (!tag.isEmpty()) {
                TextView t = Ui.text(this, "• " + tag, 11, Ui.HEADER, true);
                col.addView(t);
            }
        }

        if (m.audio != null && !m.audio.isEmpty()) {
            TextView play = Ui.text(this, "▶  صوت " + Ui.dur(m.dur), 15, Ui.TEXT, true);
            play.setPadding(0, Ui.dp(this, 2), 0, 0);
            play.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Player.play(new File(m.audio), null);
                }
            });
            col.addView(play);
        } else {
            TextView t = Ui.text(this, m.body, 15, Ui.TEXT, false);
            col.addView(t);
        }

        String status = "";
        if (m.dir == 1) {
            if (m.state == Db.STATE_PENDING) status = "في الطابور — هيتبعت أول ما النت يرجع";
            else if (m.state == Db.STATE_SENT) status = "اتبعت · وصل؟";
            else if (m.state == Db.STATE_ACKED) status = "وصل ✓";
        }
        TextView meta = Ui.text(this, Ui.clock(m.created) + (status.isEmpty() ? "" : " · " + status), 10, Ui.MUTED, false);
        meta.setPadding(0, Ui.dp(this, 4), 0, 0);
        col.addView(meta);

        wrap.addView(col);
        return wrap;
    }
}
