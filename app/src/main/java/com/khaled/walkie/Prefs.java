package com.khaled.walkie;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getSharedPreferences("walkie", Context.MODE_PRIVATE);
    }

    public String phone() { return sp.getString("phone", ""); }
    public String name() { return sp.getString("name", ""); }
    public String token() { return sp.getString("token", ""); }

    public boolean registered() {
        return !token().isEmpty() && !phone().isEmpty();
    }

    public void save(String phone, String name, String token) {
        sp.edit().putString("phone", phone).putString("name", name).putString("token", token).apply();
    }

    public long lastInbox() { return sp.getLong("lastInbox", 0); }
    public void setLastInbox(long v) { sp.edit().putLong("lastInbox", v).apply(); }

    public long lastCall() { return sp.getLong("lastCall", 0); }
    public void setLastCall(long v) { sp.edit().putLong("lastCall", v).apply(); }

    public void logout() { sp.edit().clear().apply(); }
}
