package com.vidgrab.app;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * "تسجيل الشاشة" in the notification shade: start or stop without leaving a fullscreen video.
 * The tile shows whether a recording is running, and when the overlay permission is missing it
 * opens the app so the user can grant it.
 */
public class RecordTileService extends TileService {

    /** Asks the system to re-read the tile after a recording starts or stops. */
    public static void refresh(android.content.Context c) {
        if (Build.VERSION.SDK_INT < 24) return;
        try {
            TileService.requestListeningState(c,
                    new ComponentName(c, RecordTileService.class));
        } catch (Throwable ignored) { }
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        update();
    }

    private void update() {
        try {
            Tile t = getQsTile();
            if (t == null) return;
            boolean on = ScreenRecordService.recording;
            t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.setLabel(on ? "إيقاف التسجيل" : "تسجيل الشاشة");
            t.updateTile();
        } catch (Throwable ignored) { }
    }

    @Override
    public void onClick() {
        super.onClick();
        try {
            if (ScreenRecordService.recording) {
                ScreenRecordService.stop(this);
                update();
                return;
            }
            if (!Settings.canDrawOverlays(this)) {
                // The consent hop needs the overlay permission on ColorOS/Realme UI.
                Intent app = new Intent(this, DownloadsActivity.class);
                app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                open(app);
                return;
            }
            Intent consent = new Intent(this, ConsentActivity.class);
            consent.putExtra("audio", Settings.screenAudio(this));
            consent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            open(consent);
        } catch (Throwable ignored) { }
    }

    /** Collapses the shade and shows the activity, on every API we support. */
    private void open(Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                android.app.PendingIntent pi = android.app.PendingIntent.getActivity(this, 0, i,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                | android.app.PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(i);
            }
        } catch (Throwable t) {
            try {
                startActivity(i);
            } catch (Throwable ignored) { }
        }
    }
}



