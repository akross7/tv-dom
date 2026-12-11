package com.akross.tvdom;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Home screen, top to bottom: seven day calendar, Home Assistant tiles, apps, TV inputs.
 * Calendar and tile values are pushed in by Home Assistant (see DataReceiver); the app has no network.
 */
public class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final Locale PL = new Locale("pl", "PL");
    private static final int MAX_PER_DAY = 5;

    private TextView date, clock, status;
    private LinearLayout days, tiles, apps, inputs;
    private SharedPreferences prefs;
    private JSONObject data = new JSONObject();

    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { render(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        prefs = getSharedPreferences("data", MODE_PRIVATE);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(tick, f);
        prefs.registerOnSharedPreferenceChangeListener(this);
        buildApps();
        buildInputs();
        render();
        if (getCurrentFocus() == null && apps.getChildCount() > 0) apps.getChildAt(0).requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(tick);
        prefs.unregisterOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if ("received".equals(key)) render();
    }

    @Override
    public void onBackPressed() { /* a home screen has nowhere to go back to */ }

    // ---------------------------------------------------------------- layout

    private View buildUi() {
        LinearLayout root = column();
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF141B2E, 0xFF0B0F1A, 0xFF06080F}));
        root.setPadding(dp(28), dp(14), dp(28), dp(14));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        date = text(18, Color.WHITE, false);
        header.addView(date, new LinearLayout.LayoutParams(0, -2, 1f));
        status = text(11, 0x99FFFFFF, false);
        header.addView(status);
        clock = text(30, Color.WHITE, false);
        clock.setPadding(dp(18), 0, 0, 0);
        header.addView(clock);
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(40)));

        days = new LinearLayout(this);
        root.addView(days, rowParams(0, 1f));
        tiles = new LinearLayout(this);
        root.addView(tiles, rowParams(dp(56), 0));
        apps = new LinearLayout(this);
        apps.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(apps, rowParams(dp(60), 0));
        inputs = new LinearLayout(this);
        inputs.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(inputs, rowParams(dp(30), 0));
        return root;
    }

    private LinearLayout.LayoutParams rowParams(int height, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height, weight);
        p.topMargin = dp(10);
        return p;
    }

    private void render() {
        Date now = new Date();
        String d = new SimpleDateFormat("EEEE, d MMMM yyyy", PL).format(now);
        date.setText(d.substring(0, 1).toUpperCase(PL) + d.substring(1));
        clock.setText(new SimpleDateFormat("HH:mm", PL).format(now));
        try {
            data = new JSONObject(prefs.getString("json", "{}"));
        } catch (Exception e) {
            data = new JSONObject();
        }
        long received = prefs.getLong("received", 0);
        if (received == 0) status.setText("Czekam na dane z Home Assistanta");
        else if (System.currentTimeMillis() - received > 30 * 60 * 1000L)
            status.setText("Dane z " + new SimpleDateFormat("d.MM HH:mm", PL).format(new Date(received)));
        else status.setText("");

        Object focused = getCurrentFocus() == null ? null : getCurrentFocus().getTag();
        buildDays();
        buildTiles();
        if (focused != null) {
            View v = findViewById(android.R.id.content).findViewWithTag(focused);
            if (v != null) v.requestFocus();
        }
    }

    // ---------------------------------------------------------------- calendar

    private static final class Event {
        long start, end;
        boolean allDay;
        String title;
    }

    private static long parse(String s) throws Exception {
        if (s.length() == 10) return new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(s).getTime();
        return java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli();
    }

    private List<Event> events() {
        List<Event> out = new ArrayList<>();
        JSONArray a = data.optJSONArray("events");
        for (int i = 0; a != null && i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                Event e = new Event();
                e.start = parse(o.getString("s"));
                e.end = parse(o.getString("e"));
                e.allDay = o.getString("s").length() == 10;
                e.title = o.optString("t");
                out.add(e);
            } catch (Exception ignored) { }
        }
        Collections.sort(out, (x, y) -> Long.compare(x.start, y.start));
        return out;
    }

    private void buildDays() {
        days.removeAllViews();
        List<Event> all = events();
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        long now = System.currentTimeMillis();
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", PL);

        for (int n = 0; n < 7; n++) {
            long from = day.getTimeInMillis();
            Calendar next = (Calendar) day.clone();
            next.add(Calendar.DAY_OF_MONTH, 1);
            long to = next.getTimeInMillis();

            LinearLayout col = column();
            col.setPadding(dp(6), dp(5), dp(6), dp(5));
            TextView head = text(13, n == 0 ? 0xFF8AB4FF : Color.WHITE, true);
            String name = n == 0 ? "Dziś" : n == 1 ? "Jutro" : new SimpleDateFormat("EEE", PL).format(day.getTime());
            head.setText(name + "  " + day.get(Calendar.DAY_OF_MONTH));
            col.addView(head);

            List<Event> mine = new ArrayList<>();
            for (Event e : all) {
                boolean overlaps = e.start < to && (e.end > from || e.start >= from);
                boolean over = n == 0 && !e.allDay && e.end <= now;
                if (overlaps && !over) mine.add(e);
            }
            int shown = mine.size() > MAX_PER_DAY ? MAX_PER_DAY - 1 : mine.size();
            for (int i = 0; i < shown; i++) {
                Event e = mine.get(i);
                TextView time = text(9, 0xFF8AB4FF, false);
                time.setText(e.allDay ? "cały dzień" : hm.format(new Date(e.start)) + "–" + hm.format(new Date(e.end)));
                time.setPadding(0, dp(4), 0, 0);
                col.addView(time);
                TextView title = text(11, 0xF2FFFFFF, false);
                title.setText(e.title);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(title);
            }
            if (mine.size() > shown) {
                TextView more = text(10, 0x99FFFFFF, false);
                more.setText("+ " + (mine.size() - shown) + " więcej");
                more.setPadding(0, dp(4), 0, 0);
                col.addView(more);
            }
            focusable(col, "day" + n, n == 0 ? 0x2E8AB4FF : 0x14FFFFFF, () -> openPanel("kalendarz"));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = n == 0 ? 0 : dp(6);
            days.addView(col, p);
            day = next;
        }
    }

    // ---------------------------------------------------------------- Home Assistant tiles

    private void buildTiles() {
        tiles.removeAllViews();
        JSONArray a = data.optJSONArray("tiles");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            LinearLayout t = column();
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(12), 0, dp(12), 0);
            TextView label = text(11, 0xB3FFFFFF, false);
            label.setText(o.optString("l"));
            TextView value = text(15, Color.WHITE, true);
            value.setText(o.optString("v"));
            value.setSingleLine(true);
            value.setEllipsize(TextUtils.TruncateAt.END);
            t.addView(label);
            t.addView(value);
            String path = o.optString("p", "dom");
            focusable(t, "tile" + i, 0x1FFFFFFF, () -> openPanel(path));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = i == 0 ? 0 : dp(8);
            tiles.addView(t, p);
        }
    }

    private void openPanel(String path) {
        String base = data.optString("base");
        String pkg = getString(R.string.browser_package);
        if (base.isEmpty()) return;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(base + path))
                .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!launch(i)) openPackage(pkg);
    }

    // ---------------------------------------------------------------- apps

    private void buildApps() {
        if (apps.getChildCount() > 0) return;
        PackageManager pm = getPackageManager();
        for (String pkg : getResources().getStringArray(R.array.apps)) {
            if (!installed(pkg)) continue;
            Drawable art = null;
            String label = pkg;
            boolean banner = false;
            try {
                Intent li = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (li != null && li.getComponent() != null) art = pm.getActivityBanner(li.getComponent());
                if (art == null) art = pm.getApplicationBanner(pkg);
                banner = art != null;
                if (art == null) art = pm.getApplicationIcon(pkg);
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
            } catch (PackageManager.NameNotFoundException ignored) { }
            FrameLayout card = new FrameLayout(this);
            card.setContentDescription(label);
            ImageView img = new ImageView(this);
            img.setImageDrawable(art);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = banner ? 0 : dp(8);
            img.setPadding(pad, pad, pad, pad);
            card.addView(img, new FrameLayout.LayoutParams(-1, -1));
            card.setClipToOutline(true);
            card.setPadding(dp(2), dp(2), dp(2), dp(2));
            focusable(card, "app" + pkg, 0x14FFFFFF, () -> openPackage(pkg));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = apps.getChildCount() == 0 ? 0 : dp(8);
            apps.addView(card, p);
        }
    }

    // ---------------------------------------------------------------- inputs

    private void buildInputs() {
        inputs.removeAllViews();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        List<TvInputInfo> list = new ArrayList<>();
        if (tim != null) for (TvInputInfo t : tim.getTvInputList()) {
            if (t.isPassthroughInput() && !t.isHidden(this)) list.add(t);
        }
        Collections.sort(list, (x, y) -> inputLabel(x).compareToIgnoreCase(inputLabel(y)));
        for (TvInputInfo t : list) {
            pill("⇥  " + inputLabel(t), "in" + t.getId(), () -> launch(new Intent(Intent.ACTION_VIEW,
                    TvContract.buildChannelUriForPassthroughInput(t.getId()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }
        View space = new View(this);
        inputs.addView(space, new LinearLayout.LayoutParams(0, 1, 1f));
        String old = getString(R.string.old_home_package);
        if (installed(old)) pill("▦  Wszystkie aplikacje", "old", () -> openPackage(old));
        pill("⚙  Ustawienia", "set", () -> launch(new Intent(Settings.ACTION_SETTINGS)));
    }

    private void pill(String label, String tag, Runnable action) {
        TextView p = text(11, Color.WHITE, false);
        p.setText(label);
        p.setSingleLine(true);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(14), 0, dp(14), 0);
        focusable(p, tag, 0x1FFFFFFF, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
        lp.rightMargin = dp(8);
        inputs.addView(p, lp);
    }

    private String inputLabel(TvInputInfo t) {
        CharSequence c = t.loadCustomLabel(this);
        if (c == null || c.length() == 0) c = t.loadLabel(this);
        return String.valueOf(c);
    }

    // ---------------------------------------------------------------- helpers

    private void focusable(View v, String tag, int color, Runnable action) {
        v.setTag(tag);
        v.setFocusable(true);
        v.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(color);
        v.setBackground(bg);
        v.setOnClickListener(x -> action.run());
        v.setOnFocusChangeListener((x, has) -> {
            bg.setStroke(has ? dp(2) : 0, Color.WHITE);
            bg.setColor(has ? 0x40FFFFFF : color);
        });
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void openPackage(String pkg) {
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) launch(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private boolean launch(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
