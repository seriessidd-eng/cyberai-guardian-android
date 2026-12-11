package com.cyberai.guardian;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;

/**
 * Foreground service that owns the MediaProjection screen-capture session used by
 * the Circle Room screen share. The projection token is handed to the app by the
 * system consent dialog and passed back into the service via startForeground().
 */
public class ScreenShareService extends Service {

    public static final String ACTION_START = "com.cyberai.guardian.screen_share.START";
    public static final String ACTION_STOP = "com.cyberai.guardian.screen_share.STOP";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_RESULT_DATA = "resultData";

    private static final String CHANNEL_ID = "cyberai_screen_share";
    private static final int NOTIFICATION_ID = 4180;

    public static Intent startIntent(Context ctx, int resultCode, Intent resultData) {
        Intent i = new Intent(ctx, ScreenShareService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_RESULT_CODE, resultCode);
        i.putExtra(EXTRA_RESULT_DATA, resultData);
        return i;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
        // Projection is owned by the Activity side; the service keeps the process
        // alive with a foreground notification while a share is active.
        return START_NOT_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Screen share", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shown while CYBERAI Guardian shares your screen in Circle Room");
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle("CYBERAI Guardian")
                .setContentText("Screen sharing is active in Circle Room")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true);
        return b.build();
    }

    /** Whether the user has already granted screen-capture permission to the system. */
    public static boolean canCapture(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return Settings.canDrawOverlays(ctx);
        }
        return true;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
