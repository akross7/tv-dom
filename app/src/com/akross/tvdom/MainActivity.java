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
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Home screen, top to bottom: seven day calendar, lights, readings, apps, TV inputs.
 * Data is pushed in by Home Assistant (see DataReceiver). The only network call is the light
 * toggle, sent to the address Home Assistant supplies.
 */
public class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final Locale PL = new Locale("pl", "PL");
    private static final int MAX_PER_DAY = 6;

    private TextView date, clock, status;
    private LinearLayout days, lights, tiles, apps, inputs;
    private SharedPreferences prefs;
    private boolean allInputs;
    private JSONObject data = new JSONObject();
    private View homeView;
    private LinearLayout listsRoot;
    private boolean showingLists;
    private LinearLayout calRoot;
    private boolean showingCal;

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
        FrameLayout frame = new FrameLayout(this);
        homeView = buildUi();
        frame.addView(homeView, new FrameLayout.LayoutParams(-1, -1));
        listsRoot = column();
        listsRoot.setVisibility(View.GONE);
        listsRoot.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF141B2E, 0xFF0B0F1A, 0xFF06080F}));
        listsRoot.setPadding(dp(40), dp(24), dp(40), dp(24));
        frame.addView(listsRoot, new FrameLayout.LayoutParams(-1, -1));
        calRoot = column();
        calRoot.setVisibility(View.GONE);
        calRoot.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF141B2E, 0xFF0B0F1A, 0xFF06080F}));
        calRoot.setPadding(dp(40), dp(24), dp(40), dp(24));
        frame.addView(calRoot, new FrameLayout.LayoutParams(-1, -1));
        dimmer = new View(this);
        dimmer.setBackgroundColor(Color.BLACK);
        dimmer.setFocusable(false);
        dimmer.setClickable(false);
        frame.addView(dimmer, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        applyDim();
    }

    /** Dims only this home screen (other apps are untouched), depending on the hour. */
    private View dimmer;
    private void applyDim() {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        float a = (h >= 21 || h < 5) ? 0.5f : h < 9 ? 0.35f : h < 17 ? 0.1f : 0.3f;
        if (dimmer != null) dimmer.setAlpha(a);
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
        allInputs = false;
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
    public void onBackPressed() {
        if (showingLists) hideLists();
        else if (showingCal) hideCal();
        /* otherwise a home screen has nowhere to go back to */
    }

    @Override
    public boolean onKeyDown(int code, android.view.KeyEvent ev) {
        if (code == android.view.KeyEvent.KEYCODE_MENU) {
            if (showingCal) hideCal(); else showCal();
            return true;
        }
        return super.onKeyDown(code, ev);
    }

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
        clock = text(36, Color.WHITE, true);
        clock.setPadding(dp(18), 0, dp(24), 0);
        header.addView(clock);
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(40)));

        days = new LinearLayout(this);
        root.addView(days, rowParams(0, 1f));
        lights = new LinearLayout(this);
        root.addView(lights, rowParams(dp(64), 0));
        tiles = new LinearLayout(this);
        root.addView(tiles, rowParams(dp(62), 0));
        apps = new LinearLayout(this);
        apps.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(apps, rowParams(dp(100), 0));
        inputs = new LinearLayout(this);
        inputs.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(inputs, rowParams(dp(30), 0));
        return root;
    }

    private LinearLayout.LayoutParams rowParams(int height, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height, weight);
        p.topMargin = dp(8);
        return p;
    }

    private void render() {
        applyDim();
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
        buildLights();
        buildTiles();
        if (showingLists) buildLists();
        if (showingCal) buildCal();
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

        for (int n = 0; n < 4; n++) {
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
            if (!calVisible()) {
                if (n == 0) {
                    TextView hid = text(12, 0x99FFFFFF, false);
                    hid.setText("🔒  Kalendarz ukryty\nwg harmonogramu");
                    hid.setPadding(0, dp(6), 0, 0);
                    col.addView(hid);
                }
                all = new ArrayList<>();
            }
            for (Event e : all) {
                boolean overlaps = e.start < to && (e.end > from || e.start >= from);
                if (overlaps) mine.add(e);
            }
            // today: when crowded, drop the oldest finished events first
            while (n == 0 && mine.size() > MAX_PER_DAY && !mine.get(0).allDay && mine.get(0).end <= now) mine.remove(0);
            int lines = mine.size() <= 2 ? 3 : 2;
            int shown = mine.size() > MAX_PER_DAY ? MAX_PER_DAY - 1 : mine.size();
            for (int i = 0; i < shown; i++) {
                Event e = mine.get(i);
                boolean done = n == 0 && !e.allDay && e.end <= now;
                TextView time = text(9, done ? 0x668AB4FF : 0xFF8AB4FF, true);
                time.setText(e.allDay ? "cały dzień" : hm.format(new Date(e.start)) + "–" + hm.format(new Date(e.end)));
                time.setPadding(0, dp(3), 0, 0);
                col.addView(time);
                TextView title = text(11, done ? 0x73FFFFFF : 0xF2FFFFFF, false);
                title.setText(e.title);
                title.setMaxLines(lines);
                title.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(title);
            }
            if (mine.size() > shown) {
                TextView more = text(12, 0x99FFFFFF, false);
                more.setText("+ " + (mine.size() - shown) + " więcej");
                more.setPadding(0, dp(4), 0, 0);
                col.addView(more);
            }
            focusable(col, "day" + n, n == 0 ? 0x2E8AB4FF : 0x14FFFFFF, n == 0 ? 0x558AB4FF : 0x1F8AB4FF, () -> openPanel("kalendarz"));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = n == 0 ? 0 : dp(6);
            days.addView(col, p);
            day = next;
        }
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -1, 2f);
        wp.leftMargin = dp(6);
        days.addView(buildWeather(), wp);
    }

    // ---------------------------------------------------------------- weather

    private static String weatherIcon(String c) {
        switch (c) {
            case "sunny": return "\u2600\uFE0F";
            case "clear-night": return "\uD83C\uDF19";
            case "partlycloudy": return "\u26C5";
            case "cloudy": return "\u2601\uFE0F";
            case "rainy": return "\uD83C\uDF27\uFE0F";
            case "pouring": return "\uD83C\uDF27\uFE0F";
            case "snowy": return "\uD83C\uDF28\uFE0F";
            case "snowy-rainy": return "\uD83C\uDF28\uFE0F";
            case "fog": return "\uD83C\uDF2B\uFE0F";
            case "windy": case "windy-variant": return "\uD83D\uDCA8";
            case "lightning": case "lightning-rainy": return "\u26C8\uFE0F";
            case "hail": return "\uD83C\uDF28\uFE0F";
            default: return "\uD83C\uDF21\uFE0F";
        }
    }

    private View buildWeather() {
        LinearLayout box = new LinearLayout(this);
        GradientDrawable wbg = card(0xFF16304F, false);
        wbg.setStroke(dp(1), 0x4064B5FF);
        box.setBackground(wbg);
        box.setPadding(dp(6), dp(5), dp(6), dp(5));
        JSONArray a = data.optJSONArray("weather");
        String[] names = {"Dziś", "Jutro", "Pojutrze"};
        for (int i = 0; a != null && i < a.length() && i < 3; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            LinearLayout col = column();
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView head = text(13, i == 0 ? 0xFF8AB4FF : Color.WHITE, true);
            head.setText(o.optString("d", names[i]));
            col.addView(head);
            TextView icon = text(34, Color.WHITE, false);
            icon.setText(weatherIcon(o.optString("c")));
            icon.setIncludeFontPadding(false);
            icon.setGravity(Gravity.CENTER);
            col.addView(icon, new LinearLayout.LayoutParams(-1, dp(50)));
            TextView hi = text(24, Color.WHITE, true);
            hi.setText(o.optString("hi"));
            hi.setSingleLine(true);
            hi.setIncludeFontPadding(false);
            hi.setGravity(Gravity.CENTER);
            col.addView(hi, new LinearLayout.LayoutParams(-1, dp(30)));
            TextView lo = text(13, 0xFF8AB4FF, false);
            lo.setText(o.optString("lo"));
            lo.setSingleLine(true);
            lo.setGravity(Gravity.CENTER);
            col.addView(lo, new LinearLayout.LayoutParams(-1, dp(20)));
            TextView rain = text(12, o.optBoolean("w") ? 0xFF64B5FF : 0x99FFFFFF, false);
            rain.setText(o.optString("p"));
            rain.setGravity(Gravity.CENTER);
            rain.setPadding(0, dp(4), 0, 0);
            col.addView(rain);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            box.addView(col, lp);
        }
        if (a == null || a.length() == 0) {
            TextView none = text(12, 0x99FFFFFF, false);
            none.setText("Brak prognozy");
            box.addView(none);
        }
        return box;
    }

    // ---------------------------------------------------------------- lights

    private void buildLights() {
        lights.removeAllViews();
        JSONArray a = data.optJSONArray("lights");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            boolean on = o.optBoolean("on");
            LinearLayout t = column();
            t.setGravity(Gravity.CENTER);
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_bulb);
            icon.setColorFilter(on ? 0xFFFFC83D : 0x66FFFFFF);
            t.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView name = text(11, on ? 0xFFFFE3A1 : 0xB3FFFFFF, on);
            name.setText(o.optString("n"));
            name.setSingleLine(true);
            name.setGravity(Gravity.CENTER);
            t.addView(name);
            String id = o.optString("id");
            focusable(t, "light" + id, on ? 0x40FFB300 : 0x1FFFFFFF, on ? 0x66FFB300 : 0, () -> toggle(id));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = i == 0 ? 0 : dp(8);
            lights.addView(t, p);
        }
    }

    /** Asks Home Assistant to toggle a light; without an address it opens the dashboard instead. */
    private void toggle(String id) {
        String hook = data.optString("hook");
        if (hook.isEmpty()) {
            openPanel("dom");
            return;
        }
        showToggled(id);
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(hook).openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(4000);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(new JSONObject().put("e", id).toString().getBytes(StandardCharsets.UTF_8));
                }
                if (c.getResponseCode() >= 300) throw new java.io.IOException("HTTP " + c.getResponseCode());
                c.disconnect();
            } catch (Exception e) {
                runOnUiThread(() -> {
                    showToggled(id);
                    Toast.makeText(this, "Nie udało się połączyć z domem", Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    /** Flips the stored state so the button reacts at once; the next push from home corrects it. */
    private void showToggled(String id) {
        try {
            JSONArray a = data.getJSONArray("lights");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (id.equals(o.optString("id"))) o.put("on", !o.optBoolean("on"));
            }
            prefs.edit().putString("json", data.toString()).apply();
            render();
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- readings

    /** Icon, accent colour and dark tint for each kind of reading. */
    private int[] look(String kind) {
        switch (kind) {
            case "temp": return new int[]{R.drawable.ic_temp, 0xFF4DD0E1, 0xFF0E4A5C};
            case "room": return new int[]{R.drawable.ic_sofa, 0xFFFF9E6B, 0xFF5A2E1F};
            case "water": return new int[]{R.drawable.ic_water, 0xFF64B5FF, 0xFF143C6E};
            case "washer": return new int[]{R.drawable.ic_washer, 0xFF80DEEA, 0xFF124A5A};
            case "power": return new int[]{R.drawable.ic_power, 0xFFFFD54F, 0xFF574312};
            default: return new int[]{R.drawable.ic_home, 0xFF81C784, 0xFF1F4527};
        }
    }

    private GradientDrawable card(int tint, boolean focused) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{tint, 0xFF111726});
        g.setCornerRadius(dp(16));
        g.setStroke(focused ? dp(3) : dp(1), focused ? Color.WHITE : 0x22FFFFFF);
        return g;
    }

    private void buildTiles() {
        tiles.removeAllViews();
        JSONArray a = data.optJSONArray("tiles");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            int[] look = look(o.optString("i"));
            LinearLayout t = new LinearLayout(this);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(14), 0, dp(10), 0);

            ImageView image = new ImageView(this);
            image.setImageResource(look[0]);
            image.setColorFilter(look[1]);
            image.setPadding(dp(8), dp(8), dp(8), dp(8));
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor((look[1] & 0x00FFFFFF) | 0x33000000);
            image.setBackground(circle);
            t.addView(image, new LinearLayout.LayoutParams(dp(40), dp(40)));

            LinearLayout words = column();
            words.setPadding(dp(12), 0, 0, 0);
            TextView label = text(11, look[1], true);
            label.setText(o.optString("l"));
            TextView value = text(18, Color.WHITE, true);
            value.setText(o.optString("v"));
            value.setSingleLine(true);
            TextView more = text(10, 0xB3FFFFFF, false);
            more.setText(o.optString("s"));
            more.setSingleLine(true);
            more.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(label);
            words.addView(value);
            words.addView(more);
            t.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));

            String path = o.optString("p", "dom");
            focusable(t, "tile" + i, 0, () -> openPanel(path));
            t.setBackground(card(look[2], false));
            t.setOnFocusChangeListener((x, has) -> x.setBackground(card(look[2], has)));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = i == 0 ? 0 : dp(10);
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

    /** Apps shown as their own square icon instead of the wide banner. */
    private boolean iconOnly(String pkg) {
        for (String p : getResources().getStringArray(R.array.icon_apps)) if (p.equals(pkg)) return true;
        return false;
    }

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
                if (!iconOnly(pkg)) {
                    if (li != null && li.getComponent() != null) art = pm.getActivityBanner(li.getComponent());
                    if (art == null) art = pm.getApplicationBanner(pkg);
                }
                banner = art != null;
                if (art == null) art = pm.getApplicationIcon(pkg);
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
            } catch (PackageManager.NameNotFoundException ignored) { }
            FrameLayout card = new FrameLayout(this);
            card.setContentDescription(label);
            ImageView img = new ImageView(this);
            img.setImageDrawable(art);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setAdjustViewBounds(true);
            final int radius = dp(banner ? 8 : 14);
            img.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                }
            });
            img.setClipToOutline(true);
            FrameLayout.LayoutParams ip = banner
                    ? new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER)
                    : new FrameLayout.LayoutParams(-2, -1, Gravity.CENTER);
            card.addView(img, ip);
            card.setPadding(dp(8), dp(8), dp(8), dp(8));
            focusable(card, "app" + pkg, 0x26FFFFFF, 0x1FBFA2FF, () -> openPackage(pkg));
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

        // The main input is always visible; the others unfold on request.
        String main = getString(R.string.main_input);
        TvInputInfo first = null;
        for (TvInputInfo t : list) if (t.getId().endsWith(main)) first = t;
        if (first != null) {
            list.remove(first);
            String name = inputLabel(first);
            String prefix = getString(R.string.main_input_name);
            inputPill(first, name.startsWith(prefix) ? name : prefix + " · " + name, 0x598AB4FF);
        }
        if (first != null && !list.isEmpty()) {
            pill(allInputs ? "Zwiń  ◂" : "Pozostałe wejścia  ▸", "more", () -> {
                allInputs = !allInputs;
                buildInputs();
                View v = inputs.findViewWithTag("more");
                if (v != null) v.requestFocus();
            });
        }
        if (first == null || allInputs) for (TvInputInfo t : list) inputPill(t, inputLabel(t), 0x1FFFFFFF);
        View space = new View(this);
        inputs.addView(space, new LinearLayout.LayoutParams(0, 1, 1f));
        String old = getString(R.string.old_home_package);
        if (installed(old)) pill("▦  Wszystkie aplikacje", "old", () -> openPackage(old));
        pill("☰  Listy", "lists", this::showLists);
        pill("🗓  Kalendarz", "calset", this::showCal);
        pill("⚙  Ustawienia", "set", () -> launch(new Intent(Settings.ACTION_SETTINGS)));
    }

    private void inputPill(TvInputInfo t, String label, int color) {
        pill("⇥  " + label, "in" + t.getId(), () -> launch(new Intent(Intent.ACTION_VIEW,
                TvContract.buildChannelUriForPassthroughInput(t.getId()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)), color);
    }

    private void pill(String label, String tag, Runnable action) {
        pill(label, tag, action, 0x1FFFFFFF);
    }

    private void pill(String label, String tag, Runnable action, int color) {
        TextView p = text(11, Color.WHITE, false);
        p.setText(label);
        p.setSingleLine(true);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(14), 0, dp(14), 0);
        focusable(p, tag, color, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
        lp.rightMargin = dp(8);
        inputs.addView(p, lp);
    }

    private String inputLabel(TvInputInfo t) {
        CharSequence c = t.loadCustomLabel(this);
        if (c == null || c.length() == 0) c = t.loadLabel(this);
        String s = String.valueOf(c);
        int cut = s.indexOf('&');
        return cut > 0 ? s.substring(0, cut) : s;
    }

    // ---------------------------------------------------------------- lists screen

    private void showLists() {
        showingLists = true;
        homeView.setVisibility(View.GONE);
        listsRoot.setVisibility(View.VISIBLE);
        buildLists();
    }

    private void hideLists() {
        showingLists = false;
        listsRoot.setVisibility(View.GONE);
        homeView.setVisibility(View.VISIBLE);
        View v = inputs.findViewWithTag("lists");
        if (v != null) v.requestFocus();
    }

    /** Second screen: big, readable lists pushed by Home Assistant ("lists" in the JSON). */
    private void buildLists() {
        listsRoot.removeAllViews();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(30, Color.WHITE, true);
        title.setText("Listy");
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView back = text(16, Color.WHITE, false);
        back.setText("◂  Wróć");
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(22), 0, dp(22), 0);
        focusable(back, "listsback", 0x1FFFFFFF, this::hideLists);
        top.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));
        listsRoot.addView(top, new LinearLayout.LayoutParams(-1, dp(50)));

        LinearLayout cols = new LinearLayout(this);
        listsRoot.addView(cols, rowParams(0, 1f));
        JSONArray a = data.optJSONArray("lists");
        int[] tint = {0xFF1F4527, 0xFF143C6E, 0xFF5A2E1F};
        int[] accent = {0xFF81C784, 0xFF64B5FF, 0xFFFF9E6B};
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject l = a.optJSONObject(i);
            if (l == null) continue;
            LinearLayout col = column();
            col.setPadding(dp(22), dp(16), dp(22), dp(16));
            col.setBackground(card(tint[i % 3], false));
            TextView h = text(22, accent[i % 3], true);
            h.setText(l.optString("n"));
            h.setPadding(0, 0, 0, dp(10));
            col.addView(h);
            JSONArray items = l.optJSONArray("items");
            int shown = 0;
            for (int k = 0; items != null && k < items.length() && shown < 12; k++) {
                JSONObject it = items.optJSONObject(k);
                if (it == null) continue;
                boolean done = it.optBoolean("d");
                TextView t = text(22, done ? 0x80FFFFFF : Color.WHITE, false);
                t.setText((done ? "✓  " : "•  ") + it.optString("t"));
                if (done) t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
                t.setPadding(0, dp(3), 0, dp(3));
                col.addView(t);
                shown++;
            }
            if (shown == 0) {
                TextView e = text(20, 0x99FFFFFF, false);
                e.setText("Pusto");
                col.addView(e);
            } else if (items != null && items.length() > shown) {
                TextView m = text(16, 0x99FFFFFF, false);
                m.setText("… i " + (items.length() - shown) + " więcej");
                col.addView(m);
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = i == 0 ? 0 : dp(16);
            cols.addView(col, p);
        }
        if (a == null || a.length() == 0) {
            TextView e = text(22, 0x99FFFFFF, false);
            e.setText("Czekam na listy z Home Assistanta");
            cols.addView(e);
        }
        View b = listsRoot.findViewWithTag("listsback");
        if (b != null && getCurrentFocus() == null) b.requestFocus();
    }

    // ---------------------------------------------------------------- calendar schedule

    private static String hhmm(int m) {
        return String.format(Locale.US, "%02d:%02d", (m / 60) % 24, m % 60);
    }

    /** False only while the schedule is on and the clock is outside the "show from - to" window. */
    private boolean calVisible() {
        if (!prefs.getBoolean("cs_on", false)) return true;
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int from = prefs.getInt("cs_from", 6 * 60);
        int to = prefs.getInt("cs_to", 22 * 60);
        if (from == to) return true;
        return from < to ? (m >= from && m < to) : (m >= from || m < to);
    }

    private void showCal() {
        showingCal = true;
        showingLists = false;
        homeView.setVisibility(View.GONE);
        listsRoot.setVisibility(View.GONE);
        calRoot.setVisibility(View.VISIBLE);
        buildCal();
    }

    private void hideCal() {
        showingCal = false;
        calRoot.setVisibility(View.GONE);
        homeView.setVisibility(View.VISIBLE);
        View v = inputs.findViewWithTag("calset");
        if (v != null) v.requestFocus();
    }

    private void stepTime(String key, int def, int delta) {
        int v = prefs.getInt(key, def) + delta;
        v = ((v % 1440) + 1440) % 1440;
        prefs.edit().putInt(key, v).apply();
        buildCal();
        View f = calRoot.findViewWithTag(delta > 0 ? key + "+" : key + "-");
        if (f != null) f.requestFocus();
        render();
    }

    private void timeRow(String label, String key, int def) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = text(22, Color.WHITE, false);
        l.setText(label);
        row.addView(l, new LinearLayout.LayoutParams(dp(220), -2));
        TextView minus = text(26, Color.WHITE, true);
        minus.setText("−");
        minus.setGravity(Gravity.CENTER);
        focusable(minus, key + "-", 0x1FFFFFFF, () -> stepTime(key, def, -15));
        row.addView(minus, new LinearLayout.LayoutParams(dp(64), dp(52)));
        TextView val = text(30, 0xFF8AB4FF, true);
        val.setText(hhmm(prefs.getInt(key, def)));
        val.setGravity(Gravity.CENTER);
        row.addView(val, new LinearLayout.LayoutParams(dp(130), -2));
        TextView plus = text(26, Color.WHITE, true);
        plus.setText("+");
        plus.setGravity(Gravity.CENTER);
        focusable(plus, key + "+", 0x1FFFFFFF, () -> stepTime(key, def, 15));
        row.addView(plus, new LinearLayout.LayoutParams(dp(64), dp(52)));
        calRoot.addView(row, rowParams(dp(56), 0));
    }

    /** Remote-friendly settings window: when the calendar is shown on the TV. */
    private void buildCal() {
        calRoot.removeAllViews();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(30, Color.WHITE, true);
        title.setText("Kalendarz – harmonogram");
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView back = text(16, Color.WHITE, false);
        back.setText("◂  Wróć");
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(22), 0, dp(22), 0);
        focusable(back, "calback", 0x1FFFFFFF, this::hideCal);
        top.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));
        calRoot.addView(top, new LinearLayout.LayoutParams(-1, dp(50)));

        boolean on = prefs.getBoolean("cs_on", false);
        TextView sw = text(22, Color.WHITE, true);
        sw.setText(on ? "Harmonogram:  WŁĄCZONY  ✓" : "Harmonogram:  wyłączony  (kalendarz widoczny cały czas)");
        sw.setGravity(Gravity.CENTER_VERTICAL);
        sw.setPadding(dp(22), 0, dp(22), 0);
        focusable(sw, "cson", on ? 0x402E7D32 : 0x1FFFFFFF, () -> {
            prefs.edit().putBoolean("cs_on", !prefs.getBoolean("cs_on", false)).apply();
            buildCal();
            View f = calRoot.findViewWithTag("cson");
            if (f != null) f.requestFocus();
            render();
        });
        calRoot.addView(sw, rowParams(dp(56), 0));

        TextView hint = text(16, 0x99FFFFFF, false);
        hint.setText("Kalendarz jest widoczny tylko w tych godzinach, poza nimi ekran ukrywa wydarzenia.");
        hint.setPadding(0, dp(16), 0, dp(8));
        calRoot.addView(hint);

        timeRow("Pokaż od", "cs_from", 6 * 60);
        timeRow("Ukryj od", "cs_to", 22 * 60);

        TextView st = text(20, calVisible() ? 0xFF81C784 : 0xFFFF9E6B, true);
        st.setText(calVisible() ? "Teraz: kalendarz widoczny" : "Teraz: kalendarz ukryty");
        st.setPadding(0, dp(22), 0, 0);
        calRoot.addView(st);

        TextView tip = text(14, 0x80FFFFFF, false);
        tip.setText("Krok 15 min. Przycisk Menu na pilocie otwiera i zamyka to okno.");
        tip.setPadding(0, dp(8), 0, 0);
        calRoot.addView(tip);
        if (getCurrentFocus() == null || getCurrentFocus().getParent() == null) {
            View b = calRoot.findViewWithTag("cson");
            if (b != null) b.requestFocus();
        }
    }

    // ---------------------------------------------------------------- helpers

    private void focusable(View v, String tag, int color, Runnable action) {
        focusable(v, tag, color, 0, action);
    }

    /** Same, with a thematic outline colour (0 = none) kept while not focused. */
    private void focusable(View v, String tag, int color, int outline, Runnable action) {
        v.setTag(tag);
        v.setFocusable(true);
        v.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(color);
        if (outline != 0) bg.setStroke(dp(1), outline);
        v.setBackground(bg);
        v.setOnClickListener(x -> action.run());
        v.setOnFocusChangeListener((x, has) -> {
            if (has) bg.setStroke(dp(2), Color.WHITE);
            else if (outline != 0) bg.setStroke(dp(1), outline);
            else bg.setStroke(0, Color.WHITE);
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
