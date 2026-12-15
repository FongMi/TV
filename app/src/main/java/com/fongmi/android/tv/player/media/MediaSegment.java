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
package com.fongmi.android.tv.player.media;

import androidx.media3.common.C;

import static com.google.common.base.Preconditions.checkArgument;

import android.net.Uri;
import androidx.annotation.RestrictTo;
import androidx.media3.common.util.UnstableApi;

/** A whole source with a known initial duration in a concatenated media item. */
@UnstableApi
public final class MediaSegment {

  /** Segment URIs retained in request extras when a player encodes them in a transport URI. */
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
  public static final String EXTRA_URIS = "com.fongmi.android.tv.player.media.MediaSegment.uris";

  public final Uri uri;
  public final long durationMs;

  /** Creates a segment whose duration can be represented in microseconds. */
  public MediaSegment(Uri uri, long durationMs) {
    checkArgument(
        !uri.toString().isEmpty() && durationMs > 0 && durationMs <= Long.MAX_VALUE / 1000);
    this.uri = uri;
    this.durationMs = durationMs;
  }

  /** Returns the cumulative duration after appending this segment. */
  public long endPositionMs(long startPositionMs) {
    checkArgument(startPositionMs >= 0 && durationMs <= Long.MAX_VALUE / 1000 - startPositionMs);
    return startPositionMs + durationMs;
  }
}
