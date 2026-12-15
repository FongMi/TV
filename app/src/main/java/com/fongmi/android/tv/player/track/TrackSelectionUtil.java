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
package com.fongmi.android.tv.player.track;

import androidx.media3.common.util.UnstableApi;

import static com.google.common.base.Preconditions.checkNotNull;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import java.util.ArrayList;
import java.util.List;

/**
 * Track selection operations using the {@link Player} interface.
 *
 * <p>Methods must be called on the player's application thread. A true return value means that a
 * request was submitted, not that playback has switched. Observe {@link
 * Player.Listener#onTracksChanged(Tracks)} for the resulting selection.
 */
@UnstableApi
public final class TrackSelectionUtil {

  private TrackSelectionUtil() {}

  /**
   * Selects a supported track in a currently available group and enables its track type.
   *
   * @return Whether the group and track are available and the player accepts selection parameters.
   * @throws IndexOutOfBoundsException If {@code trackIndex} is outside {@code trackGroup}.
   */
  @CanIgnoreReturnValue
  public static boolean selectTrack(Player player, TrackGroup trackGroup, int trackIndex) {
    TrackSelectionOverride selection = new TrackSelectionOverride(trackGroup, trackIndex);
    if (!canSelectTracks(player)) {
      return false;
    }
    for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
      if (group.getMediaTrackGroup().equals(trackGroup)) {
        return group.isTrackSupported(trackIndex) && applySelection(player, selection);
      }
    }
    return false;
  }

  /**
   * Selects a track by its {@link Format#id} within {@code trackType}.
   *
   * <p>IDs are strings supplied by the player, not list indices. For an mpv-backed player, these
   * are mpv track IDs. An absent, ambiguous or unsupported ID leaves the selection unchanged.
   */
  @CanIgnoreReturnValue
  public static boolean selectTrack(Player player, @C.TrackType int trackType, String trackId) {
    checkNotNull(trackId);
    if (!canSelectTracks(player)) {
      return false;
    }
    @Nullable
    TrackSelectionOverride selection = findSelection(player.getCurrentTracks(), trackType, trackId);
    return selection != null && applySelection(player, selection);
  }

  /**
   * Cycles supported tracks of {@code trackType} in group and track order, wrapping at either end.
   *
   * <p>If {@code includeDisabled} is true, disabling the track type is an additional position after
   * the last track. Otherwise only supported tracks are selected. With no current selection,
   * cycling selects the first track when {@code forward} is true and the last track otherwise.
   * Pending explicit selections take precedence over the last reported playback selection. For an
   * adaptive selection, cycling advances past its last selected track when moving forward, or its
   * first selected track when moving backward.
   *
   * @return Whether a request was submitted. Returns false if there are no supported tracks or the
   *     required player commands are unavailable.
   */
  @CanIgnoreReturnValue
  public static boolean cycleTrack(
      Player player, @C.TrackType int trackType, boolean forward, boolean includeDisabled) {
    if (!canSelectTracks(player)) {
      return false;
    }
    Tracks tracks = player.getCurrentTracks();
    List<TrackSelectionOverride> selections = new ArrayList<>();
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getType() != trackType) {
        continue;
      }
      for (int i = 0; i < group.length; i++) {
        if (group.isTrackSupported(i)) {
          selections.add(new TrackSelectionOverride(group.getMediaTrackGroup(), i));
        }
      }
    }
    return cycleTrack(player, tracks, trackType, selections, forward, includeDisabled);
  }

  /**
   * Cycles a supplied list of {@link Format#id track IDs} in the given order.
   *
   * <p>The list must be non-empty and contain distinct, unambiguous, currently supported IDs of
   * {@code trackType}. Otherwise no request is submitted. Direction and disabling behave as in
   * {@link #cycleTrack(Player, int, boolean, boolean)}.
   */
  @CanIgnoreReturnValue
  public static boolean cycleTrack(
      Player player,
      @C.TrackType int trackType,
      List<String> trackIds,
      boolean forward,
      boolean includeDisabled) {
    if (!canSelectTracks(player)) {
      return false;
    }
    Tracks tracks = player.getCurrentTracks();
    List<TrackSelectionOverride> selections = new ArrayList<>();
    for (String trackId : trackIds) {
      @Nullable
      TrackSelectionOverride selection = findSelection(tracks, trackType, checkNotNull(trackId));
      if (selection == null || selections.contains(selection)) {
        return false;
      }
      selections.add(selection);
    }
    return cycleTrack(player, tracks, trackType, selections, forward, includeDisabled);
  }

  /**
   * Enables or disables a track type without changing its overrides or other selection settings.
   */
  @CanIgnoreReturnValue
  public static boolean setTrackTypeDisabled(
      Player player, @C.TrackType int trackType, boolean disabled) {
    if (!player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) {
      return false;
    }
    player.setTrackSelectionParameters(
        player
            .getTrackSelectionParameters()
            .buildUpon()
            .setTrackTypeDisabled(trackType, disabled)
            .build());
    return true;
  }

  /**
   * Enables a track type and clears its explicit overrides, restoring selection by the existing
   * language preferences and other constraints.
   */
  @CanIgnoreReturnValue
  public static boolean resetTrackSelection(Player player, @C.TrackType int trackType) {
    if (!player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) {
      return false;
    }
    player.setTrackSelectionParameters(
        player
            .getTrackSelectionParameters()
            .buildUpon()
            .clearOverridesOfType(trackType)
            .setTrackTypeDisabled(trackType, false)
            .build());
    return true;
  }

  private static boolean canSelectTracks(Player player) {
    return player.isCommandAvailable(Player.COMMAND_GET_TRACKS)
        && player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS);
  }

  @Nullable
  private static TrackSelectionOverride findSelection(
      Tracks tracks, @C.TrackType int trackType, String trackId) {
    @Nullable TrackSelectionOverride selection = null;
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getType() != trackType) {
        continue;
      }
      for (int i = 0; i < group.length; i++) {
        if (trackId.equals(group.getTrackFormat(i).id)) {
          if (selection != null || !group.isTrackSupported(i)) {
            return null;
          }
          selection = new TrackSelectionOverride(group.getMediaTrackGroup(), i);
        }
      }
    }
    return selection;
  }

  private static boolean cycleTrack(
      Player player,
      Tracks tracks,
      @C.TrackType int trackType,
      List<TrackSelectionOverride> selections,
      boolean forward,
      boolean includeDisabled) {
    if (selections.isEmpty()) {
      return false;
    }
    TrackSelectionParameters parameters = player.getTrackSelectionParameters();
    @Nullable TrackSelectionOverride requested = null;
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getType() == trackType) {
        @Nullable
        TrackSelectionOverride override = parameters.overrides.get(group.getMediaTrackGroup());
        if (override != null && (requested == null || requested.trackIndices.isEmpty())) {
          requested = override;
        }
      }
    }
    int currentIndex = C.INDEX_UNSET;
    if (!parameters.disabledTrackTypes.contains(trackType)) {
      for (int i = 0; i < selections.size(); i++) {
        TrackSelectionOverride selection = selections.get(i);
        boolean selected;
        if (requested != null) {
          selected =
              requested.mediaTrackGroup.equals(selection.mediaTrackGroup)
                  && requested.trackIndices.contains(selection.trackIndices.get(0));
        } else {
          selected = isSelected(tracks, selection);
        }
        if (selected) {
          currentIndex = i;
          if (!forward) {
            break;
          }
        }
      }
    }
    int count = selections.size() + (includeDisabled ? 1 : 0);
    int nextIndex =
        currentIndex == C.INDEX_UNSET
            ? (forward ? 0 : selections.size() - 1)
            : (currentIndex + (forward ? 1 : count - 1)) % count;
    return nextIndex == selections.size()
        ? setTrackTypeDisabled(player, trackType, true)
        : applySelection(player, selections.get(nextIndex));
  }

  /** Returns the first selected track of the requested type, or null if none is selected. */
  @Nullable
  public static TrackSelectionOverride getFirstSelectedTrack(Tracks tracks, @C.TrackType int type) {
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getType() != type || !group.isSelected()) {
        continue;
      }
      for (int index = 0; index < group.length; index++) {
        if (group.isTrackSelected(index)) {
          return new TrackSelectionOverride(group.getMediaTrackGroup(), index);
        }
      }
    }
    return null;
  }

  private static boolean isSelected(Tracks tracks, TrackSelectionOverride selection) {
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getMediaTrackGroup().equals(selection.mediaTrackGroup)) {
        return group.isTrackSelected(selection.trackIndices.get(0));
      }
    }
    return false;
  }

  private static boolean applySelection(Player player, TrackSelectionOverride selection) {
    player.setTrackSelectionParameters(
        player
            .getTrackSelectionParameters()
            .buildUpon()
            .setTrackTypeDisabled(selection.getType(), false)
            .setOverrideForType(selection)
            .build());
    return true;
  }
}
