package com.khaled.walkie;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

public class OnboardActivity extends Activity {

    private EditText nameField;
    private EditText phoneField;
    private TextView button;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Prefs prefs = new Prefs(this);
        if (prefs.registered()) {
            SyncService.start(this);
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root);

        LinearLayout header = Ui.header(this, "ووكي توكي", "جهاز لا سلكي بينك وبين اللي تحبه");
        header.setPadding(Ui.dp(this, 20), Ui.dp(this, 22), Ui.dp(this, 20), Ui.dp(this, 22));
        root.addView(header, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 18));
        root.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView t1 = Ui.text(this, "اكتب اسمك ورقمك", 20, Ui.TEXT, true);
        body.addView(t1);

        TextView t2 = Ui.text(this, "الرقم هو حسابك — مفيش كود ومفيش تسجيل معقد. اكتبه وادخل.", 14, Ui.MUTED, false);
        t2.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 18));
        body.addView(t2);

        nameField = new EditText(this);
        nameField.setHint("اسمك");
        nameField.setTextSize(17);
        nameField.setSingleLine(true);
        nameField.setTypeface(Ui.tf(this));
        nameField.setTextColor(Ui.TEXT);
        nameField.setHintTextColor(Ui.MUTED);
        nameField.setBackground(Ui.round(Ui.WHITE, this, 14));
        nameField.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.bottomMargin = Ui.dp(this, 12);
        body.addView(nameField, flp);

        phoneField = new EditText(this);
        phoneField.setHint("رقم الموبايل مثال 01000000000");
        phoneField.setTextSize(17);
        phoneField.setSingleLine(true);
        phoneField.setTypeface(Ui.tf(this));
        phoneField.setInputType(InputType.TYPE_CLASS_PHONE);
        phoneField.setTextColor(Ui.TEXT);
        phoneField.setHintTextColor(Ui.MUTED);
        phoneField.setBackground(Ui.round(Ui.WHITE, this, 14));
        phoneField.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        body.addView(phoneField, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        button = Ui.pillButton(this, "افتح التطبيق", Ui.ACCENT, Ui.WHITE);
        button.setTextSize(17);
        button.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 20);
        body.addView(button, blp);

        status = Ui.text(this, "", 13, Ui.MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, Ui.dp(this, 12), 0, 0);
        body.addView(status);

        TextView note = Ui.text(this, "بياناتك بتتحفظ — مفيش أي حذف، وكل صوت بيفضل في المحادثة.",
                12, Ui.MUTED, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, Ui.dp(this, 26), 0, 0);
        body.addView(note);

        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doRegister();
            }
        });

        setContentView(scroll);
    }

    private void doRegister() {
        final String name = nameField.getText().toString().trim();
        String phone = phoneField.getText().toString().trim();
        if (name.length() < 2) {
            Toast.makeText(this, "اكتب اسمك", Toast.LENGTH_SHORT).show();
            return;
        }
        if (phone.replaceAll("[^0-9]", "").length() < 8) {
            Toast.makeText(this, "اكتب رقم موبايل صح", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!phone.startsWith("+")) {
            if (phone.startsWith("00")) phone = "+" + phone.substring(2);
            else if (phone.startsWith("0")) phone = "+20" + phone.substring(1);
            else phone = "+" + phone;
        }
        final String finalPhone = phone;
        button.setEnabled(false);
        button.setText("جاري الفتح…");
        status.setText("بنتأكد من الرقم…");

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject r = Api.register(finalPhone, name);
                    final String token = r.optString("token");
                    if (token.isEmpty()) throw new Exception("no token");
                    new Prefs(OnboardActivity.this).save(finalPhone, name, token);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            SyncService.start(OnboardActivity.this);
                            startActivity(new Intent(OnboardActivity.this, HomeActivity.class));
                            finish();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            button.setEnabled(true);
                            button.setText("افتح التطبيق");
                            status.setTextColor(Ui.RED);
                            status.setText("مش عارفين نوصل بالنت — اتأكد من الاتصال وجرب تاني");
                        }
                    });
                }
            }
        }).start();
    }
}
