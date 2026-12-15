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
package com.fongmi.android.tv.ui.custom;

import androidx.media3.ui.R;
import androidx.media3.ui.TimeBar;
import androidx.media3.ui.DefaultTimeBar;

import static androidx.media3.common.Player.COMMAND_GET_CURRENT_MEDIA_ITEM;
import static androidx.media3.common.Player.COMMAND_GET_TIMELINE;
import static androidx.media3.common.Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM;
import static androidx.media3.common.Player.EVENT_AVAILABLE_COMMANDS_CHANGED;
import static androidx.media3.common.Player.EVENT_IS_PLAYING_CHANGED;
import static androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION;
import static androidx.media3.common.Player.EVENT_PLAYBACK_STATE_CHANGED;
import static androidx.media3.common.Player.EVENT_PLAY_WHEN_READY_CHANGED;
import static androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY;
import static androidx.media3.common.Player.EVENT_TIMELINE_CHANGED;
import static androidx.media3.common.util.Util.msToUs;
import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;

import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.IdRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.Player.Events;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import com.google.common.base.Supplier;
import java.util.Arrays;
import java.util.Formatter;
import java.util.Locale;

/** A compact seek view that binds a {@link Player} to a {@link DefaultTimeBar}. */
@UnstableApi
public class PlayerSeekView extends FrameLayout
    implements Player.Listener, TimeBar.OnScrubListener {

  private static final int MAX_UPDATE_INTERVAL_MS = 1000;
  private static final int MIN_UPDATE_INTERVAL_MS = 200;

  private final StringBuilder timeBuilder;
  private final Formatter timeFormatter;
  private final TextView positionView;
  private final TextView durationView;
  private final DefaultTimeBar timeBar;
  private final Runnable updateProgressAction;
  private final Timeline.Period period;
  private final Timeline.Window window;
  private final Rect windowVisibleFrame;
  private final Rect seekVisibleFrame;

  @Nullable private Player player;
  @Nullable private Supplier<Long> durationSupplier;
  @Nullable private Supplier<Long> displayedDurationSupplier;
  @Nullable private ViewGroup chapterBubbleRoot;
  private int chapterBubbleMeasuredMaxWidth;
  private long[] adGroupTimesMs;
  private boolean[] playedAdGroups;
  private long currentDuration;
  private long currentWindowOffset;
  private int chapterCount;
  private boolean attached;
  private boolean listening;
  private boolean scrubbing;
  private boolean liveDurationUnset;

  public PlayerSeekView(Context context) {
    this(context, /* attrs= */ null);
  }

  public PlayerSeekView(Context context, @Nullable AttributeSet attrs) {
    this(context, attrs, /* defStyleAttr= */ 0);
  }

  public PlayerSeekView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
    this(
        context,
        attrs,
        defStyleAttr,
        com.fongmi.android.tv.R.layout.view_player_seek,
        R.id.exo_position,
        R.id.exo_progress,
        R.id.exo_duration);
  }

  protected PlayerSeekView(
      Context context,
      @Nullable AttributeSet attrs,
      int defStyleAttr,
      @LayoutRes int layoutResourceId,
      @IdRes int positionViewId,
      @IdRes int timeBarId,
      @IdRes int durationViewId) {
    super(context, attrs, defStyleAttr);
    LayoutInflater.from(context).inflate(layoutResourceId, this);
    positionView = checkNotNull(findViewById(positionViewId));
    durationView = checkNotNull(findViewById(durationViewId));
    View timeBarView = checkNotNull(findViewById(timeBarId));
    checkArgument(timeBarView instanceof DefaultTimeBar);
    timeBar = (DefaultTimeBar) timeBarView;
    timeBuilder = new StringBuilder();
    timeFormatter = new Formatter(timeBuilder, Locale.getDefault());
    updateProgressAction = this::updateProgress;
    period = new Timeline.Period();
    window = new Timeline.Window();
    windowVisibleFrame = new Rect();
    seekVisibleFrame = new Rect();
    adGroupTimesMs = new long[0];
    playedAdGroups = new boolean[0];
    timeBar.addListener(this);
    resetView();
  }

  /** Sets the player whose progress should be shown. */
  public void setPlayer(@Nullable Player player) {
    checkState(Looper.myLooper() == Looper.getMainLooper());
    checkArgument(player == null || player.getApplicationLooper() == Looper.getMainLooper());
    if (this.player == player) {
      return;
    }
    cancelScrubbing();
    removeCallbacks(updateProgressAction);
    removePlayerListener();
    this.player = player;
    if (player == null) {
      resetView();
    }
    if (attached) {
      addPlayerListener();
      updateTimeline();
    }
  }

  /** Returns the bound {@link TimeBar}. */
  public TimeBar getTimeBar() {
    return timeBar;
  }

  /**
   * Sets a supplier for the displayed duration and seek range, in milliseconds.
   *
   * <p>The supplier is called on the main thread when this view updates its timeline.
   *
   * <p>A negative supplied duration, or a {@code null} supplier, uses the player's duration.
   */
  public void setDurationSupplier(@Nullable Supplier<Long> durationSupplier) {
    checkState(Looper.myLooper() == Looper.getMainLooper());
    this.durationSupplier = durationSupplier;
    updateTimeline();
  }

  /** Sets a duration label override without changing the player's seek range. */
  public void setDisplayedDurationSupplier(@Nullable Supplier<Long> displayedDurationSupplier) {
    checkState(Looper.myLooper() == Looper.getMainLooper());
    this.displayedDurationSupplier = displayedDurationSupplier;
    updateTimeline();
  }

  /** Cancels a pending touch or key scrub, including one on an externally controlled time bar. */
  public void cancelScrubbing() {
    checkState(Looper.myLooper() == Looper.getMainLooper());
    if (!scrubbing) return;
    boolean enabled = timeBar.isEnabled();
    timeBar.setEnabled(false);
    timeBar.setEnabled(enabled);
    scrubbing = false;
  }

  /** Updates the time bar and labels while no player is bound. */
  public void setExternalProgress(long positionMs, long bufferedPositionMs, long durationMs) {
    checkState(Looper.myLooper() == Looper.getMainLooper());
    if (player != null || scrubbing) {
      return;
    }
    if (durationMs != currentDuration) {
      updateDuration(durationMs, /* adGroupCount= */ 0);
    }
    timeBar.setPosition(positionMs);
    timeBar.setBufferedPosition(bufferedPositionMs);
    positionView.setText(getTimeString(positionMs));
  }

  private String getTimeString(long timeMs) {
    return Util.getStringForTime(timeBuilder, timeFormatter, timeMs);
  }

  private void updateTimeline() {
    @Nullable Player player = this.player;
    if (!attached || player == null) {
      return;
    }
    currentWindowOffset = 0;
    long durationUs = C.TIME_UNSET;
    int adGroupCount = 0;
    boolean isLive = false;
    Timeline timeline =
        player.isCommandAvailable(COMMAND_GET_TIMELINE)
            ? player.getCurrentTimeline()
            : Timeline.EMPTY;
    if (!timeline.isEmpty()) {
      int currentWindowIndex = player.getCurrentMediaItemIndex();
      timeline.getWindow(currentWindowIndex, window);
      isLive = window.isLive();
      if (window.durationUs != C.TIME_UNSET) {
        adGroupCount = collectAdGroupMarkers(timeline);
        durationUs = window.durationUs;
      }
    } else if (player.isCommandAvailable(COMMAND_GET_CURRENT_MEDIA_ITEM)) {
      long durationMs = player.getContentDuration();
      if (durationMs != C.TIME_UNSET) {
        durationUs = msToUs(durationMs);
      }
    }
    long suppliedDurationMs = durationSupplier == null ? C.TIME_UNSET : durationSupplier.get();
    if (suppliedDurationMs >= 0) {
      durationUs = msToUs(suppliedDurationMs);
    }
    liveDurationUnset = isLive && durationUs == C.TIME_UNSET;
    timeBar.setEnabled(player.isCommandAvailable(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM));
    updateDuration(durationUs == C.TIME_UNSET ? 0 : Util.usToMs(durationUs), adGroupCount);
    updateProgress();
  }

  private void updateProgress() {
    removeCallbacks(updateProgressAction);
    if (!attached || !isVisible() || player == null) {
      return;
    }
    long position = 0;
    long bufferedPosition = 0;
    if (player.isCommandAvailable(COMMAND_GET_CURRENT_MEDIA_ITEM)) {
      position = currentWindowOffset + player.getContentPosition();
      bufferedPosition = currentWindowOffset + player.getContentBufferedPosition();
    }
    if (liveDurationUnset) {
      updateDuration(Math.max(0, Math.max(position, bufferedPosition)), 0);
    }
    if (!scrubbing) {
      positionView.setText(getTimeString(position));
    }
    timeBar.setPosition(position);
    timeBar.setBufferedPosition(bufferedPosition);

    int playbackState = player.getPlaybackState();
    if (player.isPlaying()) {
      postDelayed(updateProgressAction, getProgressUpdateDelayMs(player, position));
    } else if (playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE) {
      postDelayed(updateProgressAction, MAX_UPDATE_INTERVAL_MS);
    }
  }

  private void resetView() {
    positionView.setText(getTimeString(0));
    durationView.setText(getTimeString(0));
    currentWindowOffset = 0;
    liveDurationUnset = false;
    timeBar.setEnabled(true);
    timeBar.setPosition(0);
    timeBar.setDuration(currentDuration = 0);
    timeBar.setBufferedPosition(0);
    timeBar.setAdGroupTimesMs(null, null, 0);
  }

  private void updateScrubViews(long positionMs) {
    positionView.setText(getTimeString(positionMs));
  }

  private void updateDuration(long durationMs, int adGroupCount) {
    currentDuration = durationMs;
    timeBar.setDuration(durationMs);
    timeBar.setAdGroupTimesMs(adGroupTimesMs, playedAdGroups, adGroupCount);
    long displayedDurationMs =
        player == null || displayedDurationSupplier == null
            ? C.TIME_UNSET
            : displayedDurationSupplier.get();
    durationView.setText(getTimeString(displayedDurationMs < 0 ? durationMs : displayedDurationMs));
  }

  private void seekToTimeBarPosition(long positionMs) {
    if (player == null) {
      return;
    }
    if (player.isCommandAvailable(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) {
      player.seekTo(positionMs);
    }
    updateProgress();
  }

  private void addPlayerListener() {
    if (player == null || listening) {
      return;
    }
    player.addListener(this);
    listening = true;
  }

  private void removePlayerListener() {
    if (player == null || !listening) {
      return;
    }
    player.removeListener(this);
    listening = false;
  }

  private boolean isVisible() {
    return getVisibility() == VISIBLE;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    attached = true;
    addPlayerListener();
    updateTimeline();
  }

  @Override
  protected void onDetachedFromWindow() {
    attached = false;
    cancelScrubbing();
    scrubbing = false;
    removePlayerListener();
    removeCallbacks(updateProgressAction);
    super.onDetachedFromWindow();
  }

  @Override
  protected void onVisibilityChanged(View changedView, int visibility) {
    super.onVisibilityChanged(changedView, visibility);
    if (visibility != VISIBLE) {
    }
  }

  @Override
  public void onEvents(Player player, Events events) {
    if (player != this.player) {
      return;
    }
    if (events.contains(EVENT_MEDIA_ITEM_TRANSITION)) {
      cancelScrubbing();
    }
    boolean timelineChanged =
        events.containsAny(
            EVENT_MEDIA_ITEM_TRANSITION,
            EVENT_POSITION_DISCONTINUITY,
            EVENT_TIMELINE_CHANGED,
            EVENT_AVAILABLE_COMMANDS_CHANGED);
    if (timelineChanged) {
      updateTimeline();
    } else if (events.containsAny(
        EVENT_PLAYBACK_STATE_CHANGED, EVENT_PLAY_WHEN_READY_CHANGED, EVENT_IS_PLAYING_CHANGED)) {
      updateProgress();
    }
  }

  @Override
  public void onScrubStart(TimeBar timeBar, long position) {
    scrubbing = true;
    updateScrubViews(position);
  }

  @Override
  public void onScrubMove(TimeBar timeBar, long position) {
    updateScrubViews(position);
  }

  @Override
  public void onScrubStop(TimeBar timeBar, long position, boolean canceled) {
    scrubbing = false;
    if (!canceled) {
      seekToTimeBarPosition(position);
    } else {
      updateProgress();
    }
  }

  private long getProgressUpdateDelayMs(Player player, long positionMs) {
    float speed = player.getPlaybackParameters().speed;
    long mediaTimeDelayMs = Math.min(timeBar.getPreferredUpdateDelay(), 1000 - positionMs % 1000);
    return Util.constrainValue(
        speed > 0 ? (long) (mediaTimeDelayMs / speed) : MAX_UPDATE_INTERVAL_MS,
        MIN_UPDATE_INTERVAL_MS,
        MAX_UPDATE_INTERVAL_MS);
  }

  private int collectAdGroupMarkers(Timeline timeline) {
    int adGroupCount = 0;
    for (int i = window.firstPeriodIndex; i <= window.lastPeriodIndex; i++) {
      timeline.getPeriod(i, period);
      int removedGroups = period.getRemovedAdGroupCount();
      int totalGroups = period.getAdGroupCount();
      for (int adGroupIndex = removedGroups; adGroupIndex < totalGroups; adGroupIndex++) {
        long adGroupTimeInPeriodUs = period.getAdGroupTimeUs(adGroupIndex);
        if (adGroupTimeInPeriodUs == C.TIME_END_OF_SOURCE) {
          if (period.durationUs == C.TIME_UNSET) {
            continue;
          }
          adGroupTimeInPeriodUs = period.durationUs;
        }
        long adGroupTimeInWindowUs = adGroupTimeInPeriodUs + period.getPositionInWindowUs();
        if (adGroupTimeInWindowUs < 0) {
          continue;
        }
        if (adGroupCount == adGroupTimesMs.length) {
          int newLength = adGroupTimesMs.length == 0 ? 1 : adGroupTimesMs.length * 2;
          adGroupTimesMs = Arrays.copyOf(adGroupTimesMs, newLength);
          playedAdGroups = Arrays.copyOf(playedAdGroups, newLength);
        }
        adGroupTimesMs[adGroupCount] = Util.usToMs(adGroupTimeInWindowUs);
        playedAdGroups[adGroupCount] = period.hasPlayedAdGroup(adGroupIndex);
        adGroupCount++;
      }
    }
    return adGroupCount;
  }
}
