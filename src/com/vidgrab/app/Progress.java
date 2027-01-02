package com.vidgrab.app;

/** Progress sink. Override only what you need. */
public abstract class Progress {
    public void onProgress(long done, long total, String note) { }
    public void onSegments(int done, int total) { }
    public void onSpeed(long bytesPerSecond) { }
}



