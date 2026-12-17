package com.minimal.tvlauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Switching the TV to its HDMI 1 input, for the "HDMI 1" button at the end of every
 * launcher's app bar. Uses Android TV's standard way: the TV's input list says which input is
 * HDMI 1, and the TV's own player is asked to show it. If that doesn't work on this TV, it
 * opens the TV's input picker instead, and says so.
 */
final class Hdmi {

    static final String PACKAGE = "hdmi";      // marks the button among the apps
    static final String LABEL = "HDMI 1";

    private Hdmi() {
    }

    /** The button, as an entry in the app list. */
    static Apps.Entry entry() {
        Apps.Entry e = new Apps.Entry();
        e.component = new ComponentName(PACKAGE, "input1");
        e.category = PACKAGE;
        e.label = LABEL;
        return e;
    }

    static boolean isHdmi(Apps.Entry e) {
        return e != null && PACKAGE.equals(e.category);
    }

    /** Switches to HDMI 1; returns false (after saying so) if the TV wouldn't. */
    static boolean switchToHdmi1(Context context) {
        String input = hdmi1(context);
        if (input != null) {
            Uri uri = TvContract.buildChannelUriForPassthroughInput(input);
            if (Apps.start(context, new Intent(Intent.ACTION_VIEW, uri))) {
                return true;
            }
            // Some TVs only take it from their own Live TV app.
            for (String pkg : new String[] {"com.google.android.tv", "com.android.tv", "com.mitv.tvplayer",
                    "com.xiaomi.mitv.tvplayer", "com.mitv.livetv"}) {
                if (Apps.start(context, new Intent(Intent.ACTION_VIEW, uri).setPackage(pkg))) {
                    return true;
                }
            }
        }
        // Couldn't go there directly: open the TV's input picker.
        if (Apps.start(context, new Intent("android.settings.TV_INPUT_SETTINGS"))
                || Apps.start(context, new Intent("com.android.tv.action.VIEW_INPUTS"))) {
            Toast.makeText(context, "Choose HDMI 1 here", Toast.LENGTH_LONG).show();
            return true;
        }
        Toast.makeText(context, input == null ? "This TV didn't list an HDMI 1 input" : "This TV wouldn't switch to HDMI 1",
                Toast.LENGTH_LONG).show();
        return false;
    }

    // The id of the input called HDMI 1: by its label if one says so, otherwise the first of
    // the TV's HDMI ports in order (devices connected over HDMI-CEC are skipped).
    private static String hdmi1(Context context) {
        TvInputManager tv = (TvInputManager) context.getSystemService(Context.TV_INPUT_SERVICE);
        if (tv == null) {
            return null;
        }
        List<TvInputInfo> ports = new ArrayList<TvInputInfo>();
        try {
            for (TvInputInfo info : tv.getTvInputList()) {
                if (info.getType() == TvInputInfo.TYPE_HDMI && info.getParentId() == null) {
                    ports.add(info);
                }
            }
        } catch (Exception e) {
            return null;
        }
        for (TvInputInfo info : ports) {
            CharSequence label = info.loadLabel(context);
            String l = label == null ? "" : label.toString().toLowerCase(Locale.ROOT).replace(" ", "");
            if (l.matches("hdmi1(\\D.*)?")) {   // "HDMI 1", "HDMI1 (ARC)", not "HDMI 10"
                return info.getId();
            }
        }
        Collections.sort(ports, new Comparator<TvInputInfo>() {
            @Override
            public int compare(TvInputInfo a, TvInputInfo b) {
                return a.getId().compareTo(b.getId());
            }
        });
        return ports.isEmpty() ? null : ports.get(0).getId();
    }
}
