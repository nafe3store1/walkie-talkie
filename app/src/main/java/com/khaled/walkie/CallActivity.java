package com.khaled.walkie;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class CallActivity extends Activity implements SyncService.Listener, Live.Listener {

    public static boolean active = false;
    public static String activePeer = "";

    private String peer;
    private String name;
    private String callId;
    private boolean incoming;
    private boolean answered = false;
    private Prefs prefs;
    private Db db;
    private Live live;
    private boolean liveOk = false;
    private Recorder recorder;      // fallback when live is unavailable
    private boolean clipRecording = false;
    private TextView stateText;
    private TextView timerText;
    private TextView diagText;
    private TextView talkBtn;
    private TextView hint;
    private LinearLayout actionsRow;
    private TextView endBtn;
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
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 20);
        }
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
        if (recorder != null && clipRecording) recorder.cancel();
        if (live != null) live.close();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SyncService.foreground = true;
        SyncService.listener = this;
    }

    @Override
    protected void onPause() {
        super.onPause();
        SyncService.foreground = false;
        if (SyncService.listener == this) SyncService.listener = null;
    }

    @Override
    public void onBackPressed() {
        if (!answered) {
            hangup("rejected");
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("تقفل المكالمة؟")
                .setMessage("لو قفلت، المكالمة هتتسجل وتتحفظ في المحادثة.")
                .setPositiveButton("أيوة اقفل", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        hangup("ended");
                    }
                })
                .setNegativeButton("لا", null)
                .show();
    }

    @Override
    public void onDataChanged(String p) {
    }

    @Override
    public void onIncomingCall(String cid, String from, String nm) {
    }

    // ---------------- ui ----------------

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Ui.HEADER_DARK);
        root.setPadding(Ui.dp(this, 20), Ui.dp(this, 56), Ui.dp(this, 20), Ui.dp(this, 28));

        TextView avatar = Ui.text(this, name.length() > 0 ? name.substring(0, 1) : "?", 40, Ui.HEADER, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Ui.round(Ui.WHITE, this, 48));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96));
        alp.bottomMargin = Ui.dp(this, 16);
        root.addView(avatar, alp);

        root.addView(Ui.text(this, name, 24, Ui.WHITE, true));
        TextView p = Ui.text(this, peer, 14, 0xFFBFD9D2, false);
        p.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        root.addView(p);

        stateText = Ui.text(this, incoming ? "بيتصل بيك" : "جاري الاتصال…", 16, 0xFFCFE8E0, false);
        root.addView(stateText);

        timerText = Ui.text(this, "00:00", 15, 0xFF9FC4BB, false);
        timerText.setPadding(0, Ui.dp(this, 6), 0, 0);
        root.addView(timerText);

        diagText = Ui.text(this, "تشخيص: بيبدأ…", 11, 0xFF7FA79D, false);
        diagText.setPadding(0, Ui.dp(this, 8), 0, 0);
        root.addView(diagText);

        LinearLayout spacer = new LinearLayout(this);
        root.addView(spacer, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        talkBtn = new TextView(this);
        talkBtn.setText("اضغط واتكلم");
        talkBtn.setTextSize(19);
        talkBtn.setTextColor(Ui.WHITE);
        talkBtn.setTypeface(Ui.tfb(this));
        talkBtn.setGravity(Gravity.CENTER);
        talkBtn.setBackground(Ui.round(Ui.ACCENT, CallActivity.this, 70));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.dp(this, 210), Ui.dp(this, 150));
        tlp.bottomMargin = Ui.dp(this, 14);
        root.addView(talkBtn, tlp);

        hint = Ui.text(this, "اضغط واتكلم — وسيب لما تخلص. طول ما أنت ضاغط مش هتسمع الطرف التاني.", 12, 0xFF9FC4BB, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 0, 0, Ui.dp(this, 22));
        root.addView(hint);

        TextView end = Ui.pillButton(this, "إنهاء المكالمة", Ui.RED, Ui.WHITE);
        end.setTextSize(16);
        end.setPadding(Ui.dp(this, 34), Ui.dp(this, 14), Ui.dp(this, 34), Ui.dp(this, 14));
        end.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hangup("ended");
            }
        });
        root.addView(end, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // incoming call: accept / reject, shown until answered
        actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER);
        actionsRow.setPadding(0, Ui.dp(this, 18), 0, 0);

        TextView accept = Ui.pillButton(this, "قبول", Ui.ACCENT, Ui.WHITE);
        accept.setTextSize(17);
        accept.setPadding(Ui.dp(this, 44), Ui.dp(this, 16), Ui.dp(this, 44), Ui.dp(this, 16));
        accept.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                answer();
            }
        });

        TextView reject = Ui.pillButton(this, "رفض", Ui.RED, Ui.WHITE);
        reject.setTextSize(17);
        reject.setPadding(Ui.dp(this, 44), Ui.dp(this, 16), Ui.dp(this, 44), Ui.dp(this, 16));
        reject.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hangup("rejected");
            }
        });

        LinearLayout.LayoutParams alp2 = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp2.rightMargin = Ui.dp(this, 14);
        actionsRow.addView(accept, alp2);
        actionsRow.addView(reject);
        root.addView(actionsRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        talkBtn.setVisibility(View.GONE);
        end.setVisibility(View.GONE);
        this.endBtn = end;

        setContentView(root);

        talkBtn.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!answered) return true;
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    pressTalk();
                } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                    releaseTalk();
                }
                return true;
            }
        });
    }

    private void ringIncoming() {
        if (callId == null) return;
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

    private void answer() {
        answered = true;
        if (actionsRow != null) actionsRow.setVisibility(View.GONE);
        if (talkBtn != null) talkBtn.setVisibility(View.VISIBLE);
        if (endBtn != null) endBtn.setVisibility(View.VISIBLE);
        startedAt = System.currentTimeMillis();
        stateText.setText("بنتصل بالخط الحي…");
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
        startLive();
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
                        if (talkBtn != null) talkBtn.setVisibility(View.VISIBLE);
                        if (endBtn != null) endBtn.setVisibility(View.VISIBLE);
                        stateText.setText("بنتصل بالخط الحي…");
                        startLive();
                        tick();
                    }
                });
            }
        }).start();
    }

    private void startLive() {
        String room = roomId(prefs.phone(), peer);
        live = new Live();
        File dir = new File(getFilesDir(), "audio");
        live.startRecording(dir);
        boolean ok = live.connect(room, canon(prefs.phone()), this);
        liveOk = ok;
        if (!ok) {
            stateText.setText("البث الحي مش متاح دلوقتي — الصوت هيتسجل ويتبعت");
        }
    }

    /** Digits only, so 0100…, +20100… and 0020100… all land in the same room. */
    private static String canon(String phone) {
        if (phone == null) return "";
        String d = phone.replaceAll("[^0-9]", "");
        if (d.startsWith("00")) d = d.substring(2);
        if (d.startsWith("20") && d.length() > 10) return d;
        if (d.startsWith("0")) return "20" + d.substring(1);
        return d;
    }

    private static String roomId(String a, String b) {
        String x = canon(a);
        String y = canon(b);
        String s = x.compareTo(y) < 0 ? x + "|" + y : y + "|" + x;
        return "call" + s;
    }

    private void tick() {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!answered) return;
                long s = (System.currentTimeMillis() - startedAt) / 1000;
                timerText.setText(Ui.two((int) (s / 60)) + ":" + Ui.two((int) (s % 60)));
                updateDiag();
                handler.postDelayed(this, 1000);
            }
        }, 1000);
    }

    // ---------------- talking ----------------

    private int lastSent = 0;
    private int lastRecv = 0;
    private int lastPlayed = 0;

    private void updateDiag() {
        if (diagText == null) return;
        if (live == null) {
            diagText.setText("تشخيص: مفيش اتصال حي (وضع التسجيل)");
            return;
        }
        int sent = live.sentFrames;
        int recv = live.recvFrames;
        int played = live.playedFrames;
        String mic = live.micOpen ? "المايك شغال" : "المايك مقفول";
        diagText.setText("تشخيص: " + mic
                + " · بتبعت " + (sent - lastSent) + "/ث"
                + " · بتوصل " + (recv - lastRecv) + "/ث"
                + " · بيتشغل " + (played - lastPlayed) + "/ث"
                + " · كتم " + live.mutedDrops
                + " · أخطاء " + live.trackErrors);
        lastSent = sent;
        lastRecv = recv;
        lastPlayed = played;
    }

    private void pressTalk() {
        if (liveOk && live != null) {
            talkBtn.setText("بتتكلم… سيب الزرار");
            talkBtn.setBackground(Ui.round(Ui.RED, CallActivity.this, 70));
            stateText.setText("بيتكلم دلوقتي");
            live.press();
        } else {
            recorder = new Recorder();
            if (recorder.start(this)) {
                clipRecording = true;
                talkBtn.setText("بتتكلم… سيب للإرسال");
                talkBtn.setBackground(Ui.round(Ui.RED, CallActivity.this, 70));
            } else {
                Toast.makeText(this, "مش قادرين نفتح المايك", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void releaseTalk() {
        if (liveOk && live != null) {
            live.release();
            talkBtn.setText("اضغط واتكلم");
            talkBtn.setBackground(Ui.round(Ui.ACCENT, CallActivity.this, 70));
            stateText.setText("مستعد — اضغط واتكلم");
        } else if (clipRecording) {
            clipRecording = false;
            int dur = recorder.stop();
            File f = recorder.file();
            talkBtn.setText("اضغط واتكلم");
            talkBtn.setBackground(Ui.round(Ui.ACCENT, CallActivity.this, 70));
            if (f != null && f.exists()) {
                db.insertOutgoing(peer, "voice", "", f.getAbsolutePath(), dur);
                SyncService.start(this);
                SyncService.nudge();
            }
        }
    }

    // ---------------- Live.Listener ----------------

    private void reconnectLive() {
        if (live != null) live.close();
        final String room = roomId(prefs.phone(), peer);
        live = new Live();
        live.startRecording(new File(getFilesDir(), "audio"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = live.connect(room, canon(prefs.phone()), CallActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        liveOk = ok;
                        if (!ok) stateText.setText("الاتصال انقطع — بنحاول تاني…");
                    }
                });
            }
        }).start();
    }

    @Override
    public void onState(final String state) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if ("connected".equals(state)) {
                    stateText.setText("الخط الحي شغال — اضغط واتكلم");
                } else if ("mic-denied".equals(state)) {
                    stateText.setText("لازم تسمح للتطبيق بالمايك من الإعدادات عشان تقدر تتكلم");
                } else if ("failed".equals(state)) {
                    boolean wasOk = liveOk;
                    liveOk = false;
                    stateText.setText("الاتصال انقطع — بنحاول تاني…");
                    if (answered && wasOk) {
                        handler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (answered && !liveOk) reconnectLive();
                            }
                        }, 1500);
                    }
                }
            }
        });
    }

    @Override
    public void onFloor(final boolean granted) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!granted) {
                    talkBtn.setText("اضغط واتكلم");
                    talkBtn.setBackground(Ui.round(Ui.ACCENT, CallActivity.this, 70));
                }
            }
        });
    }

    @Override
    public void onBusy() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                talkBtn.setText("شيل إيدك من على الزر");
                talkBtn.setBackground(Ui.round(Ui.RED, CallActivity.this, 70));
                stateText.setText("حد تاني بيتكلم — شيل إيدك من على الزر");
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        talkBtn.setText("اضغط واتكلم");
                        talkBtn.setBackground(Ui.round(Ui.ACCENT, CallActivity.this, 70));
                    }
                }, 1500);
            }
        });
    }

    @Override
    public void onPeerTalking(final boolean talking) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (talking) {
                    stateText.setText(name + " بيتكلم…");
                } else if (!liveOk) {
                    stateText.setText("البث الحي مش متاح");
                } else {
                    stateText.setText("مستعد — اضغط واتكلم");
                }
            }
        });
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
        if (live != null) {
            live.release();
            live.close();
            int dur = live.finishRecording();
            File rec = live.recording();
            if (dur > 0 && rec != null && rec.exists() && !incoming) {
                db.insertOutgoing(peer, "voice", "", rec.getAbsolutePath(), dur);
                SyncService.start(this);
                SyncService.nudge();
            }
        }
        Player.stopAll();
        finish();
    }
}
