package com.minimal.tvlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Fireplace: your own videos, filling the screen and looping (a fire, a window, a fish tank,
 * whatever you like), uploaded on the phone page. The clock sits dim in the corner and the
 * apps stay out of the way: any button brings up the app strip, which fades again after a few
 * seconds. With the strip hidden, Left and Right switch to the previous or next video; the
 * menu and the phone page can pick one too. The choice is remembered. Videos play silently.
 */
class FireplaceTheme implements LauncherTheme {

    static final String VIDEOS_DIR = "videos";
    static final List<String> VIDEO_TYPES = Arrays.asList("mp4", "m4v", "mov", "mkv", "webm", "3gp");
    private static final long STRIP_SHOWN_MS = 10000;
    private static final int FG = PanelMenu.FG;
    private static final int MUTED = PanelMenu.MUTED;
    private static final int ACCENT = 0xFFE59A4F;
    private static final int ACCENT_INK = 0xFF1D1A15;

    private final MainActivity activity;
    private final Handler handler = new Handler();
    private SharedPreferences prefs;
    private Typeface medium;
    private VideoPlayerView video;
    private ImageView still;
    private TextView time;
    private TextView date;
    private TextView caption;      // the video's name, briefly, after switching
    private TextView empty;        // shown when there are no videos yet
    private LinearLayout strip;
    private LinearLayout appRow;
    private ImageView gear;
    private PanelMenu menu;
    private String playing = "";

    private final Runnable hideStrip = new Runnable() {
        @Override
        public void run() {
            if (menu.isOpen()) {
                handler.postDelayed(this, STRIP_SHOWN_MS);
                return;
            }
            strip.animate().alpha(0f).setDuration(600).withEndAction(new Runnable() {
                @Override
                public void run() {
                    strip.setVisibility(View.INVISIBLE);
                }
            }).start();
        }
    };

    private final Runnable hideCaption = new Runnable() {
        @Override
        public void run() {
            caption.animate().alpha(0f).setDuration(600).start();
        }
    };

    FireplaceTheme(MainActivity activity) {
        this.activity = activity;
    }

    private int dp(float v) {
        return PanelMenu.dp(activity, v);
    }

    // ---- The videos ----

    static File videosDir(Context context) {
        File root = context.getExternalFilesDir(null);
        return root == null ? null : new File(root, VIDEOS_DIR);
    }

    static boolean isVideo(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && !name.startsWith(".") && VIDEO_TYPES.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /** The uploaded videos, in name order. */
    static List<File> videos(Context context) {
        List<File> out = new ArrayList<File>();
        File dir = videosDir(context);
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                if (f.isFile() && isVideo(f.getName())) {
                    out.add(f);
                }
            }
        }
        return out;
    }

    /** A still from the video, made when it was uploaded (see RemoteServer). */
    static File still(File video) {
        return new File(video.getParentFile(), "." + video.getName() + ".jpg");
    }

    /** The chosen video's file name (or the first one), or null if there are none. */
    static String selected(Context context) {
        List<File> all = videos(context);
        if (all.isEmpty()) {
            return null;
        }
        String want = context.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("fireplace_video", "");
        for (File f : all) {
            if (f.getName().equals(want)) {
                return want;
            }
        }
        return all.get(0).getName();
    }

    static void select(Context context, String name) {
        context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("fireplace_video", name).apply();
    }

    // Plays the chosen video (or shows how to add one), with its still until the first frame.
    private void play(boolean announce) {
        String name = selected(activity);
        empty.setVisibility(name == null ? View.VISIBLE : View.GONE);
        if (name == null) {
            String url = Remote.url();
            empty.setText("No videos yet.\nUpload your own on the phone page"
                    + (url == null ? "." : ":\n" + url.replace("http://", "")));
            still.setImageDrawable(null);
            playing = "";
            return;
        }
        if (name.equals(playing)) {
            return;
        }
        playing = name;
        File file = new File(videosDir(activity), name);
        try {
            still.setImageBitmap(BitmapFactory.decodeFile(still(file).getPath()));
        } catch (Throwable e) {
            still.setImageDrawable(null);
        }
        still.animate().cancel();
        still.setAlpha(1f);
        video.setPath(file.getPath());
        if (announce) {
            caption.setText(title(name));
            caption.animate().cancel();
            caption.setAlpha(1f);
            handler.removeCallbacks(hideCaption);
            handler.postDelayed(hideCaption, 2500);
        }
    }

    // "living_room-fire.mp4" → "living room fire"
    private static String title(String file) {
        int dot = file.lastIndexOf('.');
        return (dot > 0 ? file.substring(0, dot) : file).replaceAll("[_-]+", " ").trim();
    }

    private void step(int by) {
        List<File> all = videos(activity);
        if (all.size() < 2) {
            return;
        }
        int at = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getName().equals(playing)) {
                at = i;
            }
        }
        select(activity, all.get(((at + by) % all.size() + all.size()) % all.size()).getName());
        play(true);
    }

    /** Videos were uploaded, deleted or chosen on the phone. */
    void refreshVideos() {
        play(true);
    }

    // ---- LauncherTheme ----

    @Override
    public View createView() {
        prefs = activity.getSharedPreferences("launcher", Context.MODE_PRIVATE);
        Typeface light = Typeface.createFromAsset(activity.getAssets(), "fonts/HankenGrotesk-300.ttf");
        medium = Typeface.createFromAsset(activity.getAssets(), "fonts/HankenGrotesk-500.ttf");

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(0xFF000000);
        video = new VideoPlayerView(activity, new VideoPlayerView.Listener() {
            @Override
            public void onStarted() {
                still.animate().alpha(0f).setDuration(400).start();   // the video is moving now
                empty.setVisibility(View.GONE);
            }

            @Override
            public void onError(String why) {
                // Say why, instead of a black screen; Left/Right can still try another video.
                empty.setText("Can't play \u201c" + title(playing) + "\u201d: " + why + ".\n"
                        + "MP4 with H.264 video, 1080p or smaller, plays on almost every TV."
                        + (videos(activity).size() > 1 ? "\nPress Left or Right for another video." : ""));
                empty.setVisibility(View.VISIBLE);
            }
        });
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));
        still = new ImageView(activity);
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(still, new FrameLayout.LayoutParams(-1, -1));

        empty = PanelMenu.text(activity, medium, 20, MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setSingleLine(false);
        empty.setLineSpacing(dp(6), 1f);
        root.addView(empty, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        // The clock, dim in the corner.
        LinearLayout clock = new LinearLayout(activity);
        clock.setOrientation(LinearLayout.VERTICAL);
        clock.setAlpha(0.55f);
        time = PanelMenu.text(activity, light, 64, FG);
        time.setIncludeFontPadding(false);
        date = PanelMenu.text(activity, medium, 13, FG);
        date.setLetterSpacing(0.14f);
        date.setAllCaps(true);
        clock.addView(time);
        LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(-2, -2);
        dateParams.topMargin = dp(6);
        dateParams.leftMargin = dp(3);
        clock.addView(date, dateParams);
        for (TextView t : new TextView[] {time, date}) {
            t.setShadowLayer(dp(6), 0, dp(1), 0xCC000000);
        }
        FrameLayout.LayoutParams clockParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        clockParams.setMargins(dp(36), dp(30), 0, 0);
        root.addView(clock, clockParams);

        // The video's name, for a moment after switching.
        caption = PanelMenu.text(activity, medium, 16, FG);
        caption.setShadowLayer(dp(6), 0, dp(1), 0xCC000000);
        caption.setAlpha(0f);
        FrameLayout.LayoutParams capParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        capParams.setMargins(0, dp(36), dp(40), 0);
        root.addView(caption, capParams);

        // The apps, on a dark strip that only shows when the remote is used.
        strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(10), dp(8), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC120D0A);
        bg.setCornerRadius(dp(999));
        bg.setStroke(dp(1), 0x1FFFFFFF);
        strip.setBackground(bg);
        appRow = new LinearLayout(activity);
        appRow.setOrientation(LinearLayout.HORIZONTAL);
        strip.addView(appRow, new LinearLayout.LayoutParams(0, -2, 1));
        gear = new ImageView(activity);
        gear.setImageResource(R.drawable.ic_gear);
        gear.setImageTintList(PanelMenu.focusColors(ACCENT_INK, MUTED));
        gear.setBackground(PanelMenu.pill(activity, ACCENT, 0));
        gear.setPadding(dp(11), dp(11), dp(11), dp(11));
        gear.setFocusable(true);
        gear.setContentDescription("Settings");
        gear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettingsMenu();
            }
        });
        strip.addView(gear, new LinearLayout.LayoutParams(dp(46), dp(46)));
        FrameLayout.LayoutParams stripParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        stripParams.setMargins(dp(32), 0, dp(32), dp(28));
        root.addView(strip, stripParams);
        strip.setVisibility(View.INVISIBLE);
        strip.setAlpha(0f);
        root.getViewTreeObserver().addOnGlobalFocusChangeListener(new ViewTreeObserver.OnGlobalFocusChangeListener() {
            @Override
            public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                if (strip.getVisibility() == View.VISIBLE) {
                    handler.removeCallbacks(hideStrip);
                    handler.postDelayed(hideStrip, STRIP_SHOWN_MS);
                }
            }
        });

        menu = new PanelMenu(activity, medium, strip, new PanelMenu.OnClose() {
            @Override
            public void onClose() {
                gear.requestFocus();
            }
        });
        menu.setColors(ACCENT, ACCENT_INK);
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(dp(300), -2, Gravity.BOTTOM | Gravity.END);
        menuParams.setMargins(0, dp(24), dp(44), dp(100));
        root.addView(menu.view, menuParams);

        play(false);
        return root;
    }

    @Override
    public void setApps(List<Apps.Entry> apps) {
        appRow.removeAllViews();
        for (final Apps.Entry app : apps) {
            TextView item = PanelMenu.text(activity, medium, 18, 0);
            item.setText(app.label);
            item.setTextColor(PanelMenu.focusColors(ACCENT_INK, FG));
            item.setBackground(PanelMenu.pill(activity, ACCENT, 0));
            item.setPadding(dp(20), dp(10), dp(20), dp(11));
            item.setFocusable(true);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Apps.launch(activity, app);
                }
            });
            item.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    return Apps.openAppInfo(activity, app);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            appRow.addView(item, lp);
        }
    }

    @Override
    public void onTimeChanged() {
        Date now = new Date();
        time.setText(DateFormat.format(DateFormat.is24HourFormat(activity) ? "HH:mm" : "h:mm", now));
        date.setText(DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), now));
    }

    @Override
    public void onResume() {
        play(false);
        video.onResume();
    }

    @Override
    public void onPause() {
        handler.removeCallbacks(hideStrip);
        video.onPause();
    }

    @Override
    public void onHome() {
        menu.close();
        hideStripNow();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            showStrip();
            showSettingsMenu();
            return true;
        }
        if (strip.getVisibility() != View.VISIBLE && keyCode != KeyEvent.KEYCODE_BACK) {
            // With the strip hidden: Left/Right change the video, anything else brings up the apps.
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                step(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            }
            showStrip();
            return true;
        }
        return false;
    }

    @Override
    public boolean onBack() {
        if (menu.isOpen()) {
            menu.close();
            return true;
        }
        if (strip.getVisibility() == View.VISIBLE) {
            hideStripNow();
            return true;
        }
        return false;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(hideStrip);
        handler.removeCallbacks(hideCaption);
    }

    private void showStrip() {
        strip.animate().cancel();
        strip.setVisibility(View.VISIBLE);
        strip.animate().alpha(1f).setDuration(250).start();
        View first = appRow.getChildCount() > 0 ? appRow.getChildAt(0) : gear;
        first.requestFocus();
        handler.removeCallbacks(hideStrip);
        handler.postDelayed(hideStrip, STRIP_SHOWN_MS);
    }

    private void hideStripNow() {
        handler.removeCallbacks(hideStrip);
        strip.animate().cancel();
        strip.setAlpha(0f);
        strip.setVisibility(View.INVISIBLE);
    }

    private void showSettingsMenu() {
        menu.open("Settings");
        menu.add("TV settings", new Runnable() {
            @Override
            public void run() {
                menu.close();
                Apps.openSettings(activity);
            }
        });
        menu.add("Edit apps", new Runnable() {
            @Override
            public void run() {
                menu.close();
                activity.editApps();
            }
        });
        if (videos(activity).size() > 1) {
            menu.add(PanelMenu.note("Video", title(playing)), new Runnable() {
                @Override
                public void run() {
                    step(1);
                    showSettingsMenu();
                    menu.focus(2);
                }
            });
        }
        menu.add("Change launcher", new Runnable() {
            @Override
            public void run() {
                menu.showLaunchers(activity);
            }
        });
        menu.phoneFooter();
        if (menu.view.findFocus() == null) {
            menu.focus(0);
        }
    }
}
