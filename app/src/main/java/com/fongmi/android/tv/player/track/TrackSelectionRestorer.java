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
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.NullableType;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import com.google.common.base.Function;
import com.google.common.base.Predicate;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Restores track choices for a playlist entry when their track groups become available. */
@UnstableApi
public final class TrackSelectionRestorer {

  /** Identifies a track choice and resolves it against the available tracks. */
  public static final class Selection {

    private final @C.TrackType int trackType;
    private final boolean secondary;
    private final boolean selected;
    private final Function<Tracks, @NullableType TrackSelectionOverride> resolver;

    /**
     * @param trackType The track type being restored.
     * @param secondary Whether the selection applies to the secondary text output.
     * @param selected Whether the matching track should be selected.
     * @param resolver Finds the applicable override for the available tracks, or returns {@code
     *     null} if the matching track is not yet available. A disabled secondary selection does not
     *     need a track match.
     */
    public Selection(
        @C.TrackType int trackType,
        boolean secondary,
        boolean selected,
        Function<Tracks, @NullableType TrackSelectionOverride> resolver) {
      this.trackType = trackType;
      this.secondary = secondary;
      this.selected = selected;
      this.resolver = resolver;
    }
  }

  private final List<Selection> pending = new ArrayList<>();
  private final Timeline.Window window = new Timeline.Window();
  @Nullable private WeakReference<Player> owner;
  @Nullable private Object windowUid;
  private long revision;
  private long secondarySelectionRevision;
  @Nullable private Set<Integer> primaryCancellationsDuringReset;

  /**
   * Resolves a saved primary track choice after matching its format or position. Disabled text may
   * apply to any text group when the original track is absent.
   */
  @Nullable
  public static TrackSelectionOverride resolvePrimaryOverride(
      Tracks tracks,
      @C.TrackType int trackType,
      boolean selected,
      @Nullable TrackSelectionOverride match) {
    if (selected) {
      return match;
    }
    if (match != null) {
      return new TrackSelectionOverride(match.mediaTrackGroup, ImmutableList.of());
    }
    if (trackType == C.TRACK_TYPE_TEXT) {
      for (Tracks.Group group : tracks.getGroups()) {
        if (group.getType() == trackType) {
          return new TrackSelectionOverride(group.getMediaTrackGroup(), ImmutableList.of());
        }
      }
    }
    return null;
  }

  /**
   * Applies the saved selections for the current playlist entry and retains unresolved selections.
   *
   * <p>The player must support {@link Player#COMMAND_GET_TIMELINE}.
   */
  public void restore(
      Player player,
      List<Selection> selections,
      Consumer<@NullableType TrackSelectionOverride> setSecondarySelection) {
    restore(player, selections, setSecondarySelection, selection -> true);
  }

  /** Applies saved choices and retries a rejected secondary selection on later track updates. */
  public void restore(
      Player player,
      List<Selection> selections,
      Consumer<@NullableType TrackSelectionOverride> setSecondarySelection,
      Predicate<TrackSelectionOverride> isSecondarySelectionAccepted) {
    clear();
    windowUid = getCurrentWindowUid(player);
    if (windowUid == null) {
      return;
    }
    owner = new WeakReference<>(player);
    long restoreRevision = revision;
    long secondaryRevision = secondarySelectionRevision;
    Set<Integer> primaryTrackTypesToPreserve = new HashSet<>();
    for (Selection selection : selections) {
      if (selection.secondary) {
        primaryCancellationsDuringReset = primaryTrackTypesToPreserve;
        try {
          setSecondarySelection.accept(null);
        } finally {
          if (primaryCancellationsDuringReset == primaryTrackTypesToPreserve) {
            primaryCancellationsDuringReset = null;
          }
        }
        break;
      }
    }
    if (!isCurrent(player, restoreRevision)) {
      return;
    }
    for (Selection selection : selections) {
      if (selection.secondary
          ? secondaryRevision == secondarySelectionRevision
          : !primaryTrackTypesToPreserve.contains(selection.trackType)) {
        pending.add(selection);
      }
    }
    apply(
        player,
        player.getCurrentTracks(),
        setSecondarySelection,
        isSecondarySelectionAccepted,
        primaryTrackTypesToPreserve);
  }

  /** Applies unresolved selections when the player being restored publishes additional tracks. */
  public void onTracksChanged(
      Player player,
      Tracks tracks,
      Consumer<@NullableType TrackSelectionOverride> setSecondarySelection) {
    onTracksChanged(player, tracks, setSecondarySelection, selection -> true);
  }

  /** Rechecks pending choices, retaining a secondary selection until the player accepts it. */
  public void onTracksChanged(
      Player player,
      Tracks tracks,
      Consumer<@NullableType TrackSelectionOverride> setSecondarySelection,
      Predicate<TrackSelectionOverride> isSecondarySelectionAccepted) {
    if (pending.isEmpty() || owner == null || owner.get() != player) {
      return;
    }
    if (!Objects.equals(windowUid, getCurrentWindowUid(player))) {
      clear();
    } else if (!tracks.isEmpty()) {
      apply(
          player,
          tracks,
          setSecondarySelection,
          isSecondarySelectionAccepted,
          /* primaryTrackTypesToPreserve= */ null);
    }
  }

  /** Cancels a pending restoration for a track output explicitly changed by the caller. */
  public void cancel(@C.TrackType int trackType, boolean secondary) {
    if (secondary && trackType == C.TRACK_TYPE_TEXT) {
      secondarySelectionRevision++;
    } else if (!secondary && primaryCancellationsDuringReset != null) {
      primaryCancellationsDuringReset.add(trackType);
    }
    Iterables.removeIf(
        pending, selection -> selection.trackType == trackType && selection.secondary == secondary);
  }

  /** Discards any selections awaiting tracks. */
  public void clear() {
    revision++;
    owner = null;
    windowUid = null;
    primaryCancellationsDuringReset = null;
    pending.clear();
  }

  private boolean isCurrent(Player player, long restoreRevision) {
    return revision == restoreRevision
        && owner != null
        && owner.get() == player
        && Objects.equals(windowUid, getCurrentWindowUid(player));
  }

  @Nullable
  private Object getCurrentWindowUid(Player player) {
    Timeline timeline = player.getCurrentTimeline();
    return timeline.isEmpty()
        ? null
        : timeline.getWindow(player.getCurrentMediaItemIndex(), window).uid;
  }

  private void apply(
      Player player,
      Tracks tracks,
      Consumer<@NullableType TrackSelectionOverride> setSecondarySelection,
      Predicate<TrackSelectionOverride> isSecondarySelectionAccepted,
      @Nullable Set<Integer> primaryTrackTypesToPreserve) {
    long restoreRevision = revision;
    long secondaryRevision = secondarySelectionRevision;
    Map<Integer, TrackSelectionOverride> overrides = new HashMap<>();
    @Nullable Selection secondary = null;
    @Nullable TrackSelectionOverride secondaryOverride = null;
    for (Iterator<Selection> iterator = pending.iterator(); iterator.hasNext(); ) {
      Selection selection = iterator.next();
      if (selection.secondary && !selection.selected) {
        iterator.remove();
        continue;
      }
      @Nullable TrackSelectionOverride override = selection.resolver.apply(tracks);
      if (override == null || !isSupported(tracks, override)) {
        continue;
      }
      if (selection.secondary) {
        secondary = selection;
        secondaryOverride = override;
      } else if (selection.selected || !overrides.containsKey(selection.trackType)) {
        overrides.put(selection.trackType, override);
      }
      iterator.remove();
    }
    if (primaryTrackTypesToPreserve != null || !overrides.isEmpty()) {
      TrackSelectionParameters parameters = player.getTrackSelectionParameters();
      TrackSelectionParameters.Builder builder = parameters.buildUpon();
      if (primaryTrackTypesToPreserve != null) {
        resetPrimarySelections(parameters, builder, primaryTrackTypesToPreserve);
      }
      for (TrackSelectionOverride override : overrides.values()) {
        builder.setOverrideForType(override);
        if (override.getType() == C.TRACK_TYPE_TEXT && !override.trackIndices.isEmpty()) {
          builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
        }
      }
      player.setTrackSelectionParameters(builder.build());
    }
    if (secondary != null
        && secondaryOverride != null
        && secondaryRevision == secondarySelectionRevision
        && isCurrent(player, restoreRevision)) {
      setSecondarySelection.accept(secondaryOverride);
      if (secondaryRevision == secondarySelectionRevision
          && isCurrent(player, restoreRevision)
          && !isSecondarySelectionAccepted.apply(secondaryOverride)) {
        pending.add(secondary);
      }
    }
  }

  private static boolean isSupported(Tracks tracks, TrackSelectionOverride override) {
    if (override.trackIndices.isEmpty()) {
      return true;
    }
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getMediaTrackGroup().equals(override.mediaTrackGroup)) {
        for (int index : override.trackIndices) {
          if (!group.isTrackSupported(
              index, /* allowExceedsCapabilities= */ group.getType() == C.TRACK_TYPE_TEXT)) {
            return false;
          }
        }
        return true;
      }
    }
    return false;
  }

  private static void resetPrimarySelections(
      TrackSelectionParameters parameters,
      TrackSelectionParameters.Builder builder,
      Set<Integer> primaryTrackTypesToPreserve) {
    for (TrackSelectionOverride override : parameters.overrides.values()) {
      if (!primaryTrackTypesToPreserve.contains(override.getType())) {
        builder.clearOverride(override.mediaTrackGroup);
      }
    }
    for (int trackType : new int[] {C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT}) {
      if (!primaryTrackTypesToPreserve.contains(trackType)) {
        builder.setTrackTypeDisabled(trackType, false);
      }
    }
  }
}
