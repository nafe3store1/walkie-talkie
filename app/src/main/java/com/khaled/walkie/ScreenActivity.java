package com.khaled.walkie;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One host for every screen the bundle defines. It knows a fixed set of data sources and the
 * closed action vocabulary; the layout, wording and order all come from the bundle.
 */
public class ScreenActivity extends Activity implements SyncService.Listener, Renderer.Data, Renderer.Act {

    private String screenName;
    private String filter = "open";
    private Prefs prefs;
    private Db db;
    private Renderer.Screen screen;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screenName = getIntent().getStringExtra("screen");
        if (screenName == null) screenName = "requests";
        prefs = new Prefs(this);
        db = new Db(this);
        build();
        syncFromServer();
    }

    private void build() {
        JSONObject spec = UiBundle.spec(this);
        JSONObject screens = spec == null ? null : spec.optJSONObject("screens");
        JSONObject scr = screens == null ? null : screens.optJSONObject(screenName);
        if (scr == null) {
            Toast.makeText(this, "الشاشة مش موجودة في الباندل", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        screen = Renderer.build(this, scr, spec.optJSONObject("theme"), this, this);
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
    public void onDataChanged(String peer) {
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

    // ---------------- data ----------------

    @Override
    public Map<String, String> vars() {
        Map<String, String> v = new HashMap<String, String>();
        int open = db.openRequestCount();
        List<Db.Msg> done = db.requests(1);
        v.put("filter", filter);
        v.put("requests.count", String.valueOf(open));
        v.put("requests.doneCount", String.valueOf(done.size()));
        v.put("emptyText", "open".equals(filter)
                ? "مفيش طلبات شغالة — أي طلب تبعته أو يوصلك هيظهر هنا."
                : "مفيش طلبات منفذة لسه.");
        v.put("name", prefs.name() == null ? "" : prefs.name());
        v.put("phone", prefs.phone() == null ? "" : prefs.phone());
        return v;
    }

    @Override
    public List<Map<String, String>> rows(String source) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        if (source == null || !source.startsWith("requests.")) return out;
        int flag = source.endsWith(".done") ? 1 : 0;
        for (Db.Msg m : db.requests(flag)) {
            Map<String, String> r = new HashMap<String, String>();
            String who = db.contactName(m.peer);
            if (who == null || who.isEmpty()) who = m.peer;
            r.put("id", String.valueOf(m.id));
            r.put("serverId", String.valueOf(m.serverId));
            r.put("who", who);
            r.put("initial", who.length() > 0 ? who.substring(0, 1) : "?");
            r.put("text", m.body == null ? "" : m.body);
            r.put("date", Ui.date(m.created));
            r.put("time", Ui.time(m.created));
            r.put("dir", String.valueOf(m.dir));
            String note = "";
            if (m.done == 1 && m.doneAt > 0) {
                String by = m.doneBy == null || m.doneBy.isEmpty() ? "" : db.contactName(m.doneBy);
                if (by == null || by.isEmpty()) by = m.doneBy == null ? "" : m.doneBy;
                note = "✓ نفّذها " + by + " · " + Ui.date(m.doneAt) + " " + Ui.time(m.doneAt);
            } else if (m.done == 1) {
                note = "✓ اتعلّمت منفذة";
            }
            r.put("note", note);
            // the person the request was sent to is the one who executes it
            r.put("canDone", (m.dir == 0 && m.done == 0) ? "1" : "0");
            r.put("canUndo", m.done == 1 ? "1" : "0");
            out.add(r);
        }
        return out;
    }

    @Override
    public List<Map<String, String>> chips(String source) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        String[][] defs = {{"شغالة", "open"}, {"المنفذة", "done"}};
        for (String[] d : defs) {
            Map<String, String> c = new HashMap<String, String>();
            c.put("label", d[0]);
            c.put("value", d[1]);
            c.put("on", d[1].equals(filter) ? "1" : "0");
            out.add(c);
        }
        return out;
    }

    // ---------------- actions ----------------

    @Override
    public void run(String action, Map<String, String> ctx) {
        if ("go".equals(action)) {
            String target = ctx.get("screen");
            if (target != null && !target.isEmpty() && !target.equals(screenName)) {
                Intent i = new Intent(this, ScreenActivity.class);
                i.putExtra("screen", target);
                startActivity(i);
            }
        } else if ("back".equals(action)) {
            finish();
        } else if ("pickKind".equals(action)) {
            String value = ctx.get("value");
            if (value != null && !value.equals(filter)) {
                filter = value;
                screen.paintChips();
                refresh();
            }
        } else if ("markDone".equals(action)) {
            setDone(ctx, 1);
        } else if ("unmarkDone".equals(action)) {
            setDone(ctx, 0);
        } else if ("openChat".equals(action)) {
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("peer", ctx.get("peer"));
            startActivity(i);
        }
    }

    private void setDone(Map<String, String> ctx, final int done) {
        if (ctx == null) return;
        long id = parse(ctx.get("id"));
        long serverId = parse(ctx.get("serverId"));
        if (id <= 0) return;
        final String me = prefs.phone();
        db.setDoneLocal(id, done, done == 1 ? System.currentTimeMillis() : 0, done == 1 ? me : null);
        filter = done == 1 ? "done" : "open";
        screen.paintChips();
        refresh();
        if (serverId > 0) {
            final long sid = serverId;
            final boolean want = done == 1;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Api.markDone(prefs.token(), sid, want);
                    } catch (Exception ignored) {
                    }
                }
            }).start();
        }
    }

    /** Pulls the shared state of every request, so a mark made on the other phone shows here. */
    private void syncFromServer() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONArray arr = Api.requests(prefs.token());
                    if (arr == null) return;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        long sid = o.optLong("id", 0);
                        if (sid <= 0) continue;
                        db.applyDone(sid, o.optInt("done", 0), o.optLong("doneAt", 0), o.optString("doneBy", ""));
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            refresh();
                        }
                    });
                } catch (Exception ignored) {
                }
            }
        }).start();
    }

    private void refresh() {
        if (screen == null) return;
        screen.refresh();
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s == null ? "0" : s.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
