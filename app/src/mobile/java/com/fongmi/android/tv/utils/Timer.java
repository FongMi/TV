package com.fongmi.android.tv.utils;

import android.os.CountDownTimer;

import com.fongmi.android.tv.event.ActionEvent;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.PlaybackService;

import java.util.concurrent.TimeUnit;

public class Timer {

    private CountDownTimer timer;
    private Callback callback;
    private long tick;
    private String controlId;

    private static class Loader {
        static volatile Timer INSTANCE = new Timer();
    }

    public static Timer get() {
        return Loader.INSTANCE;
    }

    public boolean isRunning(String controlId) {
        return this.controlId != null && this.controlId.equals(controlId) && timer != null;
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public long getTick() {
        return tick;
    }

    public void set(long t, String controlId) {
        if (controlId == null) return;
        cancel();
        tick = t;
        this.controlId = controlId;
        timer = new CountDownTimer(t, 1000) {
            @Override
            public void onTick(long tick) {
                Timer.this.onTick(tick);
            }

            @Override
            public void onFinish() {
                Timer.this.onFinish();
            }
        }.start();
    }

    private void onTick(long tick) {
        this.tick = tick;
        if (callback != null) callback.onTick(tick);
    }

    private void onFinish() {
        if (callback != null) callback.onFinish();
        PlaybackService service = Server.get().getService();
        if (service != null) service.dispatchControl(controlId, ActionEvent.PAUSE);
        reset(controlId);
    }

    public void delay(String controlId) {
        if (isRunning(controlId)) set(TimeUnit.MINUTES.toMillis(5) + tick, controlId);
    }

    public void reset(String controlId) {
        if (!isRunning(controlId)) return;
        tick = 0;
        cancel();
        this.controlId = null;
    }

    private void cancel() {
        if (timer != null) timer.cancel();
        timer = null;
    }

    public interface Callback {

        void onTick(long tick);

        void onFinish();
    }
}
