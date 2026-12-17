package com.fongmi.android.tv.player;

import android.os.Looper;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.github.catvod.crawler.SpiderDebug;

import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public record PlaybackSnapshot(boolean released, String url, String key, MediaMetadata metadata, MediaMetadata playingMetadata,
                               long position, long duration, float speed, int state) {

    private static PlaybackSnapshot empty() {
        return new PlaybackSnapshot(true, "", "", MediaMetadata.EMPTY, MediaMetadata.EMPTY, 0, 0, 1, 1);
    }

    private static PlaybackSnapshot sourceOnly(PlayerManager player) {
        SourceInfo source = player.getPlaybackSource();
        if (source == null) return empty();
        return new PlaybackSnapshot(true, source.url(), source.key(), source.metadata(), MediaMetadata.EMPTY, 0, 0, 1, 1);
    }

    public static PlaybackSnapshot read(PlayerManager player, long timeoutMs) {
        if (player == null) return empty();
        if (Looper.myLooper() == Looper.getMainLooper()) return capture(player);
        FutureTask<PlaybackSnapshot> task = new FutureTask<>(() -> capture(player));
        App.post(task);
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            SpiderDebug.log(e.getCause());
        } catch (TimeoutException e) {
            return sourceOnly(player);
        } finally {
            task.cancel(false);
            App.removeCallbacks(task);
        }
        return sourceOnly(player);
    }

    public static PlaybackSnapshot capture(PlayerManager player) {
        if (player == null || player.isReleased()) return empty();
        Player current = player.getPlayer();
        if (Looper.myLooper() != current.getApplicationLooper()) throw new IllegalStateException();
        SourceInfo source = player.getPlaybackSource();
        String url = source == null ? "" : source.url();
        String key = source == null ? "" : source.key();
        MediaMetadata metadata = source == null ? null : player.getMetadata();
        if (metadata == null) metadata = MediaMetadata.EMPTY;
        boolean readable = current.isCommandAvailable(Player.COMMAND_GET_CURRENT_MEDIA_ITEM);
        MediaItem item = readable && source != null ? current.getCurrentMediaItem() : null;
        MediaMetadata playingMetadata = item == null ? MediaMetadata.EMPTY : item.mediaMetadata;
        boolean timeshift = player.getTimeshift().isActive();
        long position = timeshift ? player.getPosition() : readable ? current.getCurrentPosition() : 0;
        long duration = timeshift || readable ? player.getDuration() : C.TIME_UNSET;
        return new PlaybackSnapshot(false, url, key, metadata, playingMetadata, position, duration, current.getPlaybackParameters().speed, state(current));
    }

    private static int state(Player player) {
        if (player.isPlaying()) return 3;
        int state = player.getPlaybackState();
        if (state == Player.STATE_BUFFERING) return 6;
        if (state == Player.STATE_READY) return 2;
        return 1;
    }

    record SourceInfo(String url, String key, String title, String artist) {

        static SourceInfo from(PlaySpec spec) {
            MediaMetadata metadata = spec.getMetadata();
            String title = metadata == null ? null : Objects.toString(metadata.title, null);
            String artist = metadata == null ? null : Objects.toString(metadata.artist, null);
            return new SourceInfo(Objects.toString(spec.getUrl(), ""), Objects.toString(spec.getKey(), ""), title, artist);
        }

        MediaMetadata metadata() {
            if (title == null && artist == null) return MediaMetadata.EMPTY;
            return new MediaMetadata.Builder().setTitle(title).setArtist(artist).build();
        }
    }
}
