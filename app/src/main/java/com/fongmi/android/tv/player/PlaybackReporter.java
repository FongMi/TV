package com.fongmi.android.tv.player;

import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.fongmi.android.tv.App;
import com.github.catvod.crawler.Spider;
import com.github.catvod.utils.Task;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public final class PlaybackReporter {

    private static final long INTERVAL = 10_000;
    private static final Map<Spider, Executor> reports = new WeakHashMap<>();

    private final Supplier<Player> player;
    private final Runnable heartbeat = () -> update(false, true);
    private Target target;
    private String mediaId;
    private Session session;
    private String state;
    private long position;
    private long duration;
    private boolean canSeek;
    private boolean seeking;

    PlaybackReporter(Supplier<Player> player) {
        this.player = player;
    }

    void bind(@Nullable Target target, String mediaId) {
        this.target = target;
        this.mediaId = mediaId;
        position = 0;
        duration = 0;
        canSeek = false;
    }

    void updateMediaId(String mediaId) {
        this.mediaId = mediaId;
    }

    void clear() {
        Player current = player.get();
        if (session != null && matches(current) && current.getPlaybackState() != Player.STATE_IDLE) readPosition(current);
        finish(position, duration);
        target = null;
        mediaId = null;
    }

    void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
        if (target == null || !matches(oldPosition.mediaItem) || !matches(newPosition.mediaItem) || oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return;
        if (reason == Player.DISCONTINUITY_REASON_SEEK) seeking = true;
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && newPosition.positionMs < oldPosition.positionMs) finish(oldPosition.positionMs, duration);
    }

    void onEvents() {
        boolean seek = seeking;
        seeking = false;
        update(seek, false);
    }

    void finish(long position, long duration) {
        if (session != null) {
            App.removeCallbacks(heartbeat);
            session.send("stop", "stopped", position >= 0 ? position : this.position, duration > 0 ? duration : this.duration, canSeek);
            session = null;
            state = null;
        }
        seeking = false;
    }

    private void update(boolean seek, boolean periodic) {
        if (target == null) return;
        Player current = player.get();
        if (!matches(current) || current.getPlaybackState() == Player.STATE_IDLE) {
            finish(position, duration);
            return;
        }
        readPosition(current);
        if (current.getPlaybackState() == Player.STATE_ENDED) {
            finish(position, duration);
            return;
        }
        String next = stateOf(current);
        if (session == null) {
            if (!current.isPlaying()) return;
            session = new Session(target);
            send("start", next);
        } else {
            boolean stateChanged = !next.equals(state);
            if (stateChanged) send(next.equals("paused") ? "pause" : state.equals("paused") ? "resume" : "state", next);
            if (seek) send("seek", next);
            else if (periodic && !stateChanged) send("progress", next);
        }
    }

    private boolean matches(@Nullable Player player) {
        return player != null && matches(player.getCurrentMediaItem());
    }

    private boolean matches(@Nullable MediaItem item) {
        return item != null && item.mediaId.equals(mediaId);
    }

    private void readPosition(Player current) {
        position = current.getCurrentPosition();
        long currentDuration = current.getDuration();
        if (currentDuration > 0) duration = currentDuration;
        canSeek = current.isCurrentMediaItemSeekable();
    }

    private static String stateOf(Player player) {
        if (!player.getPlayWhenReady() || player.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return "paused";
        return player.getPlaybackState() == Player.STATE_BUFFERING ? "buffering" : "playing";
    }

    private void send(String event, String state) {
        this.state = state;
        session.send(event, state, position, duration, canSeek);
        App.post(heartbeat, INTERVAL);
    }

    private static synchronized Executor reportExecutor(Spider spider) {
        return reports.computeIfAbsent(spider, ignored -> MoreExecutors.newSequentialExecutor(Task.largeExecutor()));
    }

    public interface Action {

        String send(String action) throws Exception;
    }

    public record Target(Spider spider, Action action, JsonObject item) {
    }

    private static final class Session {

        private final Target target;
        private final Executor executor;
        private final String id = UUID.randomUUID().toString();
        private final AtomicBoolean periodicQueued = new AtomicBoolean();
        private boolean denied;

        Session(Target target) {
            this.target = target;
            this.executor = reportExecutor(target.spider());
        }

        void send(String event, String state, long position, long duration, boolean canSeek) {
            boolean periodic = event.equals("progress");
            if (periodic && !periodicQueued.compareAndSet(false, true)) return;
            executor.execute(() -> {
                try {
                    if (!denied) sendReport(event, state, position, duration, canSeek);
                } finally {
                    if (periodic) periodicQueued.set(false);
                }
            });
        }

        private void sendReport(String event, String state, long position, long duration, boolean canSeek) {
            JsonObject action = new JsonObject();
            action.addProperty("type", "playbackReport");
            action.add("item", target.item());
            action.addProperty("sessionId", id);
            action.addProperty("event", event);
            action.addProperty("state", state);
            action.addProperty("positionMs", Math.max(0, position));
            action.addProperty("durationMs", Math.max(0, duration));
            action.addProperty("canSeek", canSeek);
            try {
                String response = target.action().send(action.toString());
                int code = JsonParser.parseString(response).getAsJsonObject().get("code").getAsInt();
                denied = code == 401 || code == 403;
                if (code < 200 || code >= 300) Log.w("TV-Playback", "Playback report " + event + " failed: HTTP " + code);
            } catch (Exception e) {
                Log.w("TV-Playback", "Playback report " + event + " failed: " + e.getClass().getSimpleName());
            }
        }
    }
}
