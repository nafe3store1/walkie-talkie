package com.khaled.walkie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

public class HomeActivity extends Activity implements SyncService.Listener {

    private LinearLayout list;
    private Prefs prefs;
    private Db db;
    private TextView subtitle;
    private TextView updateBar;
    private String latestVersion = "";
    private boolean latestNewer = false;
    private boolean latestDownloaded = false;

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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout header = Ui.header(this, "دفتر الأرقام", prefs.name() + " · " + prefs.phone());
        TextView menu = Ui.pillButton(this, "☰", 0x33FFFFFF, Ui.WHITE);
        menu.setTextSize(16);
        menu.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu();
            }
        });
        header.addView(menu);

        TextView share = Ui.pillButton(this, "مشاركة", 0x33FFFFFF, Ui.WHITE);
        share.setTextSize(13);
        share.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shlp.rightMargin = Ui.dp(this, 8);
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareApp();
            }
        });
        header.addView(share, shlp);
        root.addView(header, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        updateBar = Ui.text(this, "", 13, 0xFF4A3B00, true);
        updateBar.setBackgroundColor(0xFFFFE58A);
        updateBar.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        updateBar.setVisibility(View.GONE);
        updateBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doUpdate();
            }
        });
        root.addView(updateBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 90));
        scroll.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, slp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 14));
        bottom.setBackgroundColor(Ui.BG);
        TextView add = Ui.pillButton(this, "＋  إضافة رقم", Ui.ACCENT, Ui.WHITE);
        add.setTextSize(16);
        add.setPadding(0, Ui.dp(this, 15), 0, Ui.dp(this, 15));
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddDialog();
            }
        });
        bottom.addView(add, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(bottom, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        SyncService.start(this);
        Updater.cleanOld(this);
        refresh();
        syncContacts();
        checkUpdate();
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
        // home screen: leave normally. The foreground service keeps receiving.
        super.onBackPressed();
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

    private void checkUpdate() {
        Updater.check(this, new Updater.Callback() {
            @Override
            public void onChecked(String latest, boolean newer, boolean downloaded) {
                latestVersion = latest;
                latestNewer = newer;
                latestDownloaded = downloaded;
                if (newer) {
                    updateBar.setVisibility(View.VISIBLE);
                    updateBar.setText("نسخة جديدة " + latest + " متاحة — اضغط للتحديث (عندك " + Updater.currentVersion() + ")");
                } else {
                    updateBar.setVisibility(View.GONE);
                }
            }

            @Override
            public void onFailed(String why) {
            }
        });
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
        updateBar.setText("بننزّل نسخة " + latestVersion + "…");
        Updater.downloadAndInstall(this, new Updater.Callback() {
            @Override
            public void onChecked(String latest, boolean newer, boolean downloaded) {
                latestDownloaded = true;
                updateBar.setText("النسخة اتنزلت — كمّل التثبيت من شاشة أندرويد");
            }

            @Override
            public void onFailed(String why) {
                updateBar.setText("التنزيل فشل — اضغط للتحديث تاني");
            }
        });
    }

    private void showMenu() {
        String versionLine = "عندك النسخة " + Updater.currentVersion()
                + (latestVersion.isEmpty() ? "" : (" · المتاح " + latestVersion));
        final String[] items = new String[]{
                "تحديث التطبيق — " + versionLine,
                "مشاركة التطبيق",
                "إغلاق"
        };
        new AlertDialog.Builder(this)
                .setTitle("ووكي توكي")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) doUpdate();
                        else if (which == 1) shareApp();
                    }
                })
                .show();
    }

    private void shareApp() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "تطبيق ووكي توكي");
        send.putExtra(Intent.EXTRA_TEXT, "تطبيق ووكي توكي — نزّله من هنا:\nhttps://github.com/nafe3store1/walkie-talkie/releases/latest");
        startActivity(Intent.createChooser(send, "شارك التطبيق"));
    }

    private void refresh() {
        if (list == null) return;
        list.removeAllViews();
        List<String[]> contacts = db.contacts();
        if (contacts.isEmpty()) {
            TextView empty = Ui.text(this, "لسه مفيش أرقام.\nاضغط «إضافة رقم» وحط رقم اللي عايز تكلمه.", 15, Ui.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(this, 50), 0, 0);
            list.addView(empty);
            return;
        }
        for (final String[] c : contacts) {
            list.addView(row(c[0], c[1]));
        }
    }

    private View row(final String phone, String name) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.round(Ui.WHITE, this, 16));
        card.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 10);
        card.setLayoutParams(lp);
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openChat(phone);
            }
        });

        TextView avatar = Ui.text(this, name != null && name.length() > 0 ? name.substring(0, 1) : "?", 18, Ui.WHITE, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(Ui.round(Ui.HEADER, this, 24));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
        alp.rightMargin = Ui.dp(this, 12);
        card.addView(avatar, alp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView n = Ui.text(this, name, 16, Ui.TEXT, true);
        TextView p = Ui.text(this, phone, 13, Ui.MUTED, false);
        p.setPadding(0, Ui.dp(this, 2), 0, 0);
        Db.Msg last = db.lastMessage(phone);
        if (last != null) {
            String preview = last.dir == 1 ? "أنت: " : "";
            preview += "voice".equals(last.kind) ? "● صوت " + Ui.dur(last.dur) : last.body;
            TextView lp2 = Ui.text(this, preview, 12, Ui.MUTED, false);
            lp2.setSingleLine(true);
            lp2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lp2.setPadding(0, Ui.dp(this, 2), 0, 0);
            col.addView(n);
            col.addView(p);
            col.addView(lp2);
        } else {
            col.addView(n);
            col.addView(p);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        card.addView(col, clp);

        TextView call = Ui.pillButton(this, "اتصل", Ui.ACCENT, Ui.WHITE);
        call.setTextSize(14);
        call.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startCall(phone);
            }
        });
        card.addView(call);

        return card;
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
        nameField.setTypeface(Ui.tf(HomeActivity.this));
        box.addView(nameField);

        final EditText phoneField = new EditText(this);
        phoneField.setHint("الرقم مثال 01000000000");
        phoneField.setTextSize(16);
        phoneField.setSingleLine(true);
        phoneField.setTypeface(Ui.tf(HomeActivity.this));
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
