/*
 * Copyright (C) 2026 The Android Open Source Project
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

import androidx.media3.common.Player;
import androidx.media3.common.C;

import androidx.media3.common.util.UnstableApi;

/** Tracks when the current media item finishes playing, including disc navigation. */
@UnstableApi
public final class PlaybackCompletion {

  private boolean ended;

  /**
   * Returns whether playback just completed. Call from {@link Player.Listener#onEvents} on the
   * application thread.
   */
  public boolean update(Player player, Player.Events events) {
    if (!events.containsAny(
        Player.EVENT_PLAYBACK_STATE_CHANGED,
        Player.EVENT_MEDIA_ITEM_TRANSITION)) {
      return false;
    }
    boolean isEnded =
        player.getPlaybackState() == Player.STATE_ENDED
            && player.getCurrentMediaItem() != null;
    boolean completed = isEnded && !ended;
    ended = isEnded;
    return completed;
  }

  /** Clears the last completion when playback is replaced outside the event stream. */
  public void reset() {
    ended = false;
  }
}
