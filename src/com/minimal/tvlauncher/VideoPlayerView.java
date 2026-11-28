package com.minimal.tvlauncher;

import android.content.Context;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;

/**
 * Plays one of the Fireplace's uploaded videos, looping and silent, filling the screen (cropped
 * to fit, never stretched), leaving out the first and last ten minutes (see {@link #TRIM_MS}):
 * long recordings usually start and end with setting up and packing away. Uses Android's own media player, which copes with whatever phones
 * and cameras record: MP4 or MOV, variable frame rates, rotation, odd containers. If the TV
 * can't play a file, {@link Listener#onError} says so instead of the screen staying black.
 */
final class VideoPlayerView extends FrameLayout implements SurfaceHolder.Callback {

    interface Listener {
        /** The first frame is on screen. */
        void onStarted();

        /** The TV couldn't play it; {@code why} is a short reason. */
        void onError(String why);
    }

    /** Cut from each end of a video. */
    static final long TRIM_MS = 10 * 60 * 1000;
    /** Only videos that still have at least this much left are trimmed; shorter ones play whole. */
    static final long MIN_LEFT_MS = 5 * 60 * 1000;

    private final SurfaceView surface;
    private final android.os.Handler handler = new android.os.Handler();
    private long startMs, endMs;   // the part that plays; endMs 0 = to the end
    private final Listener listener;
    private MediaPlayer player;
    private String path = "";
    private boolean resumed;
    private boolean surfaceReady;
    private int videoW, videoH;

    VideoPlayerView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        surface = new SurfaceView(context);
        surface.getHolder().addCallback(this);
        addView(surface, new LayoutParams(-1, -1, Gravity.CENTER));
    }

    /** Plays this file instead ("" for nothing). */
    void setPath(String next) {
        if (next.equals(path) && player != null) {
            return;
        }
        path = next;
        stop();
        start();
    }

    void onResume() {
        resumed = true;
        start();
    }

    void onPause() {
        resumed = false;
        stop();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        stop();
    }

    private void start() {
        if (player != null || !resumed || !surfaceReady || path.isEmpty()) {
            return;
        }
        final MediaPlayer p = new MediaPlayer();
        player = p;
        try {
            p.setDataSource(path);
            p.setDisplay(surface.getHolder());
            p.setLooping(false);   // looped by hand, between the trimmed ends
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    if (mp == player) {
                        mp.seekTo((int) startMs);
                        mp.start();
                    }
                }
            });
            p.setVolume(0f, 0f);   // silent
            p.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer mp, int w, int h) {
                    videoW = w;
                    videoH = h;
                    requestLayout();
                }
            });
            p.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer mp, int what, int extra) {
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        listener.onStarted();
                    }
                    return false;
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    stop();
                    listener.onError(reason(extra != 0 ? extra : what));
                    return true;
                }
            });
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    if (mp != player) {
                        return;
                    }
                    long[] part = playedPart(mp.getDuration());
                    startMs = part[0];
                    endMs = part[1];
                    if (startMs > 0) {
                        mp.seekTo((int) startMs);
                    }
                    mp.start();
                    handler.removeCallbacks(watch);
                    handler.postDelayed(watch, 500);
                }
            });
            p.prepareAsync();
        } catch (Exception e) {
            stop();
            listener.onError("the file couldn't be opened");
        }
    }

    /** {start, end} in ms of what plays from a video this long (end 0 = to the end). */
    static long[] playedPart(long durationMs) {
        if (durationMs > 2 * TRIM_MS + MIN_LEFT_MS) {
            return new long[] {TRIM_MS, durationMs - TRIM_MS};
        }
        return new long[] {0, 0};
    }

    // Back to the start of the played part when it reaches its end.
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            MediaPlayer p = player;
            if (p == null) {
                return;
            }
            try {
                if (endMs > 0 && p.getCurrentPosition() >= endMs) {
                    p.seekTo((int) startMs);
                }
            } catch (IllegalStateException ignored) {
                // being released
            }
            handler.postDelayed(this, 250);
        }
    };

    private void stop() {
        handler.removeCallbacks(watch);
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
                // already gone
            }
            player = null;
        }
    }

    private static String reason(int code) {
        switch (code) {
            case MediaPlayer.MEDIA_ERROR_UNSUPPORTED:
                return "its format isn't supported by this TV";
            case MediaPlayer.MEDIA_ERROR_MALFORMED:
                return "the file looks damaged or incomplete";
            case MediaPlayer.MEDIA_ERROR_IO:
                return "the file couldn't be read";
            default:
                return "the TV's video decoder refused it (" + code + ")";
        }
    }

    // Cover the screen with the video's shape: crop the edges, never stretch.
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        int sw = w, sh = h;
        if (videoW > 0 && videoH > 0 && w > 0 && h > 0) {
            float scale = Math.max(w / (float) videoW, h / (float) videoH);
            sw = Math.round(videoW * scale);
            sh = Math.round(videoH * scale);
        }
        surface.measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sh, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        int sw = surface.getMeasuredWidth(), sh = surface.getMeasuredHeight();
        int left = (w - sw) / 2, top = (h - sh) / 2;
        surface.layout(left, top, left + sw, top + sh);
    }
}
