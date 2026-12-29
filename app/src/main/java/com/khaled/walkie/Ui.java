package com.khaled.walkie;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public class Ui {

    public static final int BG = 0xFFF2F5F7;
    public static final int HEADER = 0xFF0B6E5B;
    public static final int HEADER_DARK = 0xFF095A4A;
    public static final int ACCENT = 0xFF16A34A;
    public static final int RED = 0xFFDC2626;
    public static final int TEXT = 0xFF10231F;
    public static final int MUTED = 0xFF5B6B67;
    public static final int WHITE = 0xFFFFFFFF;
    public static final int LINE = 0xFFE2E8EA;
    public static final int BUBBLE_MINE = 0xFFD9FDD3;

    /** Parses "#RRGGBB" or "#AARRGGBB"; anything unparseable falls back. */
    public static int color(String hex, int fallback) {
        try {
            if (hex == null) return fallback;
            String h = hex.trim();
            if (h.startsWith("#")) h = h.substring(1);
            if (h.length() == 6) return (int) (0xFF000000L | Long.parseLong(h, 16));
            if (h.length() == 8) return (int) Long.parseLong(h, 16);
        } catch (Exception ignored) {
        }
        return fallback;
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable round(int color, Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundStroke(int fill, int stroke, Context c, float radiusDp, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(dp(c, strokeDp), stroke);
        return g;
    }

    private static Typeface regular;
    private static Typeface boldFace;

    public static Typeface tf(Context c) {
        if (regular == null) {
            try {
                regular = Typeface.createFromAsset(c.getAssets(), "fonts/NotoSansArabic-Regular.ttf");
            } catch (Exception e) {
                regular = Typeface.DEFAULT;
            }
        }
        return regular;
    }

    public static Typeface tfb(Context c) {
        if (boldFace == null) {
            try {
                boldFace = Typeface.create(tf(c), Typeface.BOLD);
            } catch (Exception e) {
                boldFace = Typeface.DEFAULT_BOLD;
            }
        }
        return boldFace;
    }

    public static TextView text(Context c, String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setTypeface(bold ? tfb(c) : tf(c));
        return t;
    }

    public static LinearLayout header(Context c, String title, String subtitle) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setBackgroundColor(HEADER);
        h.setPadding(dp(c, 16), dp(c, 12), dp(c, 12), dp(c, 12));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(clp);
        TextView t = text(c, title, 19, WHITE, true);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(c, subtitle, 12, 0xFFCFE8E0, false);
            s.setPadding(0, dp(c, 2), 0, 0);
            col.addView(s);
        }
        h.addView(col);
        return h;
    }

    public static TextView pillButton(Context c, String label, int bg, int fg) {
        TextView b = new TextView(c);
        b.setText(label);
        b.setTextSize(14);
        b.setTextColor(fg);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(round(bg, c, 22));
        b.setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 10));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.7f)));
        v.setLayoutParams(lp);
        return v;
    }

    public static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }

    public static String clock(long ms) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(ms);
        return two(cal.get(java.util.Calendar.HOUR_OF_DAY)) + ":" + two(cal.get(java.util.Calendar.MINUTE));
    }

    /** 29/12 */
    public static String date(long ms) {
        if (ms <= 0) return "";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd/MM", java.util.Locale.US);
        return f.format(new java.util.Date(ms));
    }

    /** 9:10 ص */
    public static String time(long ms) {
        if (ms <= 0) return "";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US);
        return f.format(new java.util.Date(ms)).replace("AM", "ص").replace("PM", "م");
    }

    public static String dur(int seconds) {
        int m = seconds / 60;
        int s = seconds % 60;
        return m + ":" + two(s);
    }
}
