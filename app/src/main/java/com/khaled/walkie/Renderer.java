package com.khaled.walkie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Declarative screen renderer.
 *
 * Reads a JSON screen definition and builds real native views from it. There is no script
 * execution anywhere: a fixed set of component types is understood, and a fixed set of action
 * names can be triggered. Anything else in the file is ignored silently.
 */
public class Renderer {

    /** Everything the bundle cannot know: real data and real state, supplied by the shell. */
    public interface Data {
        Map<String, String> vars();
        List<Map<String, String>> rows(String source);
        List<Map<String, String>> chips(String source);
    }

    /** The closed action vocabulary. Unknown names never reach an activity. */
    public interface Act {
        void run(String action, Map<String, String> ctx);
    }

    public static final String[] ACTIONS = {
            "sendText", "startVoice", "stopVoice", "startCall", "acceptCall", "rejectCall",
            "hangup", "talkDown", "talkUp", "openChat", "addContact", "installUpdate",
            "shareApp", "pickKind", "playVoice", "toggleRecord", "dismiss"
    };

    private static boolean known(String action) {
        if (action == null) return false;
        for (String a : ACTIONS) if (a.equals(action)) return true;
        return false;
    }

    /** A built screen: the pieces the activity keeps to refresh itself. */
    public static class Screen {
        public LinearLayout root;
        public LinearLayout listBox;
        public ScrollView scroll;
        public EditText input;
        public TextView bar;
        public TextView side;
        public List<TextView> chips = new ArrayList<TextView>();
        JSONObject spec;
        JSONObject theme;
        Activity act;
        Data data;
        Act handler;

        public void refresh() {
            if (listBox == null) return;
            JSONObject body = findBody("list");
            if (body == null) body = findBody("bubbles");
            if (body == null) return;
            listBox.removeAllViews();
            String source = body.optString("source", "");
            List<Map<String, String>> rows = data.rows(source);
            if (rows == null || rows.isEmpty()) {
                TextView empty = Ui.text(act, fill(body.optString("empty", ""), data.vars()), 15, Ui.MUTED, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, Ui.dp(act, 46), 0, 0);
                listBox.addView(empty);
                return;
            }
            JSONObject row = body.optJSONObject("row");
            boolean bubbles = "bubbles".equals(body.optString("type"));
            for (Map<String, String> r : rows) {
                Map<String, String> all = new HashMap<String, String>(data.vars());
                all.putAll(r);
                listBox.addView(bubbles ? bubble(row, all) : card(row, all));
            }
            if (scroll != null) {
                scroll.post(new Runnable() {
                    @Override
                    public void run() {
                        scroll.fullScroll(View.FOCUS_DOWN);
                    }
                });
            }
        }

        public void setBar(String text, boolean visible) {
            if (bar == null) return;
            bar.setText(fill(text, data.vars()));
            bar.setVisibility(visible ? View.VISIBLE : View.GONE);
        }

        public void paintChips() {
            List<Map<String, String>> list = data.chips("kinds");
            if (list == null || chips.isEmpty()) return;
            for (int i = 0; i < chips.size() && i < list.size(); i++) {
                boolean on = "1".equals(list.get(i).get("on"));
                chips.get(i).setBackground(Ui.round(on ? color("header", Ui.HEADER) : color("white", Ui.WHITE), act, 18));
                chips.get(i).setTextColor(on ? color("white", Ui.WHITE) : color("muted", Ui.MUTED));
            }
        }

        JSONObject findBody(String type) {
            JSONArray body = spec.optJSONArray("body");
            if (body == null) return null;
            for (int i = 0; i < body.length(); i++) {
                JSONObject o = body.optJSONObject(i);
                if (o != null && type.equals(o.optString("type"))) return o;
            }
            return null;
        }

        int color(String key, int fallback) {
            if (theme == null) return fallback;
            String hex = theme.optString(key, "");
            return hex.isEmpty() ? fallback : Ui.color(hex, fallback);
        }

        void fire(JSONObject o, Map<String, String> ctx) {
            String action = o.optString("action", "");
            if (!known(action)) return;
            handler.run(action, ctx);
        }

        View card(JSONObject row, final Map<String, String> ctx) {
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(Ui.round(color("white", Ui.WHITE), act, 16));
            card.setPadding(Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(act, 10);
            card.setLayoutParams(lp);

            if (row == null) return card;

            String avatarText = fill(row.optString("avatar", ""), ctx);
            if (!avatarText.isEmpty()) {
                TextView avatar = Ui.text(act, avatarText, 18, color("white", Ui.WHITE), true);
                avatar.setGravity(Gravity.CENTER);
                avatar.setBackground(Ui.round(color("header", Ui.HEADER), act, 24));
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(act, 48), Ui.dp(act, 48));
                alp.rightMargin = Ui.dp(act, 12);
                card.addView(avatar, alp);
            }

            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(Ui.text(act, fill(row.optString("title", ""), ctx), 16, color("text", Ui.TEXT), true));
            String sub = fill(row.optString("subtitle", ""), ctx);
            if (!sub.isEmpty()) {
                TextView p = Ui.text(act, sub, 13, color("muted", Ui.MUTED), false);
                p.setPadding(0, Ui.dp(act, 2), 0, 0);
                col.addView(p);
            }
            String preview = fill(row.optString("preview", ""), ctx);
            if (!preview.isEmpty()) {
                TextView pv = Ui.text(act, preview, 12, color("muted", Ui.MUTED), false);
                pv.setSingleLine(true);
                pv.setEllipsize(TextUtils.TruncateAt.END);
                pv.setPadding(0, Ui.dp(act, 2), 0, 0);
                col.addView(pv);
            }
            card.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            JSONObject button = row.optJSONObject("button");
            if (button != null) {
                TextView b = Ui.pillButton(act, fill(button.optString("label", ""), ctx),
                        color("accent", Ui.ACCENT), color("white", Ui.WHITE));
                b.setTextSize(14);
                final JSONObject bo = button;
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        fire(bo, ctx);
                    }
                });
                card.addView(b);
            }

            if (row.has("action")) {
                card.setClickable(true);
                card.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        fire(row, ctx);
                    }
                });
            }
            return card;
        }

        View bubble(JSONObject row, final Map<String, String> ctx) {
            boolean mine = "1".equals(ctx.get("mine"));
            LinearLayout wrap = new LinearLayout(act);
            wrap.setOrientation(LinearLayout.HORIZONTAL);
            wrap.setGravity(mine ? Gravity.RIGHT : Gravity.LEFT);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.bottomMargin = Ui.dp(act, 6);
            wrap.setLayoutParams(wlp);

            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setBackground(Ui.round(mine ? color("bubbleMine", Ui.BUBBLE_MINE) : color("white", Ui.WHITE), act, 14));
            col.setPadding(Ui.dp(act, 12), Ui.dp(act, 9), Ui.dp(act, 12), Ui.dp(act, 8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = Ui.dp(act, 40);
            col.setLayoutParams(clp);

            if (row == null) return wrap;

            String tag = fill(row.optString("tag", ""), ctx);
            if (!tag.isEmpty()) {
                col.addView(Ui.text(act, tag, 11, color("header", Ui.HEADER), true));
            }
            String voice = fill(row.optString("voice", ""), ctx);
            if (!voice.isEmpty()) {
                TextView play = Ui.text(act, voice, 15, color("text", Ui.TEXT), true);
                play.setPadding(0, Ui.dp(act, 2), 0, 0);
                play.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        fire(row, ctx);
                    }
                });
                col.addView(play);
            } else {
                String text = fill(row.optString("text", ""), ctx);
                if (!text.isEmpty()) col.addView(Ui.text(act, text, 15, color("text", Ui.TEXT), false));
            }
            String meta = fill(row.optString("meta", ""), ctx);
            if (!meta.isEmpty()) {
                TextView m = Ui.text(act, meta, 10, color("muted", Ui.MUTED), false);
                m.setPadding(0, Ui.dp(act, 4), 0, 0);
                col.addView(m);
            }
            wrap.addView(col);
            return wrap;
        }
    }

    /** Builds the whole screen: header, body, chips, composer, footer. */
    public static Screen build(Activity a, JSONObject spec, JSONObject theme, Data data, Act handler) {
        Screen s = new Screen();
        s.act = a;
        s.spec = spec;
        s.theme = theme;
        s.data = data;
        s.handler = handler;

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(s.color("bg", Ui.BG));
        s.root = root;

        // ---- header
        JSONObject header = spec.optJSONObject("header");
        if (header != null) {
            String title = fill(header.optString("title", ""), data.vars());
            String sub = fill(header.optString("subtitle", ""), data.vars());
            LinearLayout h = Ui.header(a, title, sub);
            JSONArray actions = header.optJSONArray("actions");
            for (int i = 0; actions != null && i < actions.length(); i++) {
                final JSONObject o = actions.optJSONObject(i);
                if (o == null) continue;
                TextView b = Ui.pillButton(a, fill(o.optString("label", ""), data.vars()),
                        styleBg(s, o.optString("style", "ghost")), s.color("white", Ui.WHITE));
                b.setTextSize(o.optString("style", "").equals("ghost") ? 16 : 13);
                b.setPadding(Ui.dp(a, 14), Ui.dp(a, 7), Ui.dp(a, 14), Ui.dp(a, 7));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(a, 8);
                final JSONObject dialog = o.optJSONObject("dialog");
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (dialog != null) showDialog(s, dialog);
                        else s.fire(o, s.data.vars());
                    }
                });
                h.addView(b, lp);
            }
            root.addView(h, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        // ---- body
        JSONArray body = spec.optJSONArray("body");
        ScrollView scroll = null;
        for (int i = 0; body != null && i < body.length(); i++) {
            JSONObject o = body.optJSONObject(i);
            if (o == null) continue;
            String type = o.optString("type");
            if ("bar".equals(type)) {
                final JSONObject bo = o;
                TextView bar = Ui.text(a, fill(o.optString("text", ""), data.vars()), 13, s.color("warnText", 0xFF4A3B00), true);
                bar.setBackgroundColor(s.color("warnBg", 0xFFFFE58A));
                bar.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
                bar.setVisibility("1".equals(data.vars().get(o.optString("when", ""))) ? View.VISIBLE : View.GONE);
                bar.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        s.fire(bo, s.data.vars());
                    }
                });
                s.bar = bar;
                root.addView(bar, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            } else if ("list".equals(type) || "bubbles".equals(type)) {
                if (scroll == null) {
                    scroll = new ScrollView(a);
                    LinearLayout box = new LinearLayout(a);
                    box.setOrientation(LinearLayout.VERTICAL);
                    int pad = "bubbles".equals(type) ? 12 : 14;
                    box.setPadding(Ui.dp(a, pad), Ui.dp(a, pad), Ui.dp(a, pad), Ui.dp(a, pad));
                    scroll.addView(box);
                    s.listBox = box;
                    s.scroll = scroll;
                    root.addView(scroll, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
                }
            } else if ("text".equals(type)) {
                TextView t = Ui.text(a, fill(o.optString("label", ""), data.vars()),
                        o.optInt("size", 14), s.color(o.optString("color", "text"), Ui.TEXT), false);
                root.addView(t);
            } else if ("spacer".equals(type)) {
                View v = new View(a);
                root.addView(v, new LinearLayout.LayoutParams(1, Ui.dp(a, o.optInt("height", 8))));
            }
        }

        // ---- chips
        JSONObject chipsSpec = spec.optJSONObject("chips");
        if (chipsSpec != null) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), 0);
            List<Map<String, String>> list = data.chips(chipsSpec.optString("source", "kinds"));
            for (int i = 0; list != null && i < list.size(); i++) {
                final Map<String, String> c = list.get(i);
                TextView chip = Ui.pillButton(a, c.get("label"), s.color("white", Ui.WHITE), s.color("muted", Ui.MUTED));
                chip.setTextSize(13);
                chip.setPadding(Ui.dp(a, 14), Ui.dp(a, 7), Ui.dp(a, 14), Ui.dp(a, 7));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(a, 8);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        s.handler.run(chipsSpec.optString("action", "pickKind"), c);
                    }
                });
                row.addView(chip, lp);
                s.chips.add(chip);
            }
            root.addView(row);
        }

        // ---- composer
        JSONObject composer = spec.optJSONObject("composer");
        if (composer != null) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 12));

            EditText input = new EditText(a);
            input.setHint(fill(composer.optString("hint", ""), data.vars()));
            input.setTextSize(15);
            input.setTextColor(s.color("text", Ui.TEXT));
            input.setHintTextColor(s.color("muted", Ui.MUTED));
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMaxLines(4);
            input.setTypeface(Ui.tf(a));
            input.setBackground(Ui.round(s.color("white", Ui.WHITE), a, 20));
            input.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            ilp.rightMargin = Ui.dp(a, 8);
            row.addView(input, ilp);
            s.input = input;

            JSONObject send = composer.optJSONObject("button");
            if (send != null) {
                final JSONObject so = send;
                TextView b = Ui.pillButton(a, fill(send.optString("label", ""), data.vars()),
                        s.color("accent", Ui.ACCENT), s.color("white", Ui.WHITE));
                b.setTextSize(14);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Map<String, String> ctx = new HashMap<String, String>(s.data.vars());
                        if (s.input != null) ctx.put("input", s.input.getText().toString());
                        s.fire(so, ctx);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(a, 8);
                row.addView(b, lp);
            }

            JSONObject side = composer.optJSONObject("side");
            if (side != null) {
                final JSONObject o = side;
                final TextView b = Ui.pillButton(a, fill(side.optString("label", ""), data.vars()),
                        "red".equals(side.optString("style")) ? s.color("red", Ui.RED) : s.color("header", Ui.HEADER),
                        s.color("white", Ui.WHITE));
                b.setTextSize(18);
                b.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
                b.setTag("side");
                s.side = b;
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        s.fire(o, s.data.vars());
                    }
                });
                row.addView(b);
            }
            root.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        // ---- footer
        JSONArray footer = spec.optJSONArray("footer");
        for (int i = 0; footer != null && i < footer.length(); i++) {
            final JSONObject o = footer.optJSONObject(i);
            if (o == null) continue;
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 14));
            box.setBackgroundColor(s.color("bg", Ui.BG));
            TextView b = Ui.pillButton(a, fill(o.optString("label", ""), data.vars()),
                    s.color("accent", Ui.ACCENT), s.color("white", Ui.WHITE));
            b.setTextSize(16);
            b.setPadding(0, Ui.dp(a, 15), 0, Ui.dp(a, 15));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    s.fire(o, s.data.vars());
                }
            });
            box.addView(b, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            root.addView(box, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        return s;
    }

    /** A menu or confirmation defined in the bundle: title plus items, each with an action. */
    public static void showDialog(final Screen s, JSONObject dialog) {
        final JSONArray items = dialog.optJSONArray("items");
        List<String> labels = new ArrayList<String>();
        final List<JSONObject> objs = new ArrayList<JSONObject>();
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            String label = fill(o.optString("label", ""), s.data.vars());
            if (o.has("when") && !"1".equals(s.data.vars().get(o.optString("when")))) continue;
            labels.add(label);
            objs.add(o);
        }
        final String[] arr = labels.toArray(new String[0]);
        new AlertDialog.Builder(s.act)
                .setTitle(fill(dialog.optString("title", ""), s.data.vars()))
                .setItems(arr, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which >= 0 && which < objs.size()) s.fire(objs.get(which), s.data.vars());
                    }
                })
                .show();
    }

    static int styleBg(Screen s, String style) {
        if ("primary".equals(style)) return s.color("accent", Ui.ACCENT);
        if ("red".equals(style)) return s.color("red", Ui.RED);
        return 0x33FFFFFF;
    }

    /** Substitutes {{key}} from the context. Unknown keys collapse to an empty string. */
    public static String fill(String template, Map<String, String> ctx) {
        if (template == null || template.isEmpty() || ctx == null) return template == null ? "" : template;
        String out = template;
        int guard = 0;
        while (guard++ < 20) {
            int start = out.indexOf("{{");
            if (start < 0) break;
            int end = out.indexOf("}}", start);
            if (end < 0) break;
            String key = out.substring(start + 2, end).trim();
            String value = ctx.get(key);
            out = out.substring(0, start) + (value == null ? "" : value) + out.substring(end + 2);
        }
        return out;
    }

    public static void toast(Activity a, String s) {
        Toast.makeText(a, s, Toast.LENGTH_SHORT).show();
    }

    public static Typeface typeface(Activity a) {
        return Ui.tf(a);
    }
}
