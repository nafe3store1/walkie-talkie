package com.khaled.walkie;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A live call: ring, accept, hold to talk, recorded into the conversation. */
public class CallActivity extends Activity implements SyncService.Listener, Live.Listener,
        Renderer.Data, Renderer.Act {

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
    private Renderer.Screen screen;
    private long startedAt = 0;
    private final Handler handler = new Handler();

    // every piece of on-screen state lives here; the bundle decides where it shows
    private String state = "";
    private String timer = "00:00";
    private String diag = "تشخيص: بيبدأ…";
    private String talkLabel = "اضغط واتكلم";
    private String talkStyle = "accent";
    private String showTalk = "0";
    private String showEnd = "0";
    private String showActions = "0";
    private String showTimer = "1";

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
        state = incoming ? "بيتصل بيك" : "جاري الاتصال…";
        showActions = incoming ? "1" : "0";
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
        JSONObject spec = UiBundle.spec(this);
        JSONObject screens = spec == null ? null : spec.optJSONObject("screens");
        JSONObject call = screens == null ? null : screens.optJSONObject("call");
        if (call == null) {
            Toast.makeText(this, "ملف الواجهة مش موجود", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        screen = Renderer.build(this, call, spec.optJSONObject("theme"), this, this);
        setContentView(screen.root);
    }

    private void paint() {
        if (screen != null) screen.update();
    }

    @Override
    public Map<String, String> vars() {
        Map<String, String> v = new HashMap<String, String>();
        v.put("name", name == null ? "" : name);
        v.put("peer", peer == null ? "" : peer);
        v.put("initial", name != null && name.length() > 0 ? name.substring(0, 1) : "?");
        v.put("state", state);
        v.put("timer", timer);
        v.put("diag", diag);
        v.put("talkLabel", talkLabel);
        v.put("talkStyle", talkStyle);
        v.put("showTalk", showTalk);
        v.put("showEnd", showEnd);
        v.put("showActions", showActions);
        v.put("showTimer", showTimer);
        v.put("hint", "اضغط واتكلم — وسيب لما تخلص. طول ما أنت ضاغط مش هتسمع الطرف التاني.");
        return v;
    }

    @Override
    public List<Map<String, String>> rows(String source) {
        return new ArrayList<Map<String, String>>();
    }

    @Override
    public List<Map<String, String>> chips(String source) {
        return new ArrayList<Map<String, String>>();
    }

    @Override
    public void run(String action, Map<String, String> ctx) {
        if ("acceptCall".equals(action)) {
            answer();
        } else if ("rejectCall".equals(action)) {
            hangup("rejected");
        } else if ("hangup".equals(action)) {
            hangup("ended");
        } else if ("talkDown".equals(action)) {
            if (answered) pressTalk();
        } else if ("talkUp".equals(action)) {
            if (answered) releaseTalk();
        }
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
        showActions = "0";
        showTalk = "1";
        showEnd = "1";
        startedAt = System.currentTimeMillis();
        state = "بنتصل بالخط الحي…";
        paint();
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
        state = "جاري الاتصال…";
        paint();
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
                        showTalk = "1";
                        showEnd = "1";
                        state = "بنتصل بالخط الحي…";
                        paint();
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
            state = "البث الحي مش متاح دلوقتي — الصوت هيتسجل ويتبعت";
            paint();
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
                timer = Ui.two((int) (s / 60)) + ":" + Ui.two((int) (s % 60));
                updateDiag();
                paint();
                handler.postDelayed(this, 1000);
            }
        }, 1000);
    }

    // ---------------- talking ----------------

    private int lastSent = 0;
    private int lastRecv = 0;
    private int lastPlayed = 0;

    private void updateDiag() {
        if (live == null) {
            diag = "تشخيص: مفيش اتصال حي (وضع التسجيل)";
            return;
        }
        int sent = live.sentFrames;
        int recv = live.recvFrames;
        int played = live.playedFrames;
        String mic = live.micOpen ? "المايك شغال" : "المايك مقفول";
        diag = "تشخيص: " + mic
                + " · بتبعت " + (sent - lastSent) + "/ث"
                + " · بتوصل " + (recv - lastRecv) + "/ث"
                + " · بيتشغل " + (played - lastPlayed) + "/ث"
                + " · كتم " + live.mutedDrops
                + " · أخطاء " + live.trackErrors;
        lastSent = sent;
        lastRecv = recv;
        lastPlayed = played;
    }

    private void pressTalk() {
        if (liveOk && live != null) {
            talkLabel = "بتتكلم… سيب الزرار";
            talkStyle = "red";
            state = "بيتكلم دلوقتي";
            paint();
            live.press();
        } else {
            recorder = new Recorder();
            if (recorder.start(this)) {
                clipRecording = true;
                talkLabel = "بتتكلم… سيب للإرسال";
                talkStyle = "red";
                paint();
            } else {
                Toast.makeText(this, "مش قادرين نفتح المايك", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void releaseTalk() {
        if (liveOk && live != null) {
            live.release();
            talkLabel = "اضغط واتكلم";
            talkStyle = "accent";
            state = "مستعد — اضغط واتكلم";
            paint();
        } else if (clipRecording) {
            clipRecording = false;
            int dur = recorder.stop();
            File f = recorder.file();
            talkLabel = "اضغط واتكلم";
            talkStyle = "accent";
            paint();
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
                        if (!ok) {
                            state = "الاتصال انقطع — بنحاول تاني…";
                            paint();
                        }
                    }
                });
            }
        }).start();
    }

    @Override
    public void onState(final String st) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if ("connected".equals(st)) {
                    state = "الخط الحي شغال — اضغط واتكلم";
                    paint();
                } else if ("mic-denied".equals(st)) {
                    state = "لازم تسمح للتطبيق بالمايك من الإعدادات عشان تقدر تتكلم";
                    paint();
                } else if ("failed".equals(st)) {
                    boolean wasOk = liveOk;
                    liveOk = false;
                    state = "الاتصال انقطع — بنحاول تاني…";
                    paint();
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
                    talkLabel = "اضغط واتكلم";
                    talkStyle = "accent";
                    paint();
                }
            }
        });
    }

    @Override
    public void onBusy() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                talkLabel = "شيل إيدك من على الزر";
                talkStyle = "red";
                state = "حد تاني بيتكلم — شيل إيدك من على الزر";
                paint();
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        talkLabel = "اضغط واتكلم";
                        talkStyle = "accent";
                        paint();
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
                    state = name + " بيتكلم…";
                } else if (!liveOk) {
                    state = "البث الحي مش متاح";
                } else {
                    state = "مستعد — اضغط واتكلم";
                }
                paint();
            }
        });
    }

    private void hangup(final String why) {
        if (callId != null) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Api.callAnswer(prefs.token(), callId, why);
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
