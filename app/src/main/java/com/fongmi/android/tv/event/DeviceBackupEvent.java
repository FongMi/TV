package com.fongmi.android.tv.event;

import com.fongmi.android.tv.db.BackupProgress;

import org.greenrobot.eventbus.EventBus;

public record DeviceBackupEvent(State state, String message, boolean issue) {

    public enum State { START, STEP, DONE, FAILED }

    public static BackupProgress start() {
        post(State.START, null, false);
        return (message, issue) -> post(State.STEP, message, issue);
    }

    public static void complete() {
        post(State.DONE, null, false);
    }

    public static void fail(String reason) {
        post(State.FAILED, reason, true);
    }

    private static void post(State state, String message, boolean issue) {
        EventBus.getDefault().post(new DeviceBackupEvent(state, message, issue));
    }
}
