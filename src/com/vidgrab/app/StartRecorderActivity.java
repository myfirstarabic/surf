package com.vidgrab.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * A transparent hop that starts the recording service from a visible activity. On ColorOS/Realme UI
 * starting a mediaProjection foreground service straight from a floating overlay can be blocked or
 * starved, so the start goes through here and this activity finishes immediately.
 */
public class StartRecorderActivity extends Activity {

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try {
            Intent consent = getIntent().getParcelableExtra("consent");
            int audio = getIntent().getIntExtra("audio", Settings.AUDIO_APP);
            if (consent != null) {
                ScreenRecordService.begin(this, consent, audio);
            } else {
                DownloadRecord bad = new DownloadRecord();
                bad.kind = M3u8.KIND_FILE;
                bad.state = DownloadRecord.ERROR;
                bad.fileName = "تسجيل شاشة";
                bad.error = "الموافقة وصلت فاضية — اطلب تسجيل الشاشة تاني";
                Downloads.get(this).add(bad);
            }
        } catch (Throwable t) {
            DownloadRecord bad = new DownloadRecord();
            bad.kind = M3u8.KIND_FILE;
            bad.state = DownloadRecord.ERROR;
            bad.fileName = "تسجيل شاشة";
            bad.error = "مش قادر أبدأ الخدمة: " + t.getClass().getSimpleName();
            Downloads.get(this).add(bad);
        }
        finish();
    }
}



