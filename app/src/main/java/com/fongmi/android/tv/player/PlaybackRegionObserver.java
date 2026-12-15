/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.fongmi.android.tv.player;

import androidx.media3.common.Timeline;
import androidx.media3.common.MediaItem;

import androidx.media3.common.C;
import androidx.media3.common.Player;

import static androidx.media3.common.util.Assertions.checkArgument;

import androidx.annotation.Nullable;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.HandlerWrapper;
import androidx.media3.common.util.UnstableApi;
import com.google.common.base.Predicate;
import com.google.common.collect.ImmutableList;
import java.util.List;
import java.util.Objects;

/** Observes the entry into application-defined regions of a single playback window. */
@UnstableApi
public final class PlaybackRegionObserver<T> implements Player.Listener, AutoCloseable {

  /** A region in playback time, with an exclusive end or {@link C#TIME_UNSET} for an open end. */
  public static final class Region<T> {
    private final long startMs;
    private final long endMs;
    private final T value;

    public Region(long startMs, long endMs, T value) {
      checkArgument(startMs >= 0 && (endMs == C.TIME_UNSET || endMs > startMs));
      this.startMs = startMs;
      this.endMs = endMs;
      this.value = value;
    }

    private boolean containsPosition(long positionMs) {
      return positionMs >= startMs && (endMs == C.TIME_UNSET || positionMs < endMs);
    }
  }

  private final Player player;
  private final HandlerWrapper handler;
  private final Timeline.Window window;
  private final Runnable refresh;
  @Nullable private final Object windowUid;
  private final ImmutableList<Region<T>> regions;
  private final Predicate<T> onEntry;
  @Nullable private Region<T> active;
  private boolean closed;

  /**
   * Observes the player's current window on its application looper. The first region in list order
   * wins when regions overlap. Returning false from {@code onEntry} allows a later player event to
   * retry the entry.
   */
  public PlaybackRegionObserver(
      Player player, Clock clock, List<Region<T>> regions, Predicate<T> onEntry) {
    this.player = player;
    this.regions = ImmutableList.copyOf(regions);
    this.onEntry = onEntry;
    window = new Timeline.Window();
    windowUid = getCurrentWindowUid();
    handler = clock.createHandler(player.getApplicationLooper(), /* callback= */ null);
    refresh = this::refresh;
    player.addListener(this);
    handler.post(refresh);
  }

  @Override
  public void onMediaItemTransition(
      @Nullable MediaItem mediaItem, @Player.MediaItemTransitionReason int reason) {
    active = null;
  }

  @Override
  public void onPositionDiscontinuity(
      Player.PositionInfo oldPosition,
      Player.PositionInfo newPosition,
      @Player.DiscontinuityReason int reason) {
    @Nullable Region<T> activeRegion = active;
    if (activeRegion != null
        && (!activeRegion.containsPosition(oldPosition.contentPositionMs)
            || !activeRegion.containsPosition(newPosition.contentPositionMs))) {
      active = null;
    }
  }

  @Override
  public void onEvents(Player player, Player.Events events) {
    if (closed) {
      return;
    }
    if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
        && player.getPlaybackState() == Player.STATE_ENDED) {
      active = null;
    }
    if (events.containsAny(
        Player.EVENT_MEDIA_ITEM_TRANSITION,
        Player.EVENT_POSITION_DISCONTINUITY,
        Player.EVENT_PLAYBACK_STATE_CHANGED,
        Player.EVENT_TIMELINE_CHANGED,
        Player.EVENT_IS_PLAYING_CHANGED,
        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
      handler.removeCallbacks(refresh);
      handler.post(refresh);
    }
  }

  /** Returns whether this observer still applies to the given player's current window. */
  public boolean isObserving(@Nullable Player player) {
    return !closed
        && this.player == player
        && windowUid != null
        && Objects.equals(windowUid, getCurrentWindowUid());
  }

  @Override
  public void close() {
    closed = true;
    player.removeListener(this);
    handler.removeCallbacks(refresh);
  }

  private void refresh() {
    if (!isObserving(player)
        || player.getPlaybackState() != Player.STATE_READY
        || player.isPlayingAd()) {
      return;
    }
    long positionMs = player.getCurrentPosition();
    long nextBoundaryMs = Long.MAX_VALUE;
    @Nullable Region<T> current = null;
    for (int i = 0; i < regions.size(); i++) {
      Region<T> region = regions.get(i);
      if (region.containsPosition(positionMs)) {
        if (current == null) {
          current = region;
        }
        if (region.endMs != C.TIME_UNSET) {
          nextBoundaryMs = Math.min(nextBoundaryMs, region.endMs);
        }
      } else if (positionMs < region.startMs) {
        nextBoundaryMs = Math.min(nextBoundaryMs, region.startMs);
      }
    }
    if (nextBoundaryMs != Long.MAX_VALUE && player.isPlaying()) {
      long delayMs =
          (long)
              Math.ceil(
                  (nextBoundaryMs - positionMs) / (double) player.getPlaybackParameters().speed);
      handler.postDelayed(refresh, Math.max(1, delayMs));
    }
    if (current != active) {
      active = current;
      if (current != null && !onEntry.apply(current.value)) {
        active = null;
      }
    }
  }

  private @Nullable Object getCurrentWindowUid() {
    Timeline timeline = player.getCurrentTimeline();
    int index = player.getCurrentMediaItemIndex();
    return index >= 0 && index < timeline.getWindowCount()
        ? timeline.getWindow(index, window).uid
        : null;
  }
}
