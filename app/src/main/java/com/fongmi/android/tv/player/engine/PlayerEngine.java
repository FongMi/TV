package com.fongmi.android.tv.player.engine;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.DecoderMode;
import androidx.media3.common.DiscMenuController;
import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.SubtitleOffsets;
import androidx.media3.common.text.SubtitleSelection.PrimaryResult;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.common.util.Consumer;
import androidx.media3.exoplayer.source.MediaSource.SideloadedSubtitleSupport;
import androidx.media3.exoplayer.text.SideloadedSubtitlePlayer;
import androidx.media3.exoplayer.text.SubtitleTrackInfo;
import androidx.media3.ui.PlayerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.audio.AudioSubtitleTranslation;
import com.fongmi.android.tv.player.effect.PlayerEffect;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.gson.JsonObject;

import java.util.List;

public interface PlayerEngine {

    @Nullable
    default DiscMenuController getDiscMenuController() {
        return null;
    }

    Type getType();

    default boolean needsRebuild() {
        return false;
    }

    default boolean canReuseForPreload() {
        return false;
    }

    Player getPlayer();

    @Nullable
    default JsonObject getPlaybackLog() {
        return null;
    }

    int getAudioChannelCount();

    ListenableFuture<Void> setAudioPassThrough(boolean enabled);

    ListenableFuture<Boolean> setDolbyVisionOutputPolicy(@DolbyVisionOutputPolicy.Mode int policy);

    default void setAudioOutputListener(@Nullable Runnable listener) {
    }

    @Nullable
    default AudioSubtitleTranslation getAudioSubtitleTranslation() {
        return null;
    }

    default int getAudioSubtitleTranslationError() {
        return R.string.audio_translation_pcm;
    }

    void release();

    default List<DecoderMode> getAvailableDecoderModes(@C.TrackType int trackType) {
        return List.of();
    }

    @Nullable
    default DecoderMode getDecoderMode(@C.TrackType int trackType) {
        return null;
    }

    default void setDecoderMode(@C.TrackType int trackType, DecoderMode mode) {
    }

    default List<String> getDecoderNames(@C.TrackType int trackType) {
        return List.of();
    }

    default void setPreferredDecoderName(@C.TrackType int trackType, String name) {
    }

    default boolean canRetryAfterDecoderNameChange(@Nullable PlaybackException error, @C.TrackType int trackType) {
        return false;
    }

    default boolean canRetryAfterDecoderChange(@Nullable PlaybackException error, @C.TrackType int trackType, DecoderMode mode) {
        return false;
    }

    default void prepareForNewMedia() {
    }

    default PlayerEffect getEffect() {
        return PlayerEffect.NONE;
    }

    boolean setMediaItem(PlaySpec spec, long startPositionMs);

    default void start(PlaySpec spec, long startPositionMs) {
        if (!setMediaItem(spec, startPositionMs)) return;
        getPlayer().prepare();
        getPlayer().play();
    }

    default void setEnding(long endingMs) {
    }

    default void setCurrentEnding(long endingMs) {
        setEnding(endingMs);
    }

    default boolean isEndingManaged() {
        return false;
    }

    default long getOriginalDurationMs() {
        return C.TIME_UNSET;
    }

    default boolean preload(PlaySpec spec, long startPositionMs, Runnable onError) {
        return false;
    }

    default void consumePreload(Player.PositionInfo previousPosition, Player.PositionInfo position, Runnable onPromoted, Consumer<PreloadTransition> onPrepared) {
    }

    record PreloadTransition(long previousPositionMs, long previousDurationMs) {
    }

    default boolean seekToNext() {
        return false;
    }

    default boolean updatePreloadedStartPosition(long positionMs) {
        return false;
    }

    default void updatePreloadedEnding(long endingMs) {
    }

    default void clearPreload() {
    }

    default void onTrackRestoreRequested() {
    }

    default void bindPlayerView(PlayerView playerView) {
    }

    void stop();

    default void stopForEpisodeTransition() {
        stop();
    }

    default void applySubtitleStyle() {
    }

    default void setSubtitleOutputVisibility(boolean primaryVisible, boolean secondaryVisible) {
    }

    default SubtitleSelectionState getSubtitleSelectionState() {
        return SubtitleSelectionState.EMPTY;
    }

    default SubtitleContent getSubtitleContent(TrackSelectionOverride selection) {
        return SubtitleContent.UNSUPPORTED;
    }

    default void setSubtitleContentEnabled(boolean enabled) {
    }

    default boolean canRetrySubtitleContent(Format format) {
        return false;
    }

    default void retrySubtitleContent(Format format) {
    }

    default boolean supportsSubtitleTranscript() {
        return false;
    }

    SubtitleOffsets getSubtitleOffsets();

    void setSubtitleOffsets(SubtitleOffsets offsets);

    boolean supportsSubtitleOffsets();

    PrimaryResult setPrimarySubtitleSelection(TrackSelectionOverride selection);

    void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection);

    void restoreSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection);

    @Nullable
    SubtitleTrackInfo getSubtitleTrackInfo(TrackSelectionOverride selection);

    SubtitleTrackInfo.LiveOutput getSubtitleLiveOutput(TrackSelectionOverride selection);

    Runnable observeSubtitleText(TrackSelectionOverride selection, Consumer<String> listener);

    default long getCurrentSubtitleEndTimeUs(TrackSelectionOverride selection, String text) {
        return C.TIME_UNSET;
    }

    Runnable observeBitmapSubtitleOutput(TrackSelectionOverride selection, Consumer<CueGroup> listener);

    @Nullable
    default Uri getExternalSubtitleUri(TrackSelectionOverride selection) {
        return null;
    }

    default SideloadedSubtitleSupport getSubtitleAdditionSupport(boolean select) {
        return getPlayer() instanceof SideloadedSubtitlePlayer player ? player.getSubtitleAdditionSupport(select) : SideloadedSubtitleSupport.UNAVAILABLE;
    }

    default boolean addSubtitleTrack(MediaItem.SubtitleConfiguration subtitle, boolean select, java.util.function.Consumer<@org.jspecify.annotations.Nullable TrackSelectionOverride> onCompleted) {
        return getPlayer() instanceof SideloadedSubtitlePlayer player && player.addSubtitleTrack(subtitle, select, onCompleted);
    }

    default void cancelPendingSubtitleSelection() {
    }

    String getErrorMessage(PlaybackException e);

    ErrorAction handleError(PlaybackException e);

    enum ErrorAction {
        RECOVERED,
        REFRESH,
        FATAL
    }

    enum Type {
        EXO,
        MPV
    }
}
