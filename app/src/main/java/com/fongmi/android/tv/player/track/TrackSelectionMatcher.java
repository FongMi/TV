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

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import com.google.common.base.Predicate;
import java.util.Locale;

/** Finds the current track corresponding to a previously selected track. */
@UnstableApi
public final class TrackSelectionMatcher {

  private TrackSelectionMatcher() {}

  /** Returns the zero-based ordinal among all tracks of this type, or {@link C#INDEX_UNSET}. */
  public static int getTrackOrdinal(Tracks tracks, TrackSelectionOverride selection) {
    if (selection.trackIndices.size() != 1) {
      return C.INDEX_UNSET;
    }
    int ordinal = 0;
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getType() == selection.getType()) {
        if (group.getMediaTrackGroup().equals(selection.mediaTrackGroup)) {
          return ordinal + selection.trackIndices.get(0);
        }
        ordinal += group.length;
      }
    }
    return C.INDEX_UNSET;
  }

  /**
   * Returns the matching track, or null if the saved identity does not identify a current track.
   *
   * <p>Exact matches take precedence. Text tracks can also match language, label and MIME type. The
   * ordinal breaks ties and can identify a track with no saved label or language.
   */
  @Nullable
  public static TrackSelectionOverride find(
      Tracks tracks,
      @C.TrackType int trackType,
      int previousOrdinal,
      @Nullable String previousLabel,
      @Nullable String previousLanguage,
      @Nullable String previousMimeType,
      Predicate<Format> exactMatch) {
    @Nullable Candidate firstExactMatch = null;
    @Nullable Candidate ordinalMatch = null;
    @Nullable Candidate semanticMatch = null;
    int bestScore = 0;
    int bestDistance = Integer.MAX_VALUE;
    int ordinal = 0;
    @Nullable String label = normalize(previousLabel);
    @Nullable String language = normalizeLanguage(previousLanguage);
    @Nullable String mimeType = normalize(previousMimeType);
    for (Tracks.Group group : tracks.getGroups()) {
      if (group.getType() != trackType) {
        continue;
      }
      for (int i = 0; i < group.length; i++, ordinal++) {
        if (trackType == C.TRACK_TYPE_TEXT
            && !group.isTrackSupported(i, /* allowExceedsCapabilities= */ true)) {
          continue;
        }
        Format format = group.getTrackFormat(i);
        if (exactMatch.apply(format)) {
          if (ordinal == previousOrdinal) {
            return new Candidate(group, i).toOverride();
          }
          if (firstExactMatch == null) {
            firstExactMatch = new Candidate(group, i);
          }
        }
        if (ordinal == previousOrdinal) {
          ordinalMatch = new Candidate(group, i);
        }
        if (trackType == C.TRACK_TYPE_TEXT) {
          int score = getMatchScore(label, language, mimeType, format);
          int distance = Math.abs(ordinal - previousOrdinal);
          if (score > bestScore || (score == bestScore && score > 0 && distance < bestDistance)) {
            semanticMatch = new Candidate(group, i);
            bestScore = score;
            bestDistance = distance;
          }
        }
      }
    }
    if (firstExactMatch != null) {
      return firstExactMatch.toOverride();
    }
    if (semanticMatch != null) {
      return semanticMatch.toOverride();
    }
    return label == null && language == null && ordinalMatch != null
        ? ordinalMatch.toOverride()
        : null;
  }

  private static int getMatchScore(
      @Nullable String label, @Nullable String language, @Nullable String mimeType, Format format) {
    @Nullable String candidateLanguage = normalizeLanguage(format.language);
    boolean labelMatches = label != null && label.equals(normalize(format.label));
    boolean languageMatches = language != null && language.equals(candidateLanguage);
    if (language != null && candidateLanguage != null && !languageMatches) {
      return 0;
    }
    boolean mimeTypeMatches = mimeType != null && mimeType.equals(normalize(format.sampleMimeType));
    if (languageMatches) {
      return 4 + (labelMatches ? 2 : 0) + (mimeTypeMatches ? 1 : 0);
    }
    if (labelMatches) {
      return 2 + (mimeTypeMatches ? 1 : 0);
    }
    return label == null && language == null && mimeTypeMatches ? 1 : 0;
  }

  private static @Nullable String normalize(@Nullable CharSequence value) {
    if (value == null) {
      return null;
    }
    String normalized = value.toString().trim();
    return normalized.isEmpty() ? null : normalized.toLowerCase(Locale.ROOT);
  }

  private static @Nullable String normalizeLanguage(@Nullable String language) {
    @Nullable String normalized = normalize(language);
    return C.LANGUAGE_UNDETERMINED.equals(normalized) ? null : normalized;
  }

  private static final class Candidate {

    private final Tracks.Group group;
    private final int trackIndex;

    private Candidate(Tracks.Group group, int trackIndex) {
      this.group = group;
      this.trackIndex = trackIndex;
    }

    private TrackSelectionOverride toOverride() {
      return new TrackSelectionOverride(group.getMediaTrackGroup(), trackIndex);
    }
  }
}
