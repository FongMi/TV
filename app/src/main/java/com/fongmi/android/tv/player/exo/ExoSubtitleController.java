package com.fongmi.android.tv.player.exo;

import androidx.annotation.Nullable;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.text.SubtitleSelection.PrimaryResult;
import androidx.media3.common.text.SubtitleSelectionState;
import androidx.media3.exoplayer.libass.LibassPlaybackSession;
import androidx.media3.exoplayer.libass.LibassSubtitleController;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import androidx.media3.ui.libass.LibassPlayerViewController;
import androidx.media3.ui.libass.LibassPlayerViewController.SubtitleDragTarget;

import com.fongmi.android.tv.player.subtitle.ExternalFont;
import com.fongmi.android.tv.setting.SubtitleSetting;

final class ExoSubtitleController {

    private final LibassSubtitleController libassSubtitleController;
    private final LibassPlaybackSession libassPlaybackSession;
    private final LibassPlayerViewController playerViewController;

    ExoSubtitleController(ExoPlayerSession session, Player player) {
        libassPlaybackSession = session.libassPlaybackSession();
        libassSubtitleController = session.libassSubtitleController();
        playerViewController = new LibassPlayerViewController(player, libassPlaybackSession, libassSubtitleController);
        applySubtitleStyle();
        applySecondarySubtitleMode();
    }

    void release() {
        playerViewController.close();
    }

    void bindPlayerView(PlayerView playerView) {
        playerViewController.bind(playerView);
    }

    @Nullable
    SubtitleDragTarget getSubtitleDragTarget(PlayerView view, float x, float y, float reach) {
        return playerViewController.getSubtitleDragTarget(view, x, y, reach);
    }

    void applySubtitleStyle() {
        libassPlaybackSession.setBottomPositionFraction(SubtitleSetting.getPosition() / 100.0f);
        libassPlaybackSession.setSecondaryBottomPositionFraction(SubtitleSetting.getBottomPosition(true));
        libassPlaybackSession.setFontScale(SubtitleSetting.getAppliedScale(), true);
        ExternalFont.Item font = SubtitleSetting.getFont();
        playerViewController.setStyleOverride(SubtitleSetting.isStyleForced() ? SubtitleSetting.getStyle(font) : null, font == null ? null : font.familyName(), font == null ? null : font.subtitleFontFile());
        playerViewController.setSecondarySubtitleViewConfigurator(this::applySecondarySubtitleStyle);
    }

    void setSubtitleOutputVisibility(boolean primaryVisible, boolean secondaryVisible) {
        playerViewController.setSubtitleOutputVisibility(primaryVisible, secondaryVisible);
    }

    SubtitleSelectionState getSubtitleSelectionState() {
        return libassSubtitleController.getSubtitleSelectionState();
    }

    PrimaryResult setPrimarySubtitleSelection(TrackSelectionOverride selection) {
        return libassSubtitleController.applyPrimaryTextTrackSelectionOverride(selection);
    }

    void setSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        libassSubtitleController.setSecondaryTextTrackSelection(isAutoSelectingSecondarySubtitle(), selection);
    }

    void restoreSecondarySubtitleSelection(@Nullable TrackSelectionOverride selection) {
        libassSubtitleController.setSecondaryTextTrackSelection(false, selection);
    }

    void prepareForNewMedia() {
        applySecondarySubtitleMode();
    }

    private void applySecondarySubtitleMode() {
        libassSubtitleController.setSecondaryTextTrackAutoSelectionEnabled(isAutoSelectingSecondarySubtitle());
    }

    private boolean isAutoSelectingSecondarySubtitle() {
        return SubtitleSetting.getSecondaryMode() == SubtitleSetting.SECONDARY_MODE_AUTO;
    }

    private void applySecondarySubtitleStyle(SubtitleView subtitleView) {
        SubtitleSetting.applyStyle(subtitleView);
        subtitleView.setBottomPosition(SubtitleSetting.getBottomPosition(true));
    }
}
