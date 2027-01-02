package com.vidgrab.app;

/** Thrown when a job is paused or cancelled. */
public class StopException extends Exception {
    public final boolean cancelled;
    public StopException(boolean cancelled) {
        super(cancelled ? "cancelled" : "paused");
        this.cancelled = cancelled;
    }
}



