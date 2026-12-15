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

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;

import androidx.annotation.Nullable;
import androidx.media3.common.SimpleBasePlayer.MediaItemData;
import androidx.media3.common.SimpleBasePlayer.PositionSupplier;
import androidx.media3.common.SimpleBasePlayer.State;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import com.google.common.collect.ImmutableList;

/** Projects live and replay sources onto a single sliding, seekable window. */
@UnstableApi
public final class TimeshiftTimeline {

  private final Clock clock;
  private final Timeline.Window sourceWindow;
  @Nullable private MediaItem mediaItem;
  @Nullable private Object uid;
  private long startMs;
  private long endMs;
  private long sourceStartTimeMs;
  private boolean replaying;

  /** Creates an inactive timeline for use on the player's application thread. */
  public TimeshiftTimeline(Clock clock) {
    this.clock = clock;
    sourceWindow = new Timeline.Window();
    sourceStartTimeMs = C.TIME_UNSET;
  }

  /** Starts a new window with a stable identity until the next item is started. */
  public void start(MediaItem mediaItem) {
    clear();
    this.mediaItem = mediaItem;
    uid = new Object();
  }

  /** Clears the projected window and the source position. */
  public void clear() {
    mediaItem = null;
    uid = null;
    startMs = 0;
    endMs = 0;
    sourceStartTimeMs = C.TIME_UNSET;
    replaying = false;
  }

  /** Updates the absolute boundaries of the available window. */
  public void updateWindow(long startMs, long endMs) {
    this.startMs = startMs;
    this.endMs = endMs;
  }

  /** Returns whether the current source is replaying historical content. */
  public boolean isReplaying() {
    return replaying;
  }

  /** Resets the live position anchor when restarting the current source. */
  public void onSourceRestart() {
    if (!replaying) {
      sourceStartTimeMs = C.TIME_UNSET;
    }
  }

  /** Anchors a resolved source at its requested epoch time, or at the live edge for zero. */
  public void onSourceResolved(long timeMs) {
    replaying = timeMs != 0;
    sourceStartTimeMs = replaying ? timeMs : C.TIME_UNSET;
  }

  /** Returns the duration of the projected window. */
  public long getDurationMs() {
    return endMs - startMs;
  }

  /** Returns the current position within the projected window. */
  public long getPositionMs(Player player) {
    return projectPosition(player, player.getContentPosition());
  }

  /** Resolves a projected seek position to epoch milliseconds, with zero indicating live. */
  public long getSeekTimeMs(long positionMs) {
    return positionMs == C.TIME_UNSET || positionMs >= getDurationMs()
        ? 0
        : startMs + clamp(positionMs);
  }

  /**
   * Replaces a single content window with the projected window and its seek commands. During an ad,
   * the original state supplies the ad timeline and its available commands.
   */
  public State projectState(Player player, State state) {
    if (mediaItem == null
        || uid == null
        || state.currentAdGroupIndex != C.INDEX_UNSET
        || state.getPlaylist().size() != 1) {
      return state;
    }
    long durationUs = Util.msToUs(getDurationMs());
    MediaItemData item =
        state
            .getPlaylist()
            .get(0)
            .buildUpon()
            .setUid(uid)
            .setMediaItem(mediaItem)
            .setLiveConfiguration(MediaItem.LiveConfiguration.UNSET)
            .setIsDynamic(true)
            .setIsSeekable(true)
            .setWindowStartTimeMs(startMs)
            .setDefaultPositionUs(durationUs)
            .setDurationUs(durationUs)
            .setPositionInFirstPeriodUs(Util.msToUs(startMs))
            .setPeriods(ImmutableList.of())
            .build();
    long positionMs = getPositionMs(player);
    long bufferedPositionMs =
        Math.max(positionMs, projectPosition(player, player.getContentBufferedPosition()));
    State.Builder result =
        state
            .buildUpon()
            .setPlaylist(ImmutableList.of(item))
            .setCurrentMediaItemIndex(0)
            .setAvailableCommands(
                state
                    .availableCommands
                    .buildUpon()
                    .addAll(
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                        Player.COMMAND_SEEK_BACK,
                        Player.COMMAND_SEEK_FORWARD)
                    .build())
            .setContentPositionMs(positionMs)
            .setContentBufferedPositionMs(PositionSupplier.getConstant(bufferedPositionMs))
            .setTotalBufferedDurationMs(
                PositionSupplier.getConstant(bufferedPositionMs - positionMs));
    if (state.hasPositionDiscontinuity) {
      result.setPositionDiscontinuity(
          state.positionDiscontinuityReason,
          projectPosition(player, state.discontinuityPositionMs));
    }
    return result.build();
  }

  private long projectPosition(Player player, long positionMs) {
    if (replaying) {
      Timeline timeline = player.getCurrentTimeline();
      int currentIndex = player.getCurrentMediaItemIndex();
      if (currentIndex >= 0 && currentIndex < timeline.getWindowCount()) {
        timeline.getWindow(currentIndex, sourceWindow);
        if (sourceWindow.windowStartTimeMs != C.TIME_UNSET) {
          return clamp(sourceWindow.windowStartTimeMs + positionMs - startMs);
        }
      }
    }
    if (sourceStartTimeMs == C.TIME_UNSET) {
      if (player.getPlaybackState() != Player.STATE_READY) {
        return getDurationMs();
      }
      sourceStartTimeMs = clock.currentTimeMillis() - player.getContentPosition();
    }
    return clamp(sourceStartTimeMs + positionMs - startMs);
  }

  private long clamp(long positionMs) {
    return Util.constrainValue(positionMs, 0, getDurationMs());
  }
}
