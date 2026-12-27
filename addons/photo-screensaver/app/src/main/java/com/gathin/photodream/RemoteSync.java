package com.gathin.photodream;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps pictures/ in step with a photo list on a server (photo.guerton.co): remote.txt holds the list's URL,
 * token included. The server answers {"photos": [{"id", "updated_at", "url"}, ...]}, newest first. Its pictures
 * are saved as r-ID-UPDATED.jpg, so a changed photo gets a new name; pictures pushed by sync.sh keep theirs.
 */
final class RemoteSync {
    static final String PREFIX = "r-";
    private static final long MIN_INTERVAL_MS = 10 * 60 * 1000L;
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private RemoteSync() {}

    /** In the background, at most every 10 minutes, when remote.txt is there. */
    static void maybeSync(Context context) {
        Context app = context.getApplicationContext();
        File dir = app.getExternalFilesDir(null);
        String url = dir == null ? null : readUrl(new File(dir, Media.REMOTE));
        if (url == null) return;
        SharedPreferences prefs = app.getSharedPreferences("remote_sync", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("last", 0) < MIN_INTERVAL_MS || !RUNNING.compareAndSet(false, true)) return;
        prefs.edit().putLong("last", now).apply();
        new Thread(() -> {
            try {
                sync(url, new File(dir, Media.PICTURES));
            } catch (Exception ignored) {
                // Offline or server down: the pictures already here keep showing.
            } finally {
                RUNNING.set(false);
            }
        }, "remote-sync").start();
    }

    /** At once, whatever the last sync (after pairing). */
    static void syncNow(Context context) {
        context.getApplicationContext().getSharedPreferences("remote_sync", Context.MODE_PRIVATE)
                .edit().putLong("last", 0).apply();
        maybeSync(context);
    }

    static String readUrl(File file) {
        try {
            if (!file.isFile() || file.length() > 1024) return null;
            String url = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            return url.startsWith("https://") || url.startsWith("http://") ? url : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The local name of a server photo. */
    static String name(long id, long updatedAt) {
        return PREFIX + id + "-" + updatedAt + ".jpg";
    }

    private static void sync(String listUrl, File folder) throws Exception {
        JSONArray photos = new JSONObject(new String(get(listUrl), StandardCharsets.UTF_8)).getJSONArray("photos");
        if (!folder.isDirectory() && !folder.mkdirs()) return;
        Set<String> wanted = new HashSet<>();
        for (int i = 0; i < photos.length() && wanted.size() < Media.MAX_FILES; i++) {
            JSONObject p = photos.getJSONObject(i);
            String name = name(p.getLong("id"), p.getLong("updated_at"));
            wanted.add(name);
            File target = new File(folder, name);
            if (target.isFile() && target.length() > 0) continue;
            byte[] data = get(p.getString("url"));
            if (data.length == 0 || data.length > Media.IMAGE_MAX) continue;
            File part = new File(folder, "." + name + ".part");   // hidden from Media.list until complete
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(data);
            }
            if (!part.renameTo(target)) part.delete();
        }
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if ((n.startsWith(PREFIX) && !wanted.contains(n)) || n.endsWith(".part")) f.delete();
        }
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(60_000);
        try {
            if (c.getResponseCode() != 200) throw new IllegalStateException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > Media.IMAGE_MAX) break;
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
