package com.fongmi.android.tv.playback;

import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.player.PlayerManager;

public final class PlaybackReset {

    public static void afterError(PlayerManager player) {
        afterError(player, true);
    }

    public static void afterError(PlayerManager player, boolean resetTracks) {
        if (resetTracks) {
            Track.delete(player.getKey());
            player.resetTrack();
        }
        player.reset();
        player.stop();
    }
}
