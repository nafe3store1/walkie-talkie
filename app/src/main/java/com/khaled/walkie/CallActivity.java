package com.khaled.walkie;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class CallActivity extends Activity implements SyncService.Listener {

    public static boolean active = false;
    public static String activePeer = "";

    private String peer;
    private String name;
    private String callId;
    private boolean incoming;
    private boolean answered = false;
    private Prefs prefs;
    private Db db;
    private Recorder recorder;
    private boolean recording = false;
    private TextView stateText;
    private TextView timerText;
    private TextView talkBtn;
    private long startedAt = 0;
    private final Handler handler = new Handler();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        peer = getIntent().getStringExtra("peer");
        name = getIntent().getStringExtra("name");
        callId = getIntent().getStringExtra("callId");
        incoming = getIntent().getBooleanExtra("incoming", false);
        prefs = new Prefs(this);
        db = new Db(this);
        if (name == null) name = db.contactName(peer);
        if (name == null) name = peer;
        active = true;
        activePeer = peer == null ? "" : peer;
        build();
        if (incoming) {
            ringIncoming();
        } else {
            startOutgoing();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        active = false;
        activePeer = "";
        handler.removeCallbacksAndMessages(null);
        if (recorder != null && recording) recorder.cancel();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SyncService.listener = this;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (SyncService.listener == this) SyncService.listener = null;
    }

    @Override
    public void onDataChanged(String p) {
    }

    @Override
    public void onIncomingCall(String cid, String from, String nm) {
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Ui.HEADER_DARK);
        root.setPadding(Ui.dp(this, 20), Ui.dp(this, 60), Ui.dp(this, 20), Ui.dp(this, 30));

        TextView avatar = Ui.text(this, name.length() > 0 ? name.substring(0, 1) : "?", 40, Ui.HEADER, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Ui.round(Ui.WHITE, this, 48));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96));
        alp.bottomMargin = Ui.dp(this, 18);
        root.addView(avatar, alp);

        TextView n = Ui.text(this, name, 24, Ui.WHITE, true);
        root.addView(n);

        TextView p = Ui.text(this, peer, 14, 0xFFBFD9D2, false);
        p.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        root.addView(p);

        stateText = Ui.text(this, incoming ? "بيتصل بيك" : "جاري الاتصال…", 16, 0xFFCFE8E0, false);
        root.addView(stateText);

        timerText = Ui.text(this, "00:00", 15, 0xFF9FC4BB, false);
        timerText.setPadding(0, Ui.dp(this, 6), 0, 0);
        root.addView(timerText);

        LinearLayout spacer = new LinearLayout(this);
        root.addView(spacer, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        talkBtn = new TextView(this);
        talkBtn.setText("اضغط واتكلم");
        talkBtn.setTextSize(19);
        talkBtn.setTextColor(Ui.WHITE);
        talkBtn.setTypeface(Ui.tfb(this));
        talkBtn.setGravity(Gravity.CENTER);
        talkBtn.setBackground(Ui.round(Ui.ACCENT, this, 70));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 140));
        tlp.bottomMargin = Ui.dp(this, 16);
        root.addView(talkBtn, tlp);

        TextView hint = Ui.text(this, "دوس، اتكلم، وسيب — الصوت يوصل ويتشغل عند الطرف التاني تلقائي", 12, 0xFF9FC4BB, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 0, 0, Ui.dp(this, 24));
        root.addView(hint);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);

        final TextView accept = Ui.pillButton(this, "قبول", Ui.ACCENT, Ui.WHITE);
        accept.setTextSize(17);
        accept.setPadding(Ui.dp(this, 40), Ui.dp(this, 16), Ui.dp(this, 40), Ui.dp(this, 16));
        accept.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                answer();
            }
        });

        final TextView reject = Ui.pillButton(this, "رفض", Ui.RED, Ui.WHITE);
        reject.setTextSize(17);
        reject.setPadding(Ui.dp(this, 40), Ui.dp(this, 16), Ui.dp(this, 40), Ui.dp(this, 16));
        reject.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hangup("rejected");
            }
        });

        LinearLayout.LayoutParams alp2 = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp2.rightMargin = Ui.dp(this, 14);
        actions.addView(accept, alp2);
        actions.addView(reject);

        root.addView(actions, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        talkBtn.setVisibility(incoming ? View.GONE : View.VISIBLE);
        accept.setVisibility(incoming ? View.VISIBLE : View.GONE);
        setContentView(root);

        talkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleTalk();
            }
        });
    }

    private void ringIncoming() {
        if (callId != null) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Api.callAnswer(prefs.token(), callId, "ringing-seen");
                    } catch (Exception ignored) {
                    }
                }
            }).start();
        }
    }

    private void answer() {
        answered = true;
        startedAt = System.currentTimeMillis();
        stateText.setText("المكالمة مفتوحة");
        TextView accept = null;
        // hide accept/reject row by rebuilding simple state
        LinearLayout root = (LinearLayout) talkBtn.getParent();
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c instanceof LinearLayout && c != talkBtn) {
                LinearLayout row = (LinearLayout) c;
                if (row.getChildCount() == 2) {
                    for (int j = 0; j < row.getChildCount(); j++) row.getChildAt(j).setVisibility(View.GONE);
                }
            }
        }
        talkBtn.setVisibility(View.VISIBLE);
        TextView end = Ui.pillButton(this, "إنهاء المكالمة", Ui.RED, Ui.WHITE);
        end.setTextSize(16);
        end.setPadding(Ui.dp(this, 30), Ui.dp(this, 14), Ui.dp(this, 30), Ui.dp(this, 14));
        end.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hangup("ended");
            }
        });
        ((LinearLayout) talkBtn.getParent()).addView(end, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (callId != null) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Api.callAnswer(prefs.token(), callId, "answered");
                    } catch (Exception ignored) {
                    }
                }
            }).start();
        }
        tick();
    }

    private void startOutgoing() {
        stateText.setText("جاري الاتصال…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    org.json.JSONObject r = Api.ring(prefs.token(), peer);
                    callId = r.optString("callId");
                } catch (Exception ignored) {
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        answered = true;
                        startedAt = System.currentTimeMillis();
                        stateText.setText("المكالمة مفتوحة — دوس واتكلم");
                        talkBtn.setVisibility(View.VISIBLE);
                        TextView end = Ui.pillButton(CallActivity.this, "إنهاء المكالمة", Ui.RED, Ui.WHITE);
                        end.setTextSize(16);
                        end.setPadding(Ui.dp(CallActivity.this, 30), Ui.dp(CallActivity.this, 14), Ui.dp(CallActivity.this, 30), Ui.dp(CallActivity.this, 14));
                        end.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                hangup("ended");
                            }
                        });
                        ((LinearLayout) talkBtn.getParent()).addView(end, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                        tick();
                    }
                });
            }
        }).start();
    }

    private void tick() {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!answered) return;
                long s = (System.currentTimeMillis() - startedAt) / 1000;
                timerText.setText(Ui.two((int) (s / 60)) + ":" + Ui.two((int) (s % 60)));
                handler.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void toggleTalk() {
        if (!recording) {
            recorder = new Recorder();
            if (!recorder.start(this)) {
                Toast.makeText(this, "مش قادرين نفتح المايك", Toast.LENGTH_SHORT).show();
                return;
            }
            recording = true;
            talkBtn.setText("بتتكلم… دوس للإرسال");
            talkBtn.setBackground(Ui.round(Ui.RED, this, 70));
        } else {
            recording = false;
            int dur = recorder.stop();
            File f = recorder.file();
            talkBtn.setText("اضغط واتكلم");
            talkBtn.setBackground(Ui.round(Ui.ACCENT, this, 70));
            if (f != null && f.exists()) {
                db.insertOutgoing(peer, "voice", "", f.getAbsolutePath(), dur);
                SyncService.start(this);
            }
        }
    }

    private void hangup(final String state) {
        if (callId != null) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Api.callAnswer(prefs.token(), callId, state);
                    } catch (Exception ignored) {
                    }
                }
            }).start();
        }
        Player.stopAll();
        finish();
    }
}
