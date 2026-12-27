package com.gathin.photodream;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Connects the screensaver to a photo server without typing anything with the remote: the TV asks the
 * server (R.string.pairing_server) for a code and shows it as a QR code; a member opens it on a phone and
 * confirms; the TV, polling with its secret, then gets the photo list URL, writes remote.txt and syncs.
 */
public class PairActivity extends Activity {
    private static final long POLL_MS = 3000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private ImageView qr;
    private TextView code;
    private TextView url;
    private TextView status;
    private volatile boolean running;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.HORIZONTAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(48), dp(32), dp(48), dp(32));

        qr = new ImageView(this);
        qr.setBackgroundColor(Color.WHITE);
        page.addView(qr, new LinearLayout.LayoutParams(dp(300), dp(300)));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(48), 0, 0, 0);
        TextView title = label(R.string.pair_title, 30);
        text.addView(title);
        text.addView(label(R.string.pair_how, 18));
        code = label(0, 40);
        code.setLetterSpacing(0.15f);
        code.setPadding(0, dp(16), 0, dp(8));
        text.addView(code);
        url = label(0, 16);
        text.addView(url);
        status = label(R.string.pair_starting, 18);
        status.setPadding(0, dp(24), 0, 0);
        text.addView(status);
        page.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        setContentView(page);
    }

    @Override
    protected void onStart() {
        super.onStart();
        running = true;
        new Thread(this::run, "pairing").start();
    }

    @Override
    protected void onStop() {
        running = false;
        super.onStop();
    }

    private void run() {
        String server = getString(R.string.pairing_server);
        while (running) {
            try {
                JSONObject start = new JSONObject(text(request(server + "/api/tv_pairings", "POST")));
                byte[] png = request(start.getString("qr_url"), "GET");
                Bitmap bitmap = BitmapFactory.decodeByteArray(png, 0, png.length);
                String pairUrl = start.getString("pair_url");
                main.post(() -> {
                    qr.setImageBitmap(bitmap);
                    code.setText(start.optString("code"));
                    url.setText(pairUrl);
                    status.setText(R.string.pair_waiting);
                });
                if (poll(start.getString("poll_url"))) return;   // connected; otherwise expired: a new code
            } catch (Exception e) {
                main.post(() -> status.setText(getString(R.string.pair_offline, server)));
                sleep(15_000);
            }
        }
    }

    /** true once confirmed (remote.txt written), false when the code expired. */
    private boolean poll(String pollUrl) throws Exception {
        while (running) {
            sleep(POLL_MS);
            JSONObject answer = new JSONObject(text(request(pollUrl, "GET")));
            String state = answer.optString("status");
            if ("expired".equals(state)) return false;
            if ("confirmed".equals(state) && answer.has("photos_url")) {
                connect(this, answer.getString("photos_url"));
                main.post(() -> {
                    status.setText(R.string.pair_done);
                    main.postDelayed(this::finish, 4000);
                });
                return true;
            }
        }
        return true;
    }

    /** Saves the photo list URL as remote.txt and syncs at once. */
    static void connect(Context context, String photosUrl) throws Exception {
        File dir = context.getApplicationContext().getExternalFilesDir(null);
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) throw new IllegalStateException("no files dir");
        try (OutputStream out = new FileOutputStream(new File(dir, Media.REMOTE))) {
            out.write((photosUrl + "\n").getBytes(StandardCharsets.UTF_8));
        }
        RemoteSync.syncNow(context);
    }

    private static byte[] request(String url, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("Accept", "application/json, image/png");
        if ("POST".equals(method)) {
            c.setDoOutput(true);
            c.getOutputStream().close();
        }
        try {
            int codeHttp = c.getResponseCode();
            if (codeHttp < 200 || codeHttp >= 300) throw new IllegalStateException("HTTP " + codeHttp);
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    private static String text(byte[] data) {
        return new String(data, StandardCharsets.UTF_8);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private TextView label(int text, int sp) {
        TextView v = new TextView(this);
        if (text != 0) v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setPadding(0, 0, 0, dp(8));
        return v;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
