package com.khaled.walkie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The contact list. Everything on screen comes from the interface bundle. */
public class HomeActivity extends Activity implements SyncService.Listener, Renderer.Data, Renderer.Act {

    private Prefs prefs;
    private Db db;
    private Renderer.Screen screen;
    private String latestVersion = "";
    private boolean latestNewer = false;
    private boolean latestDownloaded = false;
    private String bundleLine = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        db = new Db(this);
        if (!prefs.registered()) {
            startActivity(new Intent(this, OnboardActivity.class));
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 10);
        }
        build();
        SyncService.start(this);
        Updater.cleanOld(this);
        refresh();
        syncContacts();
        checkUpdate();
        checkBundle();
    }

    private void build() {
        JSONObject spec = UiBundle.spec(this);
        JSONObject screens = spec == null ? null : spec.optJSONObject("screens");
        JSONObject home = screens == null ? null : screens.optJSONObject("home");
        if (home == null) {
            Toast.makeText(this, "ملف الواجهة مش موجود", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        screen = Renderer.build(this, home, spec.optJSONObject("theme"), this, this);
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

    // ---------------- data for the renderer ----------------

    @Override
    public Map<String, String> vars() {
        Map<String, String> v = new HashMap<String, String>();
        v.put("name", prefs.name() == null ? "" : prefs.name());
        v.put("phone", prefs.phone() == null ? "" : prefs.phone());
        v.put("version", Updater.currentVersion());
        v.put("update.available", latestNewer ? "1" : "0");
        v.put("update.version", latestVersion);
        v.put("updateLine", latestVersion.isEmpty() ? "" : (" · المتاح " + latestVersion));
        v.put("bundle", bundleLine);
        return v;
    }

    @Override
    public List<Map<String, String>> rows(String source) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        if (!"contacts".equals(source)) return out;
        List<String[]> contacts = db.contacts();
        for (String[] c : contacts) {
            String phone = c[0];
            String name = c[1] == null || c[1].isEmpty() ? phone : c[1];
            Map<String, String> r = new HashMap<String, String>();
            r.put("phone", phone);
            r.put("name", name);
            r.put("initial", name.substring(0, 1));
            Db.Msg last = db.lastMessage(phone);
            String preview = "";
            if (last != null) {
                preview = last.dir == 1 ? "أنت: " : "";
                preview += "voice".equals(last.kind) ? "● صوت " + Ui.dur(last.dur) : last.body;
            }
            r.put("preview", preview);
            out.add(r);
        }
        return out;
    }

    @Override
    public List<Map<String, String>> chips(String source) {
        return new ArrayList<Map<String, String>>();
    }

    // ---------------- actions from the renderer ----------------

    @Override
    public void run(String action, Map<String, String> ctx) {
        if ("openChat".equals(action)) {
            openChat(ctx.get("phone"));
        } else if ("startCall".equals(action)) {
            startCall(ctx.get("phone"));
        } else if ("addContact".equals(action)) {
            showAddDialog();
        } else if ("installUpdate".equals(action)) {
            doUpdate();
        } else if ("shareApp".equals(action)) {
            shareApp();
        } else if ("dismiss".equals(action)) {
            // menu closed itself
        }
    }

    // ---------------- update + bundle ----------------

    private void checkUpdate() {
        Updater.check(this, new Updater.Callback() {
            @Override
            public void onChecked(String latest, boolean newer, boolean downloaded) {
                latestVersion = latest;
                latestNewer = newer;
                latestDownloaded = downloaded;
                refresh();
            }

            @Override
            public void onFailed(String why) {
            }
        });
    }

    private void checkBundle() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final UiBundle.Status st = UiBundle.check(HomeActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        bundleLine = st.message;
                        if (st.updated) {
                            build();
                            refresh();
                        }
                    }
                });
            }
        }).start();
    }

    private void doUpdate() {
        if (!latestNewer) {
            Toast.makeText(this, "أنت على أحدث نسخة (" + Updater.currentVersion() + ")", Toast.LENGTH_SHORT).show();
            return;
        }
        java.io.File have = Updater.cachedFile(this, latestVersion);
        if (have != null) {
            Updater.installFile(this, have);
            return;
        }
        Toast.makeText(this, "بننزّل نسخة " + latestVersion + "…", Toast.LENGTH_SHORT).show();
        Updater.downloadAndInstall(this, new Updater.Callback() {
            @Override
            public void onChecked(String latest, boolean newer, boolean downloaded) {
                latestDownloaded = true;
                Toast.makeText(HomeActivity.this, "النسخة اتنزلت — كمّل التثبيت من شاشة أندرويد", Toast.LENGTH_LONG).show();
            }

            @Override
            public void onFailed(String why) {
                Toast.makeText(HomeActivity.this, "التنزيل فشل — جرّب تاني", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void shareApp() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "تطبيق ووكي توكي");
        send.putExtra(Intent.EXTRA_TEXT, "تطبيق ووكي توكي — نزّله من هنا:\nhttps://github.com/nafe3store1/walkie-talkie/releases/latest");
        startActivity(Intent.createChooser(send, "شارك التطبيق"));
    }

    // ---------------- screen refresh ----------------

    private void refresh() {
        if (screen == null) return;
        screen.refresh();
        if (screen.bar != null) {
            screen.setBar("نسخة جديدة {{update.version}} متاحة — اضغط للتحديث (عندك {{version}})", latestNewer);
        }
    }

    private void openChat(String phone) {
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("peer", phone);
        startActivity(i);
    }

    private void startCall(String phone) {
        Intent i = new Intent(this, CallActivity.class);
        i.putExtra("peer", phone);
        i.putExtra("incoming", false);
        startActivity(i);
    }

    private void showAddDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 8));

        final EditText nameField = new EditText(this);
        nameField.setHint("الاسم");
        nameField.setTextSize(16);
        nameField.setSingleLine(true);
        nameField.setTypeface(Ui.tf(this));
        box.addView(nameField);

        final EditText phoneField = new EditText(this);
        phoneField.setHint("الرقم مثال 01000000000");
        phoneField.setTextSize(16);
        phoneField.setSingleLine(true);
        phoneField.setTypeface(Ui.tf(this));
        phoneField.setInputType(InputType.TYPE_CLASS_PHONE);
        box.addView(phoneField);

        new AlertDialog.Builder(this)
                .setTitle("إضافة رقم")
                .setView(box)
                .setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final String name = nameField.getText().toString().trim();
                        String phone = phoneField.getText().toString().trim();
                        if (phone.replaceAll("[^0-9]", "").length() < 8) {
                            Toast.makeText(HomeActivity.this, "رقم غير صحيح", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!phone.startsWith("+")) {
                            if (phone.startsWith("00")) phone = "+" + phone.substring(2);
                            else if (phone.startsWith("0")) phone = "+20" + phone.substring(1);
                            else phone = "+" + phone;
                        }
                        final String finalPhone = phone;
                        final String finalName = name.isEmpty() ? phone : name;
                        db.addContact(finalPhone, finalName);
                        refresh();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Api.addContact(prefs.token(), finalPhone, finalName);
                                } catch (Exception ignored) {
                                }
                            }
                        }).start();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void syncContacts() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONArray arr = Api.contacts(prefs.token());
                    if (arr == null) return;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        String phone = o.optString("phone");
                        String name = o.optString("name");
                        if (db.contactName(phone) == null) db.addContact(phone, name);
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
}
