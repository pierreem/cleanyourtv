package com.gathin.photodream;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.File;

/**
 * Philips (org.droidtv.tv.tptvservice) sets the screensaver's "When to start" (system screen_off_timeout) back
 * to Never at every boot. This puts idle.txt's minutes (10 when missing) back: at boot, then 1 and 3 minutes
 * later, after the firmware's own reset. Needs WRITE_SETTINGS, granted with appops over adb.
 */
public class IdleTimeout extends BroadcastReceiver {
    static final String APPLY = "com.gathin.photodream.APPLY_IDLE";
    static final int DEFAULT_MINUTES = 10;
    private static final long[] LATER_MS = {60_000L, 180_000L};

    @Override
    public void onReceive(Context context, Intent intent) {
        apply(context);
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            AlarmManager alarms = context.getSystemService(AlarmManager.class);
            for (int i = 0; i < LATER_MS.length && alarms != null; i++) {
                PendingIntent later = PendingIntent.getBroadcast(context, i,
                        new Intent(APPLY).setClass(context, IdleTimeout.class),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + LATER_MS[i], later);
            }
        }
    }

    static void apply(Context context) {
        if (!Settings.System.canWrite(context)) return;
        File dir = context.getExternalFilesDir(null);
        int minutes = minutes(Photos.read(dir == null ? null : new File(dir, Media.IDLE)));
        try {
            Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, minutes * 60_000);
        } catch (RuntimeException ignored) {
            // Permission taken back: nothing to do.
        }
    }

    /** idle.txt's number, 1 to 1440; 10 when missing or not a number. */
    static int minutes(String text) {
        if (text == null) return DEFAULT_MINUTES;
        try {
            int m = Integer.parseInt(text.trim());
            return m < 1 || m > 1440 ? DEFAULT_MINUTES : m;
        } catch (NumberFormatException e) {
            return DEFAULT_MINUTES;
        }
    }
}
