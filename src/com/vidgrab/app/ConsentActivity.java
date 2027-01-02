package com.vidgrab.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/**
 * A transparent, animation-free hop used by the floating bubble.
 *
 * The user taps the bubble while looking at another app (Chrome). This activity comes up only long
 * enough to show the system screen-capture confirmation and to start the recording service from a
 * visible activity (ColorOS/Realme UI refuses a mediaProjection FGS started from an overlay). It
 * finishes the moment recording has started, so the system drops the user straight back into the
 * app they were in, with the recording already running.
 */
public class ConsentActivity extends Activity {

    private static final int REQ_PROJECTION = 7;
    private static final int REQ_MIC = 8;
    private int audioMode = Settings.AUDIO_APP;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        T.load(this);
        audioMode = getIntent().getIntExtra("audio", Settings.screenAudio(this));
        if (ScreenRecordService.recording) {
            // Already running: do not ask for consent again.
            finish();
            return;
        }
        // AudioPlaybackCapture also needs RECORD_AUDIO, so ask whenever audio is on at all.
        if (audioMode != Settings.AUDIO_NONE
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                return;
            } catch (Throwable t) {
                audioMode = Settings.AUDIO_NONE;
            }
        }
        ask();
    }

    private void ask() {
        try {
            MediaProjectionManager mgr =
                    (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mgr == null) {
                fail(T.t("الجهاز ده مش بيدعم تسجيل الشاشة"));
                return;
            }
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                try {
                    startActivityForResult(mgr.createScreenCaptureIntent(
                            android.media.projection.MediaProjectionConfig
                                    .createConfigForDefaultDisplay()), REQ_PROJECTION);
                    return;
                } catch (Throwable ignored) {
                    // Fall back to the normal picker below.
                }
            }
            startActivityForResult(mgr.createScreenCaptureIntent(), REQ_PROJECTION);
        } catch (Throwable t) {
            fail(T.t("مش قادر أطلب موافقة تسجيل الشاشة: ") + t.getClass().getSimpleName());
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_MIC) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                audioMode = Settings.AUDIO_MIC;
            } else {
                audioMode = Settings.AUDIO_NONE;
                Settings.setScreenAudio(this, audioMode);
            }
            ask();
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_PROJECTION) {
            finish();
            return;
        }
        if (result != RESULT_OK || data == null) {
            // A cancelled consent is not an error worth a red row.
            finish();
            return;
        }
        try {
            Settings.setScreenAudio(this, audioMode);
            ScreenRecordService.begin(this, new Intent(data), audioMode);
        } catch (Throwable t) {
            fail(T.t("مش قادر أبدأ الخدمة: ") + t.getClass().getSimpleName());
        }
        // No preview, no dialog: go straight back to whatever app the user was in.
        finish();
    }

    private void fail(String why) {
        try {
            DownloadRecord bad = new DownloadRecord();
            bad.kind = M3u8.KIND_FILE;
            bad.state = DownloadRecord.ERROR;
            bad.fileName = T.t("تسجيل شاشة");
            bad.error = why;
            Downloads.get(this).add(bad);
        } catch (Throwable ignored) { }
        finish();
    }

    @Override
    public void finish() {
        super.finish();
        // Also covers the case where the device default would slide the window out.
        try { overridePendingTransition(0, 0); } catch (Throwable ignored) { }
    }
}



