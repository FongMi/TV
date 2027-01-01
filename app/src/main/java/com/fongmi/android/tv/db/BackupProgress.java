package com.fongmi.android.tv.db;

import androidx.annotation.StringRes;

import com.fongmi.android.tv.utils.ResUtil;

public interface BackupProgress {

    BackupProgress NONE = (message, issue) -> {};

    void report(String message, boolean issue);

    default void step(@StringRes int message, Object... args) {
        if (this != NONE) report(ResUtil.getString(message, args), false);
    }

    default void skip(@StringRes int message, Object... args) {
        if (this != NONE) report(ResUtil.getString(message, args), true);
    }
}
