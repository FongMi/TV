package com.fongmi.android.tv.player;

public final class TranslationFailureStreak {

    private static final int LIMIT = 3;
    private int failures;

    public boolean willReachLimit() {
        return failures >= LIMIT - 1;
    }

    public boolean recordFailure() {
        if (failures < LIMIT) failures++;
        return failures == LIMIT;
    }

    public void reset() {
        failures = 0;
    }
}
