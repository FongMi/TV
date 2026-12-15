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
import androidx.media3.common.Player;
import androidx.media3.common.MediaItem;

import android.os.Looper;
import androidx.annotation.Nullable;
import androidx.media3.common.SimpleBasePlayer.State;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.HandlerWrapper;
import androidx.media3.common.util.UnstableApi;
import com.google.common.base.Function;
import com.google.common.base.Supplier;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;

/** Coordinates a seekable live window backed by asynchronously resolved replay sources. */
@UnstableApi
public final class TimeshiftSession<T> {

  private static final long WINDOW_UPDATE_INTERVAL_MS = 1_000;

  private final Clock clock;
  private final HandlerWrapper handler;
  private final TimeshiftTimeline timeline;
  private final Runnable updateWindow;
  private final Runnable onWindowChanged;
  private final Consumer<T> onSourceResolved;
  private final Runnable onSourceError;
  @Nullable private Function<Long, Long> windowStartTimeMs;
  @Nullable private Function<Long, ListenableFuture<T>> sourceResolver;
  @Nullable private SettableFuture<Void> pendingSeek;

  /** Creates a session whose state and callbacks are confined to the application looper. */
  public TimeshiftSession(
      Looper applicationLooper,
      Clock clock,
      Runnable onWindowChanged,
      Consumer<T> onSourceResolved,
      Runnable onSourceError) {
    this.clock = clock;
    this.onWindowChanged = onWindowChanged;
    this.onSourceResolved = onSourceResolved;
    this.onSourceError = onSourceError;
    handler = clock.createHandler(applicationLooper, /* callback= */ null);
    timeline = new TimeshiftTimeline(clock);
    updateWindow = this::updateWindow;
  }

  /**
   * Starts the window for a media item. The resolver receives epoch milliseconds or zero for live.
   * A new seek, a new window or clearing the session cancels an outstanding resolution.
   */
  public void start(
      MediaItem mediaItem,
      Function<Long, Long> windowStartTimeMs,
      Function<Long, ListenableFuture<T>> sourceResolver) {
    clear();
    this.windowStartTimeMs = windowStartTimeMs;
    this.sourceResolver = sourceResolver;
    timeline.start(mediaItem);
    updateWindow();
  }

  /** Clears the window and cancels any outstanding seek. */
  public void clear() {
    handler.removeCallbacks(updateWindow);
    boolean active = isActive();
    windowStartTimeMs = null;
    sourceResolver = null;
    timeline.clear();
    @Nullable SettableFuture<Void> previousSeek = pendingSeek;
    pendingSeek = null;
    if (previousSeek != null) {
      previousSeek.cancel(/* mayInterruptIfRunning= */ false);
    }
    if (active) {
      onWindowChanged.run();
    }
  }

  /** Returns whether a window is being presented. */
  public boolean isActive() {
    return sourceResolver != null;
  }

  /** Returns whether playback uses a resolved replay source. */
  public boolean isReplaying() {
    return timeline.isReplaying();
  }

  /** Resets the live position anchor when restarting the current source. */
  public void onSourceRestart() {
    timeline.onSourceRestart();
  }

  /**
   * Restarts the current source and returns its media position. A replay keeps the offset in the
   * resolved source, while a live restart uses the default position and a new clock anchor.
   */
  public long onSourceRestart(long sourcePositionMs) {
    timeline.onSourceRestart();
    return timeline.isReplaying() ? sourcePositionMs : C.TIME_UNSET;
  }

  /** Returns the duration of the projected window. */
  public long getDurationMs() {
    return timeline.getDurationMs();
  }

  /** Returns the current position in the projected window. */
  public long getPositionMs(Player player) {
    return timeline.getPositionMs(player);
  }

  /** Uses the window position and commands while the session is active. */
  public State projectState(Player player, State state) {
    return timeline.projectState(player, state);
  }

  /**
   * Resolves a seek within the active window, or forwards the original seek when no window is
   * active.
   *
   * <p>When the window is active, resolution errors are reported to the source error callback. If a
   * callback throws a runtime exception, the returned future fails with that exception.
   */
  public ListenableFuture<?> seekTo(long positionMs, Supplier<ListenableFuture<?>> forwardSeek) {
    @Nullable Function<Long, ListenableFuture<T>> resolver = sourceResolver;
    if (resolver == null) {
      return forwardSeek.get();
    }
    @Nullable SettableFuture<Void> previousSeek = pendingSeek;
    SettableFuture<Void> seek = SettableFuture.create();
    pendingSeek = seek;
    if (previousSeek != null) {
      previousSeek.cancel(/* mayInterruptIfRunning= */ false);
    }
    if (pendingSeek == seek) {
      long timeMs = timeline.getSeekTimeMs(positionMs);
      ListenableFuture<T> resolution;
      try {
        resolution = resolver.apply(timeMs);
      } catch (RuntimeException e) {
        resolution = Futures.immediateFailedFuture(e);
      }
      resolveSeek(seek, timeMs, resolution);
    }
    return seek;
  }

  private void resolveSeek(SettableFuture<Void> seek, long timeMs, ListenableFuture<T> resolution) {
    seek.addListener(
        () -> {
          if (seek.isCancelled()) {
            resolution.cancel(/* mayInterruptIfRunning= */ false);
          }
        },
        MoreExecutors.directExecutor());
    Futures.addCallback(
        resolution,
        new FutureCallback<T>() {
          @Override
          public void onSuccess(T source) {
            completeSeek(
                seek,
                () -> {
                  timeline.onSourceResolved(timeMs);
                  onSourceResolved.accept(source);
                });
          }

          @Override
          public void onFailure(Throwable failure) {
            completeSeek(seek, onSourceError);
          }
        },
        command -> handler.post(command));
  }

  private void completeSeek(SettableFuture<Void> seek, Runnable action) {
    if (pendingSeek != seek) {
      return;
    }
    pendingSeek = null;
    if (seek.isCancelled()) {
      return;
    }
    try {
      action.run();
    } catch (RuntimeException e) {
      seek.setException(e);
      return;
    }
    seek.set(null);
  }

  private void updateWindow() {
    @Nullable Function<Long, Long> startTimeMs = windowStartTimeMs;
    if (startTimeMs == null) {
      return;
    }
    long endMs = clock.currentTimeMillis();
    timeline.updateWindow(startTimeMs.apply(endMs), endMs);
    handler.postDelayed(updateWindow, WINDOW_UPDATE_INTERVAL_MS);
    onWindowChanged.run();
  }
}
