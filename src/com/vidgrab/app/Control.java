package com.vidgrab.app;

/** Pause / cancel flags shared with a running download. */
public class Control {
    private volatile boolean paused;
    private volatile boolean cancelled;

    public void pause() { paused = true; }
    public void resume() { paused = false; }
    public void cancel() { cancelled = true; paused = false; }
    public boolean isPaused() { return paused; }
    public boolean isCancelled() { return cancelled; }

    public void check() throws StopException {
        if (cancelled) throw new StopException(true);
        if (paused) throw new StopException(false);
    }

    /** Sleeps in small slices so pause/cancel react quickly. */
    public void sleep(long ms) throws StopException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            check();
            try { Thread.sleep(120); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
}



