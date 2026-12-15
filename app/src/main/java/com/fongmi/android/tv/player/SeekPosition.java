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

import androidx.media3.common.util.UnstableApi;
import com.google.common.math.LongMath;

/** Resolves seek targets in a single media item or projected playback window. */
@UnstableApi
public final class SeekPosition {

  /** The interpretation of a requested seek position. */
  public enum Mode {
    /** A position in milliseconds. A negative value is relative to the end of the window. */
    ABSOLUTE,
    /** An offset from the current position, in milliseconds. */
    RELATIVE,
    /** A position expressed as a percentage of the window duration. */
    ABSOLUTE_PERCENT,
    /** An offset from the current position expressed as a percentage of the window duration. */
    RELATIVE_PERCENT
  }

  private SeekPosition() {}

  /**
   * Returns the bounded target for an offset, or {@link C#TIME_UNSET} if the position is unknown.
   */
  public static long offsetMs(long positionMs, long durationMs, long offsetMs) {
    return positionMs == C.TIME_UNSET
        ? C.TIME_UNSET
        : clampToWindow(LongMath.saturatedAdd(positionMs, offsetMs), durationMs);
  }

  /**
   * Returns the bounded target, or {@link C#TIME_UNSET} when the inputs cannot resolve a position.
   * The duration can be unknown for relative seeks and non-negative absolute positions.
   */
  public static long resolveMs(long positionMs, long durationMs, Mode mode, double value) {
    if (positionMs == C.TIME_UNSET
        || (durationMs == C.TIME_UNSET
            && mode != Mode.RELATIVE
            && (mode != Mode.ABSOLUTE || value < 0))) {
      return C.TIME_UNSET;
    }
    double targetMs;
    switch (mode) {
      case ABSOLUTE:
        targetMs = value < 0 ? durationMs + value : value;
        break;
      case RELATIVE:
        targetMs = positionMs + value;
        break;
      case ABSOLUTE_PERCENT:
        targetMs = durationMs * value / 100;
        break;
      case RELATIVE_PERCENT:
        targetMs = positionMs + durationMs * value / 100;
        break;
      default:
        throw new IllegalStateException();
    }
    return targetMs > Long.MIN_VALUE && targetMs < Long.MAX_VALUE
        ? clampToWindow(Math.round(targetMs), durationMs)
        : C.TIME_UNSET;
  }

  private static long clampToWindow(long positionMs, long durationMs) {
    long boundedPositionMs = Math.max(0, positionMs);
    return durationMs == C.TIME_UNSET ? boundedPositionMs : Math.min(durationMs, boundedPositionMs);
  }
}
