package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.view.KeyEvent;

import com.fongmi.android.tv.ui.custom.SeekKeyDispatcher;

import com.fongmi.android.tv.Constant;

public abstract class SeekInput<T extends SeekInput.Listener> extends BaseInput<T> {

    private static final int SEEK_COMMIT_DELAY_MS = 250;

    private final SeekKeyDispatcher seekKeys;

    protected SeekInput(Context context, T listener) {
        super(context, listener);
        seekKeys = new SeekKeyDispatcher(Constant.INTERVAL_SEEK, SEEK_COMMIT_DELAY_MS, listener, this::onSeekUnavailable);
    }

    public final void cancelSeek() {
        seekKeys.cancel();
    }

    protected final boolean onSeekKey(KeyEvent event) {
        return seekKeys.dispatch(event);
    }

    protected void onSeekUnavailable(KeyEvent event) {
    }

    public interface Listener extends BaseInput.Listener, SeekKeyDispatcher.Listener {
    }
}
