package com.khaled.walkie;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class Db extends SQLiteOpenHelper {

    public static final int STATE_PENDING = 0;
    public static final int STATE_SENT = 1;
    public static final int STATE_ACKED = 2;
    public static final int STATE_RECEIVED = 3;

    public static class Msg {
        public long id;
        public long serverId;
        public String peer;
        public int dir;       // 1 = outgoing, 0 = incoming
        public String kind;   // voice, text, request, note
        public String body;
        public String audio;  // local file path
        public int dur;       // seconds
        public long created;
        public int state;
        public int done;        // requests: 1 once the person who received it marks it done
        public long doneAt;
        public String doneBy;
    }

    public Db(Context c) {
        super(c, "walkie.db", null, 2);
    }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE contacts(phone TEXT PRIMARY KEY, name TEXT, created INTEGER)");
        d.execSQL("CREATE TABLE msgs(id INTEGER PRIMARY KEY AUTOINCREMENT, server_id INTEGER, peer TEXT,"
                + " dir INTEGER, kind TEXT, body TEXT, audio TEXT, dur INTEGER, created INTEGER, state INTEGER,"
                + " done INTEGER DEFAULT 0, done_at INTEGER DEFAULT 0, done_by TEXT)");
        d.execSQL("CREATE INDEX IF NOT EXISTS idx_msgs_peer ON msgs(peer, id)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int a, int b) {
        // additive only: existing messages are never touched or dropped
        if (a < 2) {
            d.execSQL("ALTER TABLE msgs ADD COLUMN done INTEGER DEFAULT 0");
            d.execSQL("ALTER TABLE msgs ADD COLUMN done_at INTEGER DEFAULT 0");
            d.execSQL("ALTER TABLE msgs ADD COLUMN done_by TEXT");
        }
    }

    // ---------------- contacts ----------------

    public void addContact(String phone, String name) {
        ContentValues v = new ContentValues();
        v.put("phone", phone);
        v.put("name", name);
        v.put("created", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("contacts", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<String[]> contacts() {
        List<String[]> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT phone, name FROM contacts ORDER BY created ASC", null);
        while (c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1)});
        c.close();
        return out;
    }

    public String contactName(String phone) {
        Cursor c = getReadableDatabase().rawQuery("SELECT name FROM contacts WHERE phone = ?", new String[]{phone});
        String n = null;
        if (c.moveToFirst()) n = c.getString(0);
        c.close();
        return n;
    }

    // ---------------- messages ----------------

    public long insertOutgoing(String peer, String kind, String body, String audio, int dur) {
        ContentValues v = new ContentValues();
        v.put("server_id", 0);
        v.put("peer", peer);
        v.put("dir", 1);
        v.put("kind", kind);
        v.put("body", body);
        v.put("audio", audio);
        v.put("dur", dur);
        v.put("created", System.currentTimeMillis());
        v.put("state", STATE_PENDING);
        return getWritableDatabase().insert("msgs", null, v);
    }

    public long insertIncoming(long serverId, String peer, String kind, String body, String audio, int dur,
                              long created, int done, long doneAt, String doneBy) {
        if (exists(serverId)) return -1;
        ContentValues v = new ContentValues();
        v.put("server_id", serverId);
        v.put("peer", peer);
        v.put("dir", 0);
        v.put("kind", kind);
        v.put("body", body);
        v.put("audio", audio);
        v.put("dur", dur);
        v.put("created", created);
        v.put("state", STATE_RECEIVED);
        v.put("done", done);
        v.put("done_at", doneAt);
        v.put("done_by", doneBy);
        return getWritableDatabase().insert("msgs", null, v);
    }

    public boolean exists(long serverId) {
        Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM msgs WHERE server_id = ? AND server_id > 0", new String[]{String.valueOf(serverId)});
        boolean ok = c.moveToFirst();
        c.close();
        return ok;
    }

    public List<Msg> pending() {
        List<Msg> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id, peer, kind, body, audio, dur, created FROM msgs WHERE dir = 1 AND state = 0 ORDER BY id ASC LIMIT 20", null);
        while (c.moveToNext()) {
            Msg m = new Msg();
            m.id = c.getLong(0);
            m.peer = c.getString(1);
            m.kind = c.getString(2);
            m.body = c.getString(3);
            m.audio = c.getString(4);
            m.dur = c.getInt(5);
            m.created = c.getLong(6);
            m.dir = 1;
            m.state = STATE_PENDING;
            out.add(m);
        }
        c.close();
        return out;
    }

    public List<Long> sentUnacked() {
        List<Long> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT server_id FROM msgs WHERE dir = 1 AND state = 1 AND server_id > 0 ORDER BY id ASC LIMIT 50", null);
        while (c.moveToNext()) out.add(c.getLong(0));
        c.close();
        return out;
    }

    public void markSent(long id, long serverId) {
        ContentValues v = new ContentValues();
        v.put("server_id", serverId);
        v.put("state", STATE_SENT);
        getWritableDatabase().update("msgs", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void markAcked(long serverId) {
        ContentValues v = new ContentValues();
        v.put("state", STATE_ACKED);
        getWritableDatabase().update("msgs", v, "server_id = ? AND dir = 1", new String[]{String.valueOf(serverId)});
    }

    public List<Msg> thread(String peer) {
        List<Msg> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id, server_id, peer, dir, kind, body, audio, dur, created, state, done, done_at, done_by FROM msgs WHERE peer = ? ORDER BY id ASC LIMIT 500", new String[]{peer});
        while (c.moveToNext()) {
            Msg m = new Msg();
            m.id = c.getLong(0);
            m.serverId = c.getLong(1);
            m.peer = c.getString(2);
            m.dir = c.getInt(3);
            m.kind = c.getString(4);
            m.body = c.getString(5);
            m.audio = c.getString(6);
            m.dur = c.getInt(7);
            m.created = c.getLong(8);
            m.state = c.getInt(9);
            m.done = c.getInt(10);
            m.doneAt = c.getLong(11);
            m.doneBy = c.getString(12);
            out.add(m);
        }
        c.close();
        return out;
    }

    public Msg lastMessage(String peer) {
        Cursor c = getReadableDatabase().rawQuery("SELECT id, server_id, peer, dir, kind, body, audio, dur, created, state, done, done_at, done_by FROM msgs WHERE peer = ? ORDER BY id DESC LIMIT 1", new String[]{peer});
        Msg m = null;
        if (c.moveToFirst()) {
            m = new Msg();
            m.id = c.getLong(0);
            m.serverId = c.getLong(1);
            m.peer = c.getString(2);
            m.dir = c.getInt(3);
            m.kind = c.getString(4);
            m.body = c.getString(5);
            m.audio = c.getString(6);
            m.dur = c.getInt(7);
            m.created = c.getLong(8);
            m.state = c.getInt(9);
            m.done = c.getInt(10);
            m.doneAt = c.getLong(11);
            m.doneBy = c.getString(12);
        }
        c.close();
        return m;
    }

    // ---------------- requests ----------------

    /** Every request in every conversation, newest first. done = 1 for the finished list. */
    public List<Msg> requests(int doneFlag) {
        List<Msg> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, server_id, peer, dir, kind, body, audio, dur, created, state, done, done_at, done_by"
                        + " FROM msgs WHERE kind = 'request' AND IFNULL(done,0) = ? ORDER BY id DESC LIMIT 500",
                new String[]{String.valueOf(doneFlag)});
        while (c.moveToNext()) {
            Msg m = new Msg();
            m.id = c.getLong(0);
            m.serverId = c.getLong(1);
            m.peer = c.getString(2);
            m.dir = c.getInt(3);
            m.kind = c.getString(4);
            m.body = c.getString(5);
            m.audio = c.getString(6);
            m.dur = c.getInt(7);
            m.created = c.getLong(8);
            m.state = c.getInt(9);
            m.done = c.getInt(10);
            m.doneAt = c.getLong(11);
            m.doneBy = c.getString(12);
            out.add(m);
        }
        c.close();
        return out;
    }

    public int openRequestCount() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM msgs WHERE kind = 'request' AND IFNULL(done,0) = 0", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    /** Applies a done state that came from the server, so both phones agree. */
    public void applyDone(long serverId, int done, long doneAt, String doneBy) {
        ContentValues v = new ContentValues();
        v.put("done", done);
        v.put("done_at", doneAt);
        v.put("done_by", doneBy);
        getWritableDatabase().update("msgs", v, "server_id = ?", new String[]{String.valueOf(serverId)});
    }

    public void setDoneLocal(long id, int done, long doneAt, String doneBy) {
        ContentValues v = new ContentValues();
        v.put("done", done);
        v.put("done_at", doneAt);
        v.put("done_by", doneBy);
        getWritableDatabase().update("msgs", v, "id = ?", new String[]{String.valueOf(id)});
    }
}
