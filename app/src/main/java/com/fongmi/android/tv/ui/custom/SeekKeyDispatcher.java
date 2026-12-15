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
package com.fongmi.android.tv.ui.custom;

import static androidx.media3.common.util.Assertions.checkArgument;

import android.os.Looper;
import android.view.KeyEvent;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.HandlerWrapper;
import androidx.media3.common.util.UnstableApi;

/** Dispatches directional seek previews and commits them after the last matching key release. */
@UnstableApi
public final class SeekKeyDispatcher {

  /** Receives offsets relative to the playback position, in milliseconds. */
  public interface Listener {
    default boolean canSeek() {
      return true;
    }

    void onSeeking(long offsetMs);

    void onSeekEnd(long offsetMs);

    void onSeekCancel();
  }

  private final long seekIncrementMs;
  private final long commitDelayMs;
  private final Listener listener;
  private final Consumer<KeyEvent> onSeekUnavailable;
  private final HandlerWrapper handler;
  private final Runnable commit;

  private int keyCode;
  private int deviceId;
  private long downTime;
  private long offsetMs;
  private boolean pending;

  /** Creates a dispatcher for use on the main looper. */
  public SeekKeyDispatcher(
      long seekIncrementMs,
      long commitDelayMs,
      Listener listener,
      Consumer<KeyEvent> onSeekUnavailable) {
    checkArgument(seekIncrementMs > 0 && commitDelayMs >= 0);
    this.seekIncrementMs = seekIncrementMs;
    this.commitDelayMs = commitDelayMs;
    this.listener = listener;
    this.onSeekUnavailable = onSeekUnavailable;
    handler = Clock.DEFAULT.createHandler(Looper.getMainLooper(), /* callback= */ null);
    commit = this::commitSeek;
    keyCode = KeyEvent.KEYCODE_UNKNOWN;
  }

  /**
   * Dispatches a left or right key. Another key down cancels a pending seek and is not consumed.
   */
  public boolean dispatch(KeyEvent event) {
    int code = event.getKeyCode();
    int action = event.getAction();
    if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
      if (action == KeyEvent.ACTION_DOWN) {
        cancel();
      }
      return false;
    }
    if (action == KeyEvent.ACTION_DOWN) {
      onKeyDown(event);
    } else if (action == KeyEvent.ACTION_UP) {
      onKeyUp(event);
    }
    return true;
  }

  /** Discards the held key and cancels the current preview, if any. */
  public void cancel() {
    keyCode = KeyEvent.KEYCODE_UNKNOWN;
    cancelPreview();
  }

  private void cancelPreview() {
    handler.removeCallbacks(commit);
    offsetMs = 0;
    if (pending) {
      pending = false;
      listener.onSeekCancel();
    }
  }

  private void onKeyDown(KeyEvent event) {
    if (event.getRepeatCount() == 0) {
      keyCode = event.getKeyCode();
      deviceId = event.getDeviceId();
      downTime = event.getDownTime();
    }
    if (!ownsKey(event)) {
      return;
    }
    if (listener.canSeek()) {
      handler.removeCallbacks(commit);
      pending = true;
      offsetMs += keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -seekIncrementMs : seekIncrementMs;
      listener.onSeeking(offsetMs);
    } else {
      cancelPreview();
    }
  }

  private void onKeyUp(KeyEvent event) {
    if (!ownsKey(event)) {
      return;
    }
    keyCode = KeyEvent.KEYCODE_UNKNOWN;
    if (event.isCanceled()) {
      cancel();
    } else if (!listener.canSeek()) {
      cancel();
      onSeekUnavailable.accept(event);
    } else if (pending) {
      handler.postDelayed(commit, commitDelayMs);
    }
  }

  private boolean ownsKey(KeyEvent event) {
    return keyCode == event.getKeyCode()
        && deviceId == event.getDeviceId()
        && downTime == event.getDownTime();
  }

  private void commitSeek() {
    if (!listener.canSeek() || offsetMs == 0) {
      cancel();
      return;
    }
    long targetOffsetMs = offsetMs;
    offsetMs = 0;
    pending = false;
    listener.onSeekEnd(targetOffsetMs);
  }
}
