package com.minimal.tvlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.view.View;

import java.util.Calendar;
import java.util.Date;

/**
 * The launcher follows the real sun over Riga. By day it looks as it always does. From sunset
 * a warm, dim veil comes over it, deeper late at night, and lifts again at dawn.
 *
 * It's one view laid over the whole launcher, so it works the same for all of them; each
 * launcher has its own strength (the Fireplace and Apartment are evening scenes already).
 */
final class DayArc extends View {

    private static final int WARM = 0x2A1200;            // the colour of the veil: deep amber
    private static final float EVENING_ALPHA = 0.22f;
    private static final float LATE_ALPHA = 0.40f;

    private float strength = 1f;     // per launcher
    private float veil;              // 0..1 of the warm veil, from the clock

    DayArc(Context context) {
        super(context);
        setFocusable(false);
        setClickable(false);
        setWillNotDraw(false);
    }

    void setStrength(float s) {
        strength = s;
        invalidate();
    }

    /** Call every minute: works out the veil for this time of day. */
    void update(Context context) {
        veil = enabled(context) ? veil(new Date()) : 0;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float a = veil * LATE_ALPHA * strength;   // veil is 0..1 of the late-night veil
        if (a > 0.001f) {
            canvas.drawColor(((int) (a * 255) << 24) | WARM);
        }
    }

    // ---- The sun and the clock ----

    static boolean enabled(Context context) {
        return prefs(context).getBoolean("day_arc", true);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    /** True after sunset (and before sunrise). */
    static boolean dark(Date when) {
        return dusk(when) > 0.5f;
    }

    // 0 by day; 1 once the sun is 6° below the horizon (the end of civil twilight).
    private static float dusk(Date when) {
        float alt = Sky.at(when, null).sunAlt;
        float t = Math.max(0, Math.min(1, (0.03f - alt) / (0.03f + 0.105f)));
        return t * t * (3 - 2 * t);
    }

    // 0..1 between 22:30 and 23:30, staying up until 05:00 and gone by 06:00.
    private static float lateness(Date when) {
        Calendar c = Calendar.getInstance();
        c.setTime(when);
        float h = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f;
        if (h >= 22.5f) {
            return Math.min(1, h - 22.5f);
        }
        if (h < 5) {
            return 1;
        }
        if (h < 6) {
            return 6 - h;
        }
        return 0;
    }

    /** The veil's opacity, 0..1 of the full late-night veil. */
    static float veil(Date when) {
        float d = dusk(when);
        float alpha = d * (EVENING_ALPHA + (LATE_ALPHA - EVENING_ALPHA) * lateness(when));
        return alpha / LATE_ALPHA;
    }
}
