package com.khaled.walkie;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** First run: name and phone, nothing else. Screens come from the interface bundle. */
public class OnboardActivity extends Activity implements Renderer.Data, Renderer.Act {

    private Renderer.Screen screen;
    private String status = "";
    private String buttonLabel = "افتح التطبيق";
    private boolean busy = false;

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
        build();
    }

    private void build() {
        JSONObject spec = UiBundle.spec(this);
        JSONObject screens = spec == null ? null : spec.optJSONObject("screens");
        JSONObject onboard = screens == null ? null : screens.optJSONObject("onboard");
        if (onboard == null) {
            Toast.makeText(this, "ملف الواجهة مش موجود", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        screen = Renderer.build(this, onboard, spec.optJSONObject("theme"), this, this);
        setContentView(screen.root);
    }

    @Override
    public Map<String, String> vars() {
        Map<String, String> v = new HashMap<String, String>();
        v.put("status", status);
        v.put("buttonLabel", buttonLabel);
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
        if ("register".equals(action)) {
            doRegister(ctx.get("name"), ctx.get("phone"));
        }
    }

    private void doRegister(String rawName, String rawPhone) {
        if (busy) return;
        final String name = rawName == null ? "" : rawName.trim();
        String phone = rawPhone == null ? "" : rawPhone.trim();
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
        busy = true;
        buttonLabel = "جاري الفتح…";
        status = "بنتأكد من الرقم…";
        screen.update();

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
                            busy = false;
                            buttonLabel = "افتح التطبيق";
                            status = "مش عارفين نوصل بالنت — اتأكد من الاتصال وجرب تاني";
                            screen.update();
                        }
                    });
                }
            }
        }).start();
    }
}
