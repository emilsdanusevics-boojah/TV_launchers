package com.minimal.tvlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A tiny web server for managing the launcher from a phone on the same Wi-Fi: pick the
 * launcher, choose and order the apps, add people and notes, start kitchen timers, upload
 * Fireplace videos and Monkey Island backgrounds, and install an update of the launcher
 * itself. The page is assets/remote/index.html; it talks to the JSON endpoints below.
 *
 *   GET    /                         the page
 *   GET    /api/state                everything the page shows
 *   POST   /api/launcher             {"id": "..."}
 *   POST   /api/auto                 any of {"autopilot": bool, "autopilot_morning"/"autopilot_day"/"autopilot_evening"/
 *                                     "autopilot_weather": id or "none", "day_arc": bool, "music_overlay": "corner"|"full"}
 *   POST   /api/board                {"people": [{"name", "who", "birthday": "MM-DD"}], "notes": [{"text", "repeat", "day"}]}
 *   POST   /api/scenes?group=apartment   download the Apartment videos now
 *   DELETE /api/scenes?group=apartment   delete them to free space
 *   POST   /api/timer                {"label", "seconds"}   start a kitchen timer
 *   DELETE /api/timer?id=n           stop one
 *   POST   /api/apps                 [{"pkg": "...", "name": "..."}, ...]
 *   GET    /api/background?name=x    one Monkey Island background image
 *   POST   /api/background?name=x    upload (the request body is the image)
 *   DELETE /api/background?name=x
 *   POST   /api/video?name=x         upload a Fireplace video (the request body is the video)
 *   DELETE /api/video?name=x
 *   POST   /api/video/select?name=x  play that one
 *   GET    /api/video/still?name=x   a still from it
 *   GET    /api/update               version, whether installs are allowed, install progress
 *   POST   /api/update               install an update (the request body is the APK)
 *   POST   /api/update/permission    open the TV's "Install unknown apps" setting
 */
class RemoteServer extends Thread {

    private static final int MAX_UPLOAD = 25 * 1024 * 1024;
    private static final long MAX_APK = 400L * 1024 * 1024;
    private static final long MAX_VIDEO = 2000L * 1024 * 1024;
    private static final List<String> IMAGE_TYPES = Arrays.asList("jpg", "jpeg", "png", "webp", "gif");

    private final Context context;
    private final int port;
    private final ExecutorService workers = Executors.newFixedThreadPool(3);

    RemoteServer(Context context, int port) {
        super("RemoteServer");
        this.context = context;
        this.port = port;
        setDaemon(true);
    }

    @Override
    public void run() {
        // Keep trying: the port may be briefly busy, e.g. right after an update.
        while (true) {
            ServerSocket server = null;
            try {
                server = new ServerSocket(port);
                while (true) {
                    final Socket socket = server.accept();
                    workers.execute(new Runnable() {
                        @Override
                        public void run() {
                            handle(socket);
                        }
                    });
                }
            } catch (IOException e) {
                try {
                    if (server != null) {
                        server.close();
                    }
                    Thread.sleep(5000);
                } catch (Exception ignored) {
                    return;
                }
            }
        }
    }

    // ---- HTTP ----

    private static class Request {
        String method;
        String path;
        Map<String, String> query = new HashMap<String, String>();
        Map<String, String> headers = new HashMap<String, String>();
        byte[] body = new byte[0];
        // An APK upload isn't read into memory: the installer reads it from the connection.
        InputStream stream;
        long streamLength = -1;
    }

    private void handle(Socket socket) {
        try {
            socket.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            Request req = read(in);
            if (req == null) {
                return;
            }
            try {
                route(req, out);
            } catch (Exception e) {
                send(out, 500, "text/plain", ("Error: " + e.getMessage()).getBytes("UTF-8"));
            }
        } catch (Exception ignored) {
            // Client went away.
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (c != '\r') {
                line.write(c);
            }
            if (line.size() > 8192) {
                throw new IOException("Line too long");
            }
        }
        return c == -1 && line.size() == 0 ? null : line.toString("UTF-8");
    }

    private static Request read(InputStream in) throws IOException {
        String first = readLine(in);
        if (first == null) {
            return null;
        }
        String[] parts = first.split(" ");
        if (parts.length < 2) {
            return null;
        }
        Request req = new Request();
        req.method = parts[0];
        String target = parts[1];
        int q = target.indexOf('?');
        req.path = q < 0 ? target : target.substring(0, q);
        if (q >= 0) {
            for (String pair : target.substring(q + 1).split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    req.query.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                }
            }
        }
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                req.headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
        }
        String length = req.headers.get("content-length");
        boolean video = req.path.equals("/api/video");
        if (length != null && req.method.equals("POST") && (req.path.equals("/api/update") || video)) {
            req.streamLength = Long.parseLong(length);
            if (req.streamLength <= 0 || req.streamLength > (video ? MAX_VIDEO : MAX_APK)) {
                throw new IOException("Too large");
            }
            req.stream = new Bounded(in, req.streamLength);
        } else if (length != null) {
            int n = Integer.parseInt(length);
            if (n < 0 || n > MAX_UPLOAD) {
                throw new IOException("Too large");
            }
            req.body = new byte[n];
            int off = 0;
            while (off < n) {
                int r = in.read(req.body, off, n - off);
                if (r < 0) {
                    throw new IOException("Body cut short");
                }
                off += r;
            }
        }
        return req;
    }

    private static void drain(InputStream in) {
        byte[] buf = new byte[65536];
        try {
            while (in.read(buf) >= 0) {
                // discard
            }
        } catch (IOException ignored) {
            // The phone gave up; nothing more to read.
        }
    }

    /** The request body only: reads end where the upload does. */
    private static final class Bounded extends InputStream {
        private final InputStream in;
        private long left;

        Bounded(InputStream in, long length) {
            this.in = in;
            this.left = length;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) {
                return -1;
            }
            int b = in.read();
            if (b >= 0) {
                left--;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) {
                return -1;
            }
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n > 0) {
                left -= n;
            }
            return n;
        }
    }

    private static void send(OutputStream out, int status, String type, byte[] body) throws IOException {
        String reason = status == 200 ? "OK" : status == 404 ? "Not Found" : status == 400 ? "Bad Request"
                : status == 409 ? "Conflict" : "Error";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private static void sendJson(OutputStream out, Object json) throws IOException {
        send(out, 200, "application/json; charset=utf-8", json.toString().getBytes("UTF-8"));
    }

    // ---- Routes ----

    private void route(Request req, OutputStream out) throws Exception {
        String key = req.method + " " + req.path;
        if (key.equals("GET /") || key.equals("GET /index.html")) {
            send(out, 200, "text/html; charset=utf-8", asset("remote/index.html"));
        } else if (key.equals("GET /api/state")) {
            sendJson(out, state());
        } else if (key.equals("POST /api/launcher")) {
            String id = new JSONObject(new String(req.body, "UTF-8")).getString("id");
            if (!Arrays.asList(MainActivity.LAUNCHER_IDS).contains(id)) {
                send(out, 400, "text/plain", "Unknown launcher".getBytes("UTF-8"));
                return;
            }
            Remote.setLauncher(context, id);
            sendJson(out, state());
        } else if (key.equals("POST /api/auto")) {
            JSONObject o = new JSONObject(new String(req.body, "UTF-8"));
            android.content.SharedPreferences.Editor e = context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit();
            List<String> ids = Arrays.asList(MainActivity.LAUNCHER_IDS);
            for (String b : new String[] {"autopilot", "day_arc"}) {
                if (o.has(b)) {
                    e.putBoolean(b, o.getBoolean(b));
                }
            }
            for (String k : new String[] {"autopilot_day", "autopilot_evening", "autopilot_morning", "autopilot_weather"}) {
                if (o.has(k)) {
                    String id = o.getString(k);
                    boolean ok = ids.contains(id) || (!k.equals("autopilot_day") && !k.equals("autopilot_evening") && id.equals(Autopilot.NONE));
                    if (!ok) {
                        send(out, 400, "text/plain", ("Unknown launcher: " + id).getBytes("UTF-8"));
                        return;
                    }
                    e.putString(k, id);
                }
            }
            if (o.has("music_overlay")) {
                String m = o.getString("music_overlay");
                if (!m.equals("corner") && !m.equals("full")) {
                    send(out, 400, "text/plain", "music_overlay is corner or full".getBytes("UTF-8"));
                    return;
                }
                e.putString("music_overlay", m);
            }
            e.remove("autopilot_manual");   // new rules: let Autopilot choose afresh
            e.apply();
            Remote.settingsChanged();
            sendJson(out, state());
        } else if (key.equals("POST /api/board")) {
            try {
                Board.save(context, new JSONObject(new String(req.body, "UTF-8")));
            } catch (IllegalArgumentException e) {
                send(out, 400, "text/plain", e.getMessage().getBytes("UTF-8"));
                return;
            }
            Remote.settingsChanged();
            sendJson(out, state());
        } else if (req.path.equals("/api/scenes")) {
            String g = req.query.get("group");
            if (g == null || !Arrays.asList(Scenes.GROUPS).contains(g)) {
                send(out, 400, "text/plain", "Unknown launcher".getBytes("UTF-8"));
                return;
            }
            if (req.method.equals("POST")) {
                Scenes.fetchGroup(context, g);
            } else if (req.method.equals("DELETE")) {
                Scenes.delete(context, g);
            }
            sendJson(out, state());
        } else if (key.equals("POST /api/timer")) {
            JSONObject o = new JSONObject(new String(req.body, "UTF-8"));
            try {
                Timers.add(o.optString("label"), o.optInt("seconds"));
            } catch (IllegalArgumentException e) {
                send(out, 400, "text/plain", e.getMessage().getBytes("UTF-8"));
                return;
            }
            Remote.settingsChanged();
            sendJson(out, state());
        } else if (key.equals("DELETE /api/timer")) {
            try {
                Timers.remove(Integer.parseInt(req.query.get("id")));
            } catch (Exception ignored) {
                // already gone
            }
            Remote.settingsChanged();
            sendJson(out, state());
        } else if (key.equals("POST /api/apps")) {
            JSONArray array = new JSONArray(new String(req.body, "UTF-8"));
            List<AppList.Item> items = new ArrayList<AppList.Item>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                String name = o.optString("name", "").trim();
                items.add(new AppList.Item(o.getString("pkg"), name.isEmpty() ? o.getString("pkg") : name));
            }
            AppList.set(context, items);
            sendJson(out, state());
        } else if (req.path.equals("/api/background")) {
            images(req, out, backgroundsDir());
        } else if (key.equals("POST /api/video")) {
            uploadVideo(req, out);
        } else if (key.equals("DELETE /api/video")) {
            File f = videoFile(req.query.get("name"));
            if (f != null) {
                f.delete();
                FireplaceTheme.still(f).delete();
            }
            Remote.settingsChanged();
            sendJson(out, state());
        } else if (key.equals("POST /api/video/select")) {
            File f = videoFile(req.query.get("name"));
            if (f == null || !f.isFile()) {
                send(out, 404, "text/plain", "No such video".getBytes("UTF-8"));
                return;
            }
            FireplaceTheme.select(context, f.getName());
            Remote.settingsChanged();
            sendJson(out, state());
        } else if (key.equals("GET /api/video/still")) {
            File f = videoFile(req.query.get("name"));
            File still = f == null ? null : FireplaceTheme.still(f);
            if (still == null || !still.isFile()) {
                send(out, 404, "text/plain", "No still".getBytes("UTF-8"));
                return;
            }
            send(out, 200, "image/jpeg", readFile(still));
        } else if (key.equals("GET /api/update")) {
            sendJson(out, updateState());
        } else if (key.equals("POST /api/update/permission")) {
            Updater.openPermission(context);
            sendJson(out, updateState());
        } else if (key.equals("POST /api/update")) {
            int status = 200;
            String refusal = null;
            try {
                if (req.stream == null) {
                    status = 400;
                    refusal = "No file";
                } else if (!Updater.allowed(context)) {
                    status = 409;
                    refusal = "Installing updates isn't allowed yet";
                } else {
                    Updater.install(context, req.stream, req.streamLength);
                }
            } catch (Exception e) {
                status = 500;
                refusal = "The TV couldn't take the file: " + e.getMessage();
            }
            if (refusal != null) {
                // Take in the rest of the upload first: closing on the phone mid-send would
                // only show it "connection dropped" instead of this answer.
                if (req.stream != null) {
                    drain(req.stream);
                }
                send(out, status, "text/plain", refusal.getBytes("UTF-8"));
            } else {
                sendJson(out, updateState());
            }
        } else {
            send(out, 404, "text/plain", "Not found".getBytes("UTF-8"));
        }
    }

    private JSONObject updateState() throws Exception {
        return new JSONObject().put("version", version()).put("started", Updater.STARTED).put("allowed", Updater.allowed(context))
                .put("state", Updater.state()).put("message", Updater.message());
    }

    private String version() {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private JSONObject state() throws Exception {
        JSONObject state = new JSONObject();
        state.put("version", version());
        SharedPreferences prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE);
        state.put("launcher", prefs.getString("launcher", MainActivity.DEFAULT_LAUNCHER));
        state.put("board", Board.load(context));
        JSONArray scenes = new JSONArray();
        for (String g : Scenes.GROUPS) {
            int[] n = Scenes.count(context, g);
            scenes.put(new JSONObject().put("group", g).put("have", n[0]).put("of", n[1])
                    .put("bytes", Scenes.bytes(context, g)).put("downloading", Scenes.downloading(g)));
        }
        state.put("scenes", scenes);
        JSONArray timers = new JSONArray();
        for (Timers.Timer t : Timers.all()) {
            timers.put(new JSONObject().put("id", t.id).put("label", t.label).put("leftMs", t.leftMs()));
        }
        state.put("timers", timers);
        state.put("auto", new JSONObject()
                .put("autopilot", Autopilot.enabled(context))
                .put("autopilot_day", Autopilot.day(context))
                .put("autopilot_evening", Autopilot.evening(context))
                .put("autopilot_morning", Autopilot.morning(context))
                .put("autopilot_weather", Autopilot.weather(context))
                .put("music_overlay", context.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("music_overlay", "corner"))
                .put("day_arc", DayArc.enabled(context)));
        JSONArray launchers = new JSONArray();
        for (int i = 0; i < MainActivity.LAUNCHER_IDS.length; i++) {
            launchers.put(new JSONObject().put("id", MainActivity.LAUNCHER_IDS[i]).put("name", MainActivity.LAUNCHER_NAMES[i]));
        }
        state.put("launchers", launchers);
        JSONArray apps = new JSONArray();
        for (AppList.Item item : AppList.get(context)) {
            apps.put(new JSONObject().put("pkg", item.pkg).put("name", item.name));
        }
        state.put("apps", apps);
        JSONArray installed = new JSONArray();
        for (AppList.Installed app : AppList.installed(context)) {
            installed.put(new JSONObject().put("pkg", app.pkg).put("label", app.label));
        }
        state.put("installed", installed);
        state.put("backgrounds", imageList(backgroundsDir()));
        JSONArray videos = new JSONArray();
        String selected = FireplaceTheme.selected(context);
        for (File f : FireplaceTheme.videos(context)) {
            JSONObject v = new JSONObject().put("name", f.getName()).put("size", f.length())
                    .put("selected", f.getName().equals(selected)).put("still", FireplaceTheme.still(f).isFile());
            String[] info = videoInfo(f);
            v.put("codec", info[0]).put("width", Integer.parseInt(info[1])).put("height", Integer.parseInt(info[2]))
                    .put("playable", Boolean.parseBoolean(info[3]));
            long dur = Long.parseLong(info[4]);
            long[] part = VideoPlayerView.playedPart(dur);
            v.put("durationMs", dur).put("playFromMs", part[0]).put("playToMs", part[1] == 0 ? dur : part[1]);
            videos.put(v);
        }
        state.put("videos", videos);
        File vdir = FireplaceTheme.videosDir(context);
        state.put("freeSpace", vdir == null ? 0 : (vdir.exists() ? vdir : vdir.getParentFile()).getUsableSpace());
        return state;
    }

    private static JSONArray imageList(File dir) throws Exception {
        JSONArray list = new JSONArray();
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                if (f.isFile() && isImage(f.getName())) {
                    list.put(new JSONObject().put("name", f.getName()).put("size", f.length()));
                }
            }
        }
        return list;
    }

    // The Monkey Island slideshow folder: .../Android/data/com.minimal.tvlauncher/files/backgrounds
    private File backgroundsDir() {
        File root = context.getExternalFilesDir(null);
        return root == null ? null : new File(root, "backgrounds");
    }

    // ---- Fireplace videos ----

    /** The video by that name in the videos folder, or null for a bad name. */
    private File videoFile(String name) {
        File dir = FireplaceTheme.videosDir(context);
        if (name == null || dir == null) {
            return null;
        }
        String clean = name.replaceAll("[^A-Za-z0-9._ -]", "_").replaceAll("^[.\\s]+", "").trim();
        if (clean.isEmpty() || clean.length() > 120 || !FireplaceTheme.isVideo(clean)) {
            return null;
        }
        return new File(dir, clean);
    }

    // Streams the upload into the videos folder, then takes a still from it for the TV and the page.
    private void uploadVideo(Request req, OutputStream out) throws Exception {
        File target = videoFile(req.query.get("name"));
        String refusal = null;
        if (req.stream == null) {
            refusal = "No file";
        } else if (target == null) {
            refusal = "Needs a video file: MP4, M4V, MOV, MKV, WebM or 3GP";
        } else {
            target.getParentFile().mkdirs();
            if (target.getParentFile().getUsableSpace() < req.streamLength + 100L * 1024 * 1024) {
                refusal = "Not enough space on the TV for that video";
            }
        }
        if (refusal != null) {
            if (req.stream != null) {
                drain(req.stream);
            }
            send(out, 400, "text/plain", refusal.getBytes("UTF-8"));
            return;
        }
        File part = new File(target.getPath() + ".part");
        FileOutputStream fos = new FileOutputStream(part);
        try {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = req.stream.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
        } finally {
            fos.close();
        }
        if (part.length() != req.streamLength || !part.renameTo(target)) {
            part.delete();
            send(out, 500, "text/plain", "The upload was cut short".getBytes("UTF-8"));
            return;
        }
        makeStill(target);
        if (FireplaceTheme.videos(context).size() == 1) {
            FireplaceTheme.select(context, target.getName());
        }
        Remote.settingsChanged();
        sendJson(out, state());
    }

    private final Map<String, String[]> videoInfos = new java.util.HashMap<String, String[]>();

    /**
     * What's inside a video: {codec name, width, height, whether this TV has a decoder for it}.
     * Read from the file's header once (and remembered by name and size).
     */
    private synchronized String[] videoInfo(File f) {
        String key = f.getName() + ":" + f.length();
        String[] cached = videoInfos.get(key);
        if (cached != null) {
            return cached;
        }
        String[] out = {"unknown", "0", "0", "false", "0"};
        android.media.MediaExtractor x = new android.media.MediaExtractor();
        try {
            x.setDataSource(f.getPath());
            for (int i = 0; i < x.getTrackCount(); i++) {
                android.media.MediaFormat fmt = x.getTrackFormat(i);
                String mime = fmt.getString(android.media.MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("video/")) {
                    continue;
                }
                out[0] = codecName(mime);
                out[1] = String.valueOf(fmt.containsKey(android.media.MediaFormat.KEY_WIDTH) ? fmt.getInteger(android.media.MediaFormat.KEY_WIDTH) : 0);
                out[2] = String.valueOf(fmt.containsKey(android.media.MediaFormat.KEY_HEIGHT) ? fmt.getInteger(android.media.MediaFormat.KEY_HEIGHT) : 0);
                out[4] = String.valueOf(durationMs(f));
                // Lollipop's check refuses any format that names a frame rate: leave it out.
                if (fmt.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)) {
                    fmt.setString(android.media.MediaFormat.KEY_FRAME_RATE, null);
                }
                android.media.MediaCodecList codecs = new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
                out[3] = String.valueOf(codecs.findDecoderForFormat(fmt) != null);
                break;
            }
        } catch (Throwable ignored) {
            out[0] = "unreadable";
        } finally {
            x.release();
        }
        videoInfos.put(key, out);
        return out;
    }

    private static long durationMs(File f) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            String d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d);
        } catch (Throwable e) {
            return 0;
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
                // nothing to free
            }
        }
    }

    private static String codecName(String mime) {
        switch (mime) {
            case "video/avc": return "H.264";
            case "video/hevc": return "HEVC (H.265)";
            case "video/x-vnd.on2.vp9": return "VP9";
            case "video/x-vnd.on2.vp8": return "VP8";
            case "video/av01": return "AV1";
            case "video/dolby-vision": return "Dolby Vision";
            case "video/mp4v-es": return "MPEG-4";
            default: return mime.substring("video/".length());
        }
    }

    private static void makeStill(File video) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(video.getPath());
            String d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            long from = VideoPlayerView.playedPart(d == null ? 0 : Long.parseLong(d))[0];   // a frame from the part that plays
            android.graphics.Bitmap frame = r.getFrameAtTime((from + 1000) * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame != null) {
                float s = Math.min(1f, 1280f / Math.max(1, frame.getWidth()));
                android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(frame,
                        Math.max(1, Math.round(frame.getWidth() * s)), Math.max(1, Math.round(frame.getHeight() * s)), true);
                FileOutputStream o = new FileOutputStream(FireplaceTheme.still(video));
                try {
                    small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, o);
                } finally {
                    o.close();
                }
            }
        } catch (Throwable ignored) {
            // no still: the TV shows black until the first frame
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
                // nothing to free
            }
        }
    }

    private static boolean isImage(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && IMAGE_TYPES.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /** Keeps letters, digits, dots, dashes and underscores; must end in an image extension. */
    private static String safeName(String name) {
        if (name == null) {
            return null;
        }
        String clean = name.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("^\\.+", "");
        return clean.isEmpty() || clean.length() > 120 || !isImage(clean) ? null : clean;
    }

    // One image in a folder (backgrounds or photos): get, upload or delete it.
    private void images(Request req, OutputStream out, File dir) throws Exception {
        String name = safeName(req.query.get("name"));
        if (name == null || dir == null) {
            send(out, 400, "text/plain", "Bad file name".getBytes("UTF-8"));
            return;
        }
        File file = new File(dir, name);
        if (req.method.equals("GET")) {
            if (!file.isFile()) {
                send(out, 404, "text/plain", "Not found".getBytes("UTF-8"));
                return;
            }
            String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            send(out, 200, "image/" + (ext.equals("jpg") ? "jpeg" : ext), readFile(file));
        } else if (req.method.equals("POST")) {
            if (req.body.length == 0) {
                send(out, 400, "text/plain", "Empty upload".getBytes("UTF-8"));
                return;
            }
            dir.mkdirs();
            FileOutputStream fos = new FileOutputStream(file);
            try {
                fos.write(req.body);
            } finally {
                fos.close();
            }
            Remote.backgroundsChanged();
            sendJson(out, state());
        } else if (req.method.equals("DELETE")) {
            file.delete();
            Remote.backgroundsChanged();
            sendJson(out, state());
        } else {
            send(out, 400, "text/plain", "Unsupported".getBytes("UTF-8"));
        }
    }

    private byte[] asset(String path) throws IOException {
        return readAll(context.getAssets().open(path));
    }

    private static byte[] readFile(File file) throws IOException {
        return readAll(new FileInputStream(file));
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        } finally {
            in.close();
        }
    }
}
