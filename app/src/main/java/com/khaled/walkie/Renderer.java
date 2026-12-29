package com.khaled.walkie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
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
 * Reads a JSON screen definition and builds real native views from it. No script is ever
 * executed: a fixed set of component types is understood and a fixed set of action names can
 * be triggered. Anything else in the file is ignored silently.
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
            "shareApp", "pickKind", "playVoice", "toggleRecord", "register", "dismiss",
            "go", "back", "markDone", "unmarkDone"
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
        public java.util.LinkedHashMap<String, EditText> fields = new java.util.LinkedHashMap<String, EditText>();

        List<Object[]> bound = new ArrayList<Object[]>();   // {TextView, template}
        List<Object[]> whens = new ArrayList<Object[]>();   // {View, var}
        List<Object[]> styles = new ArrayList<Object[]>();  // {View, var, baseStyle}
        List<Object[]> editable = new ArrayList<Object[]>();// {EditText, template}

        JSONObject spec;
        JSONObject theme;
        Activity act;
        Data data;
        Act handler;

        /** Re-reads every bound value from the activity and repaints. */
        public void update() {
            Map<String, String> v = data.vars();
            for (Object[] b : bound) {
                ((TextView) b[0]).setText(fill((String) b[1], v));
            }
            for (Object[] e : editable) {
                EditText t = (EditText) e[0];
                if (t.getText().length() == 0) t.setHint(fill((String) e[1], v));
            }
            for (Object[] w : whens) {
                View view = (View) w[0];
                view.setVisibility("1".equals(v.get((String) w[1])) ? View.VISIBLE : View.GONE);
            }
            for (Object[] s : styles) {
                View view = (View) s[0];
                String style = v.get((String) s[1]);
                String base = (String) s[2];
                if (view instanceof TextView) {
                    int bg = color(style == null || style.isEmpty() ? base : style);
                    if (bg != 0) {
                        ((TextView) view).setBackground(Ui.round(bg, act, "talk".equals(base) ? 70 : 18));
                    }
                }
            }
        }

        public void refresh() {
            if (listBox == null) return;
            JSONObject body = findBody("list");
            if (body == null) body = findBody("bubbles");
            if (body == null) return;
            listBox.removeAllViews();
            String source = fill(body.optString("source", ""), data.vars());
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
                chips.get(i).setBackground(Ui.round(on ? color("header") : color("white"), act, 18));
                chips.get(i).setTextColor(on ? color("white") : color("muted"));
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

        int color(String key) {
            if (key == null || key.isEmpty()) return 0;
            int known = 0;
            switch (key) {
                case "accent": known = Ui.ACCENT; break;
                case "red": known = Ui.RED; break;
                case "header": known = Ui.HEADER; break;
                case "headerDark": known = Ui.HEADER_DARK; break;
                case "white": known = Ui.WHITE; break;
                case "text": known = Ui.TEXT; break;
                case "muted": known = Ui.MUTED; break;
                default: known = 0;
            }
            if (theme != null && theme.has(key)) return Ui.color(theme.optString(key, ""), known);
            return known;
        }

        int colorOf(String key, int fallback) {
            if (theme == null) return fallback;
            String hex = theme.optString(key, "");
            return hex.isEmpty() ? fallback : Ui.color(hex, fallback);
        }

        void fire(JSONObject o, Map<String, String> ctx) {
            String action = o == null ? "" : o.optString("action", "");
            if (!known(action)) return;
            Map<String, String> all = new HashMap<String, String>(ctx == null ? new HashMap<String, String>() : ctx);
            if (o != null) {
                java.util.Iterator<String> keys = o.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    if ("action".equals(k) || "type".equals(k) || "button".equals(k) || "buttons".equals(k)) continue;
                    Object v = o.opt(k);
                    if (v instanceof String) all.put(k, (String) v);
                }
            }
            for (Map.Entry<String, EditText> e : fields.entrySet()) {
                all.put(e.getKey(), e.getValue().getText().toString().trim());
            }
            handler.run(action, all);
        }

        TextView textOf(JSONObject o, String key, int size, int color, boolean bold) {
            TextView t = Ui.text(act, fill(o.optString(key, ""), data.vars()), size, color, bold);
            bound.add(new Object[]{t, o.optString(key, "")});
            return t;
        }

        View card(JSONObject row, final Map<String, String> ctx) {
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(Ui.round(colorOf("white", Ui.WHITE), act, 16));
            card.setPadding(Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(act, 10);
            card.setLayoutParams(lp);

            if (row == null) return card;

            String avatarText = fill(row.optString("avatar", ""), ctx);
            if (!avatarText.isEmpty()) {
                TextView avatar = Ui.text(act, avatarText, 18, colorOf("white", Ui.WHITE), true);
                avatar.setGravity(Gravity.CENTER);
                avatar.setBackground(Ui.round(colorOf("header", Ui.HEADER), act, 24));
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(act, 48), Ui.dp(act, 48));
                alp.rightMargin = Ui.dp(act, 12);
                card.addView(avatar, alp);
            }

            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(Ui.text(act, fill(row.optString("title", ""), ctx), 16, colorOf("text", Ui.TEXT), true));
            String sub = fill(row.optString("subtitle", ""), ctx);
            if (!sub.isEmpty()) {
                TextView p = Ui.text(act, sub, 13, colorOf("muted", Ui.MUTED), false);
                p.setPadding(0, Ui.dp(act, 2), 0, 0);
                col.addView(p);
            }
            String preview = fill(row.optString("preview", ""), ctx);
            if (!preview.isEmpty()) {
                TextView pv = Ui.text(act, preview, 12, colorOf("muted", Ui.MUTED), false);
                pv.setSingleLine(true);
                pv.setEllipsize(TextUtils.TruncateAt.END);
                pv.setPadding(0, Ui.dp(act, 2), 0, 0);
                col.addView(pv);
            }
            String note = fill(row.optString("note", ""), ctx);
            if (!note.isEmpty()) {
                TextView nt = Ui.text(act, note, 11, colorOf("header", Ui.HEADER), false);
                nt.setPadding(0, Ui.dp(act, 3), 0, 0);
                col.addView(nt);
            }
            card.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            JSONArray buttons = row.optJSONArray("buttons");
            if (buttons != null) {
                for (int i = 0; i < buttons.length(); i++) {
                    final JSONObject bo = buttons.optJSONObject(i);
                    if (bo == null) continue;
                    if (bo.has("when") && !"1".equals(ctx.get(bo.optString("when")))) continue;
                    String style = bo.optString("style", "primary");
                    TextView b = Ui.pillButton(act, fill(bo.optString("label", ""), ctx),
                            styleBg(this, style), colorOf("white", Ui.WHITE));
                    b.setTextSize(14);
                    b.setPadding(Ui.dp(act, 14), Ui.dp(act, 7), Ui.dp(act, 14), Ui.dp(act, 7));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    blp.rightMargin = Ui.dp(act, 6);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            fire(bo, ctx);
                        }
                    });
                    card.addView(b, blp);
                }
            } else {
                JSONObject button = row.optJSONObject("button");
                if (button != null) {
                    TextView b = Ui.pillButton(act, fill(button.optString("label", ""), ctx),
                            colorOf("accent", Ui.ACCENT), colorOf("white", Ui.WHITE));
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
            col.setBackground(Ui.round(mine ? colorOf("bubbleMine", Ui.BUBBLE_MINE) : colorOf("white", Ui.WHITE), act, 14));
            col.setPadding(Ui.dp(act, 12), Ui.dp(act, 9), Ui.dp(act, 12), Ui.dp(act, 8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = Ui.dp(act, 40);
            col.setLayoutParams(clp);

            if (row == null) return wrap;

            String tag = fill(row.optString("tag", ""), ctx);
            if (!tag.isEmpty()) {
                col.addView(Ui.text(act, tag, 11, colorOf("header", Ui.HEADER), true));
            }
            String voice = fill(row.optString("voice", ""), ctx);
            if (!voice.isEmpty()) {
                TextView play = Ui.text(act, voice, 15, colorOf("text", Ui.TEXT), true);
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
                if (!text.isEmpty()) col.addView(Ui.text(act, text, 15, colorOf("text", Ui.TEXT), false));
            }
            String meta = fill(row.optString("meta", ""), ctx);
            if (!meta.isEmpty()) {
                TextView m = Ui.text(act, meta, 10, colorOf("muted", Ui.MUTED), false);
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

        JSONObject layout = spec.optJSONObject("layout");
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(s.colorOf(layout == null ? "bg" : layout.optString("bg", "bg"), Ui.BG));
        if (layout != null) {
            if ("center".equals(layout.optString("gravity"))) root.setGravity(Gravity.CENTER_HORIZONTAL);
            JSONArray pad = layout.optJSONArray("padding");
            if (pad != null && pad.length() == 4) {
                root.setPadding(Ui.dp(a, pad.optInt(0)), Ui.dp(a, pad.optInt(1)),
                        Ui.dp(a, pad.optInt(2)), Ui.dp(a, pad.optInt(3)));
            }
        }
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
                        styleBg(s, o.optString("style", "ghost")), s.colorOf("white", Ui.WHITE));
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
            final JSONObject o = body.optJSONObject(i);
            if (o == null) continue;
            String type = o.optString("type");

            if ("bar".equals(type)) {
                TextView bar = Ui.text(a, fill(o.optString("text", ""), data.vars()), 13, s.colorOf("warnText", 0xFF4A3B00), true);
                bar.setBackgroundColor(s.colorOf("warnBg", 0xFFFFE58A));
                bar.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
                s.bar = bar;
                s.bound.add(new Object[]{bar, o.optString("text", "")});
                if (o.has("when")) s.whens.add(new Object[]{bar, o.optString("when")});
                bar.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        s.fire(o, s.data.vars());
                    }
                });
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
                TextView t = s.textOf(o, "label", o.optInt("size", 14), s.colorOf(o.optString("color", "text"), Ui.TEXT), o.optBoolean("bold", false));
                if ("center".equals(o.optString("align"))) t.setGravity(Gravity.CENTER);
                if (o.has("padTop")) t.setPadding(0, Ui.dp(a, o.optInt("padTop")), 0, 0);
                if (o.has("padBottom")) t.setPadding(0, 0, 0, Ui.dp(a, o.optInt("padBottom")));
                if (o.has("when")) s.whens.add(new Object[]{t, o.optString("when")});
                root.addView(t);

            } else if ("avatar".equals(type)) {
                int size = o.optInt("size", 96);
                TextView avatar = Ui.text(a, fill(o.optString("label", ""), data.vars()), o.optInt("textSize", 40),
                        s.colorOf("header", Ui.HEADER), true);
                avatar.setGravity(Gravity.CENTER);
                avatar.setBackground(Ui.round(s.colorOf("white", Ui.WHITE), a, size / 2));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, size), Ui.dp(a, size));
                lp.bottomMargin = Ui.dp(a, o.optInt("marginBottom", 16));
                root.addView(avatar, lp);

            } else if ("field".equals(type)) {
                EditText e = new EditText(a);
                e.setHint(fill(o.optString("hint", ""), data.vars()));
                e.setTextSize(o.optInt("size", 17));
                e.setSingleLine(true);
                e.setTypeface(Ui.tf(a));
                if ("phone".equals(o.optString("kind"))) e.setInputType(InputType.TYPE_CLASS_PHONE);
                e.setTextColor(s.colorOf("text", Ui.TEXT));
                e.setHintTextColor(s.colorOf("muted", Ui.MUTED));
                e.setBackground(Ui.round(s.colorOf("white", Ui.WHITE), a, 14));
                e.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = Ui.dp(a, o.optInt("marginBottom", 12));
                s.fields.put(o.optString("name", "field"), e);
                s.editable.add(new Object[]{e, o.optString("hint", "")});
                root.addView(e, lp);

            } else if ("flex".equals(type)) {
                root.addView(new LinearLayout(a), new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            } else if ("spacer".equals(type)) {
                View v = new View(a);
                root.addView(v, new LinearLayout.LayoutParams(1, Ui.dp(a, o.optInt("height", 8))));

            } else if ("talk".equals(type)) {
                TextView talk = new TextView(a);
                talk.setText(fill(o.optString("label", ""), data.vars()));
                talk.setTextSize(o.optInt("size", 19));
                talk.setTextColor(s.colorOf("white", Ui.WHITE));
                talk.setTypeface(Ui.tfb(a));
                talk.setGravity(Gravity.CENTER);
                talk.setBackground(Ui.round(styleBg(s, o.optString("style", "accent")), a, 70));
                s.bound.add(new Object[]{talk, o.optString("label", "")});
                if (o.has("styleVar")) s.styles.add(new Object[]{talk, o.optString("styleVar"), "talk"});
                if (o.has("when")) s.whens.add(new Object[]{talk, o.optString("when")});
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        Ui.dp(a, o.optInt("width", 210)), Ui.dp(a, o.optInt("height", 150)));
                lp.bottomMargin = Ui.dp(a, o.optInt("marginBottom", 14));
                final JSONObject down = o.optJSONObject("down");
                final JSONObject up = o.optJSONObject("up");
                talk.setOnTouchListener(new View.OnTouchListener() {
                    @Override
                    public boolean onTouch(View v, MotionEvent event) {
                        if (event.getAction() == MotionEvent.ACTION_DOWN) {
                            s.fire(down, s.data.vars());
                        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                            s.fire(up, s.data.vars());
                        }
                        return true;
                    }
                });
                root.addView(talk, lp);

            } else if ("actions".equals(type)) {
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                row.setPadding(0, Ui.dp(a, o.optInt("padTop", 18)), 0, 0);
                JSONArray items = o.optJSONArray("items");
                for (int k = 0; items != null && k < items.length(); k++) {
                    final JSONObject it = items.optJSONObject(k);
                    if (it == null) continue;
                    TextView b = Ui.pillButton(a, fill(it.optString("label", ""), data.vars()),
                            styleBg(s, it.optString("style", "primary")), s.colorOf("white", Ui.WHITE));
                    b.setTextSize(it.optInt("size", 17));
                    b.setPadding(Ui.dp(a, it.optInt("padX", 44)), Ui.dp(a, it.optInt("padY", 16)),
                            Ui.dp(a, it.optInt("padX", 44)), Ui.dp(a, it.optInt("padY", 16)));
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            s.fire(it, s.data.vars());
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = Ui.dp(a, 14);
                    row.addView(b, lp);
                }
                if (o.has("when")) s.whens.add(new Object[]{row, o.optString("when")});
                root.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            } else if ("button".equals(type)) {
                TextView b = Ui.pillButton(a, fill(o.optString("label", ""), data.vars()),
                        styleBg(s, o.optString("style", "primary")), s.colorOf("white", Ui.WHITE));
                b.setTextSize(o.optInt("size", 16));
                b.setPadding(Ui.dp(a, 34), Ui.dp(a, 14), Ui.dp(a, 34), Ui.dp(a, 14));
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        s.fire(o, s.data.vars());
                    }
                });
                if (o.has("when")) s.whens.add(new Object[]{b, o.optString("when")});
                root.addView(b, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }

        // ---- chips (top, when the bundle asks for it)
        JSONObject chipsSpec = spec.optJSONObject("chips");
        boolean chipsTop = chipsSpec != null && chipsSpec.optBoolean("top", false);
        if (chipsTop) {
            root.addView(chipRow(s, chipsSpec, chipsSpec.optString("source", "kinds")), root.getChildCount());
        }
        if (chipsSpec != null && !chipsTop) {
            root.addView(chipRow(s, chipsSpec, chipsSpec.optString("source", "kinds")));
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
            input.setTextColor(s.colorOf("text", Ui.TEXT));
            input.setHintTextColor(s.colorOf("muted", Ui.MUTED));
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMaxLines(4);
            input.setTypeface(Ui.tf(a));
            input.setBackground(Ui.round(s.colorOf("white", Ui.WHITE), a, 20));
            input.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            ilp.rightMargin = Ui.dp(a, 8);
            row.addView(input, ilp);
            s.input = input;
            s.editable.add(new Object[]{input, composer.optString("hint", "")});

            JSONObject send = composer.optJSONObject("button");
            if (send != null) {
                final JSONObject so = send;
                TextView b = Ui.pillButton(a, fill(send.optString("label", ""), data.vars()),
                        s.colorOf("accent", Ui.ACCENT), s.colorOf("white", Ui.WHITE));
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
                        "red".equals(side.optString("style")) ? s.colorOf("red", Ui.RED) : s.colorOf("header", Ui.HEADER),
                        s.colorOf("white", Ui.WHITE));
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
            box.setBackgroundColor(s.colorOf("bg", Ui.BG));
            TextView b = Ui.pillButton(a, fill(o.optString("label", ""), data.vars()),
                    o.has("style") ? styleBg(s, o.optString("style")) : s.colorOf("accent", Ui.ACCENT),
                    s.colorOf("white", Ui.WHITE));
            b.setTextSize(16);
            b.setPadding(0, Ui.dp(a, 15), 0, Ui.dp(a, 15));
            final JSONObject form = o.optJSONObject("form");
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (form != null) showForm(s, form);
                    else s.fire(o, s.data.vars());
                }
            });
            box.addView(b, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            root.addView(box, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        s.update();
        return s;
    }


    static LinearLayout chipRow(final Screen s, final JSONObject chipsSpec, String source) {
        LinearLayout row = new LinearLayout(s.act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(s.act, 12), Ui.dp(s.act, 8), Ui.dp(s.act, 12), Ui.dp(s.act, 4));
        List<Map<String, String>> list = s.data.chips(source);
        s.chips.clear();
        for (int i = 0; list != null && i < list.size(); i++) {
            final Map<String, String> c = list.get(i);
            TextView chip = Ui.pillButton(s.act, c.get("label"), s.colorOf("white", Ui.WHITE), s.colorOf("muted", Ui.MUTED));
            chip.setTextSize(13);
            chip.setPadding(Ui.dp(s.act, 14), Ui.dp(s.act, 7), Ui.dp(s.act, 14), Ui.dp(s.act, 7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(s.act, 8);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    s.handler.run(chipsSpec.optString("action", "pickKind"), c);
                }
            });
            row.addView(chip, lp);
            s.chips.add(chip);
        }
        return row;
    }

    /** A menu defined in the bundle: title plus items, each with an action. */
    public static void showDialog(final Screen s, JSONObject dialog) {
        final JSONArray items = dialog.optJSONArray("items");
        List<String> labels = new ArrayList<String>();
        final List<JSONObject> objs = new ArrayList<JSONObject>();
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            if (o.has("when") && !"1".equals(s.data.vars().get(o.optString("when")))) continue;
            labels.add(fill(o.optString("label", ""), s.data.vars()));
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

    /**
     * A form dialog defined in the bundle: fields, a minimum digit count for phone fields,
     * and the action that receives the entered values.
     */
    public static void showForm(final Screen s, JSONObject form) {
        LinearLayout box = new LinearLayout(s.act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(s.act, 20), Ui.dp(s.act, 16), Ui.dp(s.act, 20), Ui.dp(s.act, 8));

        final JSONArray fields = form.optJSONArray("fields");
        final List<EditText> inputs = new ArrayList<EditText>();
        for (int i = 0; fields != null && i < fields.length(); i++) {
            JSONObject f = fields.optJSONObject(i);
            if (f == null) continue;
            EditText e = new EditText(s.act);
            e.setHint(f.optString("hint", ""));
            e.setTextSize(16);
            e.setSingleLine(true);
            e.setTypeface(Ui.tf(s.act));
            if ("phone".equals(f.optString("type"))) e.setInputType(InputType.TYPE_CLASS_PHONE);
            box.addView(e);
            inputs.add(e);
        }

        new AlertDialog.Builder(s.act)
                .setTitle(fill(form.optString("title", ""), s.data.vars()))
                .setView(box)
                .setPositiveButton(fill(form.optString("positive", "حفظ"), s.data.vars()),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                Map<String, String> ctx = new HashMap<String, String>(s.data.vars());
                                for (int i = 0; fields != null && i < fields.length(); i++) {
                                    JSONObject f = fields.optJSONObject(i);
                                    if (f == null || i >= inputs.size()) continue;
                                    ctx.put(f.optString("name", "field" + i), inputs.get(i).getText().toString().trim());
                                }
                                int minDigits = form.optInt("minDigits", 0);
                                if (minDigits > 0) {
                                    String phone = ctx.get(form.optString("phoneField", "phone"));
                                    if (phone == null || phone.replaceAll("[^0-9]", "").length() < minDigits) {
                                        Toast.makeText(s.act, form.optString("invalid", "رقم غير صحيح"), Toast.LENGTH_SHORT).show();
                                        return;
                                    }
                                }
                                s.fire(form, ctx);
                            }
                        })
                .setNegativeButton(fill(form.optString("negative", "إلغاء"), s.data.vars()), null)
                .show();
    }

    static int styleBg(Screen s, String style) {
        if ("primary".equals(style) || "accent".equals(style)) return s.colorOf("accent", Ui.ACCENT);
        if ("red".equals(style)) return s.colorOf("red", Ui.RED);
        if ("header".equals(style)) return s.colorOf("header", Ui.HEADER);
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
