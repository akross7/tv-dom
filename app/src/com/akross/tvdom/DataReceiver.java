package com.akross.tvdom;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/** Stores the base64 JSON sent with: am broadcast -n com.akross.tvdom/.DataReceiver -e d BASE64 */
public class DataReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String d = i.getStringExtra("d");
        if (d == null) return;
        try {
            String json = new String(Base64.decode(d, Base64.DEFAULT), StandardCharsets.UTF_8);
            new JSONObject(json); // reject anything that does not parse
            c.getSharedPreferences("data", Context.MODE_PRIVATE).edit()
                    .putString("json", json)
                    .putLong("received", System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) { }
    }
}
