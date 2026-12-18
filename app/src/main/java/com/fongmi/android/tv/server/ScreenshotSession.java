package com.fongmi.android.tv.server;

import android.app.Activity;

import com.fongmi.android.tv.service.ScreenshotService;
import com.fongmi.android.tv.ui.activity.ScreenshotActivity;
import com.google.gson.JsonObject;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

public class ScreenshotSession {

    private static volatile ScreenshotSession current;

    private final String code = UUID.randomUUID().toString();
    private State state = State.PENDING;
    private String error;
    private ScreenshotService service;

    private enum State {
        PENDING, STARTING, ACTIVE, DENIED, FAILED, STOPPED
    }

    public static synchronized ScreenshotSession request(Activity activity) {
        if (current != null && current.isBusy()) throw new IllegalStateException("Screenshot session already exists");
        ScreenshotSession session = new ScreenshotSession();
        current = session;
        try {
            ScreenshotActivity.start(activity, session.code);
        } catch (RuntimeException e) {
            session.fail(e);
            throw e;
        }
        return session;
    }

    public static ScreenshotSession find(String code) {
        ScreenshotSession session = current;
        return session != null && session.code.equals(code) ? session : null;
    }

    public String code() {
        return code;
    }

    public synchronized boolean isOpen() {
        return state == State.PENDING || state == State.STARTING || state == State.ACTIVE;
    }

    private synchronized boolean isBusy() {
        return isOpen() || service != null;
    }

    public synchronized boolean grant() {
        if (state != State.PENDING) return false;
        state = State.STARTING;
        return true;
    }

    public synchronized boolean attach(ScreenshotService service) {
        if (state != State.STARTING || this.service != null) return false;
        this.service = service;
        return true;
    }

    public synchronized boolean activate() {
        if (state != State.STARTING || service == null) return false;
        state = State.ACTIVE;
        return true;
    }

    public synchronized void deny() {
        if (state == State.PENDING) state = State.DENIED;
    }

    public void fail(Throwable failure) {
        synchronized (this) {
            if (!isOpen()) return;
            state = State.FAILED;
            error = failure.getMessage();
        }
        stopService();
    }

    public void stop() {
        synchronized (this) {
            if (isOpen()) state = State.STOPPED;
        }
        stopService();
    }

    private void stopService() {
        ScreenshotService service;
        synchronized (this) {
            service = this.service;
        }
        if (service != null) service.stopCapture();
    }

    public synchronized void detach(ScreenshotService service) {
        if (this.service == service) this.service = null;
    }

    public synchronized JsonObject status() {
        JsonObject body = new JsonObject();
        body.addProperty("state", state.name().toLowerCase(Locale.ROOT));
        if (error != null) body.addProperty("error", error);
        return body;
    }

    public byte[] capture() throws InterruptedException, ExecutionException, TimeoutException {
        ScreenshotService service;
        synchronized (this) {
            if (state != State.ACTIVE) throw new IllegalStateException("Screenshot session is not active");
            service = this.service;
        }
        byte[] png = service.capture();
        synchronized (this) {
            if (state != State.ACTIVE) throw new IllegalStateException("Screenshot session ended");
        }
        return png;
    }
}
