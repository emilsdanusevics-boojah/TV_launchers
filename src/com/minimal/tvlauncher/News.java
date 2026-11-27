package com.minimal.tvlauncher;

import android.os.Handler;
import android.os.Looper;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The latest headlines from LSM's English service (eng.lsm.lv), from its public RSS feed, for
 * the Rīts launcher. Fetched at most every 20 minutes; only the headlines and their times are
 * kept, and the last good list stays if the TV is offline.
 */
final class News {

    static final String FEED = "https://eng.lsm.lv/rss/";
    private static final long FRESH_MS = 20 * 60 * 1000;
    private static final int KEEP = 8;

    static final class Item {
        final String title;
        final Date published;   // null if the feed didn't say

        Item(String title, Date published) {
            this.title = title;
            this.published = published;
        }
    }

    interface Callback {
        void onNews(List<Item> items);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static List<Item> cached = new ArrayList<Item>();
    private static long fetchedAt;
    private static boolean fetching;

    private News() {
    }

    static synchronized List<Item> cached() {
        return new ArrayList<Item>(cached);
    }

    /** Calls back on the main thread with the headlines; fetches them if they're old. */
    static synchronized void refresh(final Callback callback) {
        if (System.currentTimeMillis() - fetchedAt < FRESH_MS || fetching) {
            final List<Item> now = cached();
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    callback.onNews(now);
                }
            });
            return;
        }
        fetching = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Item> items = fetch();
                synchronized (News.class) {
                    fetching = false;
                    if (items != null && !items.isEmpty()) {
                        cached = items;
                        fetchedAt = System.currentTimeMillis();
                    }
                }
                final List<Item> now = cached();
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onNews(now);
                    }
                });
            }
        }, "News").start();
    }

    private static List<Item> fetch() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(FEED).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "MinimalTVLauncher");
            InputStream in = c.getInputStream();
            try {
                return parse(in);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    // The <item>s' <title> and <pubDate>, in feed order (newest first).
    static List<Item> parse(InputStream in) throws Exception {
        XmlPullParser x = Xml.newPullParser();
        x.setInput(in, null);
        List<Item> out = new ArrayList<Item>();
        SimpleDateFormat rfc822 = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.ENGLISH);
        boolean inItem = false;
        String title = null;
        Date published = null;
        for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT && out.size() < KEEP; e = x.next()) {
            if (e == XmlPullParser.START_TAG) {
                String n = x.getName();
                if ("item".equals(n)) {
                    inItem = true;
                    title = null;
                    published = null;
                } else if (inItem && "title".equals(n)) {
                    title = x.nextText().replaceAll("\\s+", " ").trim();
                } else if (inItem && "pubDate".equals(n)) {
                    try {
                        published = rfc822.parse(x.nextText().trim());
                    } catch (Exception ignored) {
                        published = null;
                    }
                }
            } else if (e == XmlPullParser.END_TAG && "item".equals(x.getName())) {
                inItem = false;
                if (title != null && !title.isEmpty()) {
                    out.add(new Item(title, published));
                }
            }
        }
        return out;
    }
}
