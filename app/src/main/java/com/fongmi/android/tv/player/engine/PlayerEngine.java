package com.fongmi.android.tv.player.engine;

import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;

import com.fongmi.android.tv.player.media.PlaySpec;

public interface PlayerEngine {

    Player getPlayer();

    int getAudioChannelCount();

    boolean setMediaItem(PlaySpec spec, long startPositionMs);

    default void start(PlaySpec spec, long startPositionMs) {
        if (!setMediaItem(spec, startPositionMs)) return;
        getPlayer().prepare();
        getPlayer().play();
    }

    void stop();

    void release();

    String getErrorMessage(PlaybackException error);

    ErrorAction handleError(PlaybackException error);

    enum ErrorAction {
        RECOVERED,
        REFRESH,
        FATAL
    }
}
