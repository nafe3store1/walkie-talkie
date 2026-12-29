package com.khaled.walkie;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class SyncService extends Service {

    public static final String CH_SERVICE = "walkie_service";
    public static final String CH_MSG = "walkie_msg";
    public static final String CH_CALL = "walkie_call";
    private static final int NOTIF_SERVICE = 1001;

    public interface Listener {
        void onDataChanged(String peer);
        void onIncomingCall(String callId, String from, String name);
    }

    public static Listener listener;
    private static volatile boolean nudge = false;
    public static volatile boolean foreground = false;

    /** Call right after queueing a message so the loop stops waiting. */
    public static void nudge() {
        nudge = true;
    }
    public static SyncService instance;

    private volatile boolean running = false;
    private Thread worker;
    private Prefs prefs;
    private Db db;
    private Bell bell;
    private volatile boolean bellUp = false;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new Prefs(this);
        db = new Db(this);
        createChannels();
        startForeground(NOTIF_SERVICE, serviceNotification());
        running = true;
        startBell();
        watchNetwork();
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        });
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public static void start(Context c) {
        Intent i = new Intent(c, SyncService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    // ---------------- notifications ----------------

    private void createChannels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel svc = new NotificationChannel(CH_SERVICE, "التطبيق شغال في الخلفية", NotificationManager.IMPORTANCE_MIN);
        svc.setDescription("الإشعار الصغير ده لازم يفضل موجود عشان أندرويد يسمح باستقبال الصوت والتطبيق مقفول.");
        svc.setShowBadge(false);
        nm.createNotificationChannel(svc);

        NotificationChannel msg = new NotificationChannel(CH_MSG, "رسايل وأصوات جديدة", NotificationManager.IMPORTANCE_HIGH);
        msg.setDescription("تنبيه لما يوصل صوت أو رسالة من حد في دفتر أرقامك.");
        nm.createNotificationChannel(msg);

        NotificationChannel call = new NotificationChannel(CH_CALL, "مكالمات واردة", NotificationManager.IMPORTANCE_HIGH);
        call.setDescription("شاشة المكالمة الواردة واسم اللي بيتصل.");
        call.setBypassDnd(true);
        nm.createNotificationChannel(call);
    }

    private Notification serviceNotification() {
        Intent open = new Intent(this, HomeActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_SERVICE)
                : new Notification.Builder(this);
        b.setContentTitle("ووكي توكي شغال")
                .setContentText("مستعد لاستقبال الأصوات — الإشعار ده لازم يفضل موجود")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void notifyMessage(String title, String text, String peer) {
        Intent open = new Intent(this, ChatActivity.class);
        open.putExtra("peer", peer);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, (int) (System.currentTimeMillis() % 100000), open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_MSG)
                : new Notification.Builder(this);
        b.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setAutoCancel(true)
                .setContentIntent(pi);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
    }

    private void notifyCall(String callId, String from, String name) {
        Intent open = new Intent(this, CallActivity.class);
        open.putExtra("callId", callId);
        open.putExtra("peer", from);
        open.putExtra("name", name);
        open.putExtra("incoming", true);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent full = PendingIntent.getActivity(this, 9001, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_CALL)
                : new Notification.Builder(this);
        b.setContentTitle("مكالمة من " + name)
                .setContentText(from + " بيتصل بيك — اضغط للرد")
                .setSmallIcon(android.R.drawable.ic_menu_call)
                .setPriority(Notification.PRIORITY_MAX)
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setContentIntent(full)
                .setFullScreenIntent(full, true);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(7001, b.build());

        try {
            startActivity(open);
        } catch (Exception ignored) {
        }
    }

    // ---------------- main loop ----------------

    /** Wi-Fi <-> mobile data changes kill the sockets; reopen and catch up at once. */
    private void watchNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            cm.registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(android.net.Network network) {
                    if (bell != null) bell.restart();
                    nudge();
                }

                @Override
                public void onLost(android.net.Network network) {
                    if (bell != null) bell.restart();
                    nudge();
                }
            });
        } catch (Exception ignored) {
        }
    }

    /** Doorbell socket: the server pings us the moment a message arrives. */
    private void startBell() {
        if (prefs == null || !prefs.registered()) return;
        if (bell != null) return;
        bell = new Bell();
        bell.start("u" + prefs.phone(), prefs.phone(), new Bell.Listener() {
            @Override
            public void onRing() {
                nudge();
            }

            @Override
            public void onState(boolean connected) {
                bellUp = connected;
                if (connected) nudge();
            }
        });
    }

    private void loop() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "walkie:sync");
        lock.setReferenceCounted(false);
        while (running) {
            boolean did = false;
            try {
                if (!prefs.registered()) {
                    sleep(5000);
                    continue;
                }
                startBell();
                lock.acquire(30000);
                did = drainOutbox();
                did = checkAcked() || did;
                did = pollInbox() || did;
                did = pollCalls() || did;
            } catch (Exception ignored) {
            } finally {
                if (lock.isHeld()) lock.release();
            }
            sleep(did ? 250 : (bellUp ? 5000 : (foreground ? 900 : 2500)));
        }
    }

    /** Sleeps in small steps so a nudge or a foreground switch is felt at once. */
    private void sleep(long ms) {
        long waited = 0;
        nudge = false;
        while (waited < ms && running) {
            if (nudge) return;
            try {
                Thread.sleep(100);
            } catch (InterruptedException ignored) {
                return;
            }
            waited += 100;
        }
    }

    private boolean drainOutbox() {
        List<Db.Msg> pending = db.pending();
        boolean any = false;
        for (Db.Msg m : pending) {
            try {
                String audioId = null;
                if (m.audio != null && !m.audio.isEmpty()) {
                    File f = new File(m.audio);
                    if (!f.exists()) {
                        db.markSent(m.id, -1);
                        continue;
                    }
                    audioId = "a" + m.id + "-" + Math.abs(f.getName().hashCode());
                    Api.uploadAudio(prefs.token(), audioId, f);
                }
                JSONObject r = Api.send(prefs.token(), m.peer, m.kind, m.body, audioId, m.dur);
                long serverId = r.optLong("id", 0);
                db.markSent(m.id, serverId);
                any = true;
            } catch (Exception e) {
                // stays pending, retried next cycle
            }
        }
        if (any && listener != null) listener.onDataChanged(null);
        return any;
    }

    private boolean checkAcked() {
        List<Long> ids = db.sentUnacked();
        if (ids.isEmpty()) return false;
        try {
            JSONObject r = Api.state(prefs.token(), ids);
            JSONArray arr = r.optJSONArray("states");
            boolean any = false;
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject s = arr.getJSONObject(i);
                    if (s.optInt("acked", 0) == 1) {
                        db.markAcked(s.optLong("id"));
                        any = true;
                    }
                }
            }
            if (any && listener != null) listener.onDataChanged(null);
            return any;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean pollInbox() {
        try {
            JSONObject r = Api.inbox(prefs.token(), prefs.lastInbox());
            JSONArray arr = r.optJSONArray("messages");
            if (arr == null || arr.length() == 0) {
                long lastId = r.optLong("lastId", prefs.lastInbox());
                if (lastId > prefs.lastInbox()) prefs.setLastInbox(lastId);
                return false;
            }
            List<Long> ackIds = new ArrayList<>();
            String firstPeer = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                long id = o.optLong("id");
                String sender = o.optString("sender");
                String senderName = o.optString("senderName");
                String kind = o.optString("kind", "text");
                String text = o.optString("text", "");
                String audioId = o.optString("audioId", "");
                int dur = o.optInt("dur", 0);
                long created = o.optLong("created", System.currentTimeMillis());

                String localAudio = "";
                int audioChunks = o.optInt("audioChunks", 0);
                if (audioId != null && !audioId.isEmpty() && !"null".equals(audioId)) {
                    File dir = new File(getFilesDir(), "audio");
                    if (!dir.exists()) dir.mkdirs();
                    File dest = new File(dir, "in-" + id + ".m4a");
                    try {
                        if (audioChunks > 0) Api.downloadAudioKnown(prefs.token(), audioId, audioChunks, dest);
                        else Api.downloadAudio(prefs.token(), audioId, dest);
                        localAudio = dest.getAbsolutePath();
                    } catch (Exception e) {
                        localAudio = "";
                    }
                }

                long rowId = db.insertIncoming(id, sender, kind, text, localAudio, dur, created,
                        o.optInt("done", 0), o.optLong("doneAt", 0), o.optString("doneBy", ""));
                ackIds.add(id);
                if (rowId > 0) {
                    if (firstPeer == null) firstPeer = sender;
                    String shownName = db.contactName(sender);
                    if (shownName == null) shownName = senderName;
                    if (!localAudio.isEmpty()) {
                        notifyMessage("صوت من " + shownName, "مدة " + Ui.dur(dur) + " · اتشغّل تلقائيًا", sender);
                        playIfPossible(new File(localAudio));
                    } else {
                        notifyMessage("رسالة من " + shownName, text, sender);
                    }
                }
            }
            if (!ackIds.isEmpty()) {
                try {
                    Api.ack(prefs.token(), ackIds);
                } catch (Exception ignored) {
                }
            }
            long lastId = r.optLong("lastId", prefs.lastInbox());
            if (lastId > prefs.lastInbox()) prefs.setLastInbox(lastId);
            if (listener != null && firstPeer != null) listener.onDataChanged(firstPeer);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void playIfPossible(File f) {
        if (f == null || !f.exists()) return;
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        } catch (Exception ignored) {
        }
        Player.play(f, null);
    }

    private boolean pollCalls() {
        try {
            JSONObject r = Api.callPoll(prefs.token(), prefs.lastCall());
            JSONArray arr = r.optJSONArray("calls");
            if (arr == null || arr.length() == 0) return false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                long created = o.optLong("created");
                if (created > prefs.lastCall()) prefs.setLastCall(created);
                if (!"ringing".equals(o.optString("state"))) continue;
                String callId = o.optString("id");
                String from = o.optString("sender");
                String name = o.optString("senderName");
                String known = db.contactName(from);
                if (known != null) name = known;
                if (CallActivity.active && from.equals(CallActivity.activePeer)) continue;
                notifyCall(callId, from, name);
                if (listener != null) listener.onIncomingCall(callId, from, name);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
