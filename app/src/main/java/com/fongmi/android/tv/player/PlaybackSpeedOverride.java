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

import androidx.media3.common.Player;
import androidx.media3.common.PlaybackParameters;

import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;

/** Applies a temporary speed and restores the original speed on the same player. */
@UnstableApi
public final class PlaybackSpeedOverride {

  @Nullable private Player owner;
  private float previousSpeed;

  /** Applies a temporary speed, preserving the original speed for repeated updates. */
  public boolean start(Player player, float speed) {
    if (!player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
      return false;
    }
    PlaybackParameters parameters = player.getPlaybackParameters();
    if (owner != player) {
      owner = player;
      previousSpeed = parameters.speed;
    }
    player.setPlaybackParameters(parameters.withSpeed(speed));
    return true;
  }

  /** Restores the original speed if this player still owns the override. */
  public void restore(@Nullable Player player) {
    if (player == null || owner != player) {
      return;
    }
    clear();
    if (player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
      player.setPlaybackParameters(player.getPlaybackParameters().withSpeed(previousSpeed));
    }
  }

  /** Forgets the override without changing playback parameters. */
  public void clear() {
    owner = null;
  }
}
