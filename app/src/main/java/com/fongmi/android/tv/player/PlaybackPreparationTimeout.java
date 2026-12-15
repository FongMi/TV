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

import androidx.media3.common.MediaItem;

import androidx.media3.common.Player;

import androidx.annotation.Nullable;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.HandlerWrapper;
import androidx.media3.common.util.UnstableApi;

/** Enforces an application-provided deadline for a media item's preparation. */
@UnstableApi
public final class PlaybackPreparationTimeout {

  private final Clock clock;
  @Nullable private Attempt pending;

  public PlaybackPreparationTimeout(Clock clock) {
    this.clock = clock;
  }

  /**
   * Starts a deadline after a player begins preparing.
   *
   * <p>Call this on the player's application looper. Replacing the deadline cancels the previous
   * attempt. A negative duration disables the deadline. A player that is no longer buffering does
   * not need a deadline.
   */
  public void start(Player player, long timeoutMs, Runnable onTimeout) {
    cancel();
    if (timeoutMs < 0 || !isPreparing(player)) {
      return;
    }
    Attempt attempt = new Attempt(player, onTimeout);
    pending = attempt;
    player.addListener(attempt);
    attempt.handler.postDelayed(attempt, timeoutMs);
  }

  /** Cancels the current deadline on the player's application looper. */
  public void cancel() {
    @Nullable Attempt attempt = pending;
    if (attempt == null) {
      return;
    }
    pending = null;
    attempt.handler.removeCallbacks(attempt);
    attempt.player.removeListener(attempt);
  }

  private static boolean isPreparing(Player player) {
    return player.getPlaybackState() == Player.STATE_BUFFERING
        && (!player.isCommandAvailable(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            );
  }

  private final class Attempt implements Runnable, Player.Listener {

    private final Player player;
    private final HandlerWrapper handler;
    private final Runnable onTimeout;

    public Attempt(Player player, Runnable onTimeout) {
      this.player = player;
      this.onTimeout = onTimeout;
      handler = clock.createHandler(player.getApplicationLooper(), /* callback= */ null);
    }

    @Override
    public void onPlaybackStateChanged(@Player.State int playbackState) {
      // An error listener may have already restarted preparation before delivery of STATE_IDLE.
      if (pending == this
          && (playbackState == Player.STATE_READY
              || playbackState == Player.STATE_ENDED
              || (playbackState == Player.STATE_IDLE
                  && player.getPlaybackState() == Player.STATE_IDLE))) {
        cancel();
      }
    }

    @Override
    public void onMediaItemTransition(
        @Nullable MediaItem mediaItem, @Player.MediaItemTransitionReason int reason) {
      if (pending == this) {
        cancel();
      }
    }

    @Override
    public void run() {
      if (pending != this) {
        return;
      }
      cancel();
      if (isPreparing(player)) {
        onTimeout.run();
      }
    }
  }
}
