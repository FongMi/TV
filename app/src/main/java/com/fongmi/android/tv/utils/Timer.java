package com.fongmi.android.tv.utils;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;
import android.os.CountDownTimer;
import android.os.SystemClock;

import com.fongmi.android.tv.event.ActionEvent;
import com.fongmi.android.tv.receiver.ActionReceiver;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;

public final class Timer {

    private final String id = UUID.randomUUID().toString();
    private final Context context;
    private final AlarmManager alarms;
    private final Runnable onExpired;
    private CountDownTimer timer;
    private PendingIntent wakeup;
    private LongConsumer tickListener;
    private Runnable runningListener;
    private long deadline;

    public Timer(Context context, Runnable onExpired) {
        this.context = context;
        this.alarms = context.getSystemService(AlarmManager.class);
        this.onExpired = onExpired;
    }

    public boolean isRunning() {
        return timer != null;
    }

    public void setRunningListener(Runnable listener) {
        runningListener = listener;
    }

    public void setTickListener(LongConsumer listener) {
        tickListener = listener;
    }

    public void clearTickListener(LongConsumer listener) {
        if (tickListener == listener) tickListener = null;
    }

    public long getTick() {
        return Math.max(0, deadline - SystemClock.elapsedRealtime());
    }

    public void set(long duration) {
        boolean wasRunning = isRunning();
        if (wasRunning) clear();
        deadline = SystemClock.elapsedRealtime() + duration;
        scheduleWakeup();
        timer = new CountDownTimer(getTick(), 1000) {
            @Override
            public void onTick(long tick) {
                if (tickListener != null) tickListener.accept(getTick());
            }

            @Override
            public void onFinish() {
                finishIfExpired();
            }
        };
        timer.start();
        if (!wasRunning && isRunning()) notifyRunningChanged();
    }

    private void scheduleWakeup() {
        wakeup = ActionReceiver.getPendingIntent(context, ActionEvent.SLEEP_TIMER, id);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, wakeup);
        else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, wakeup);
    }

    public void onAlarm(String id) {
        if (this.id.equals(id)) finishIfExpired();
    }

    public boolean finishIfExpired() {
        if (!isRunning() || getTick() > 0) return false;
        reset();
        onExpired.run();
        return true;
    }

    public void delay() {
        if (isRunning() && !finishIfExpired()) set(TimeUnit.MINUTES.toMillis(5) + getTick());
    }

    public void reset() {
        if (!isRunning()) return;
        clear();
        notifyRunningChanged();
    }

    private void notifyRunningChanged() {
        if (runningListener != null) runningListener.run();
    }

    private void clear() {
        timer.cancel();
        timer = null;
        alarms.cancel(wakeup);
        wakeup.cancel();
        wakeup = null;
        deadline = 0;
    }
}
