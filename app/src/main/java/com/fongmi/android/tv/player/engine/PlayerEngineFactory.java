package com.fongmi.android.tv.player.engine;

import androidx.media3.common.Player;

import com.fongmi.android.tv.player.exo.ExoPlayerEngine;

public final class PlayerEngineFactory {

    public static PlayerEngine create(Player.Listener listener) {
        return new ExoPlayerEngine(listener);
    }
}
