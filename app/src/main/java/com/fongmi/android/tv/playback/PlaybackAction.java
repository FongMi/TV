package com.fongmi.android.tv.playback;

import android.view.View;
import android.widget.TextView;

import androidx.media3.common.C;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.SpeedSetting;
import com.fongmi.android.tv.utils.ResUtil;

public final class PlaybackAction {

    private static final float SPEED_ADJUSTMENT = 0.25f;

    public static void setPlaybackMode(PlayerManager player, TextView engine) {
        if (engine != null) engine.setText(getEngineText(player));
    }

    public static void toggleSpeed(PlayerManager player, TextView view) {
        showSpeedHint(view, player.toggleSpeed());
    }

    public static void adjustSpeed(PlayerManager player, TextView view, boolean increase) {
        float adjustment = increase ? SPEED_ADJUSTMENT : -SPEED_ADJUSTMENT;
        showSpeedHint(view, player.setSpeed(player.getSpeed() + adjustment));
    }

    public static boolean startSpeedPress(PlayerManager player, TextView view) {
        if (!player.startSpeedPress(SpeedSetting.getLongPress())) return false;
        if (view != null) setSpeedHint(view, player.getSpeed());
        return true;
    }

    public static void endSpeedPress(PlayerManager player, TextView view) {
        player.endSpeedPress();
        hideSpeedHint(view);
    }

    public static void showSpeedHint(TextView view, float speed) {
        if (view == null) return;
        setSpeedHint(view, speed);
        view.animate().alpha(0.0f).setStartDelay(900).setDuration(180).withEndAction(() -> clearSpeedHint(view)).start();
    }

    public static void hideSpeedHint(TextView view) {
        if (view == null) return;
        view.animate().cancel();
        clearSpeedHint(view);
    }

    private static void clearSpeedHint(TextView view) {
        view.setVisibility(View.GONE);
        view.setText("");
    }

    private static void setSpeedHint(TextView view, float speed) {
        view.animate().cancel();
        view.setAlpha(1.0f);
        view.setVisibility(View.VISIBLE);
        view.setText(ResUtil.getString(R.string.play_speed_hint, SpeedSetting.format(speed)));
    }

    public static void setTracks(PlayerManager player, View text, View audio, View video) {
        setTracks(player, text, audio, video, false);
    }

    public static void setTracks(PlayerManager player, View text, View audio, View video, boolean hasVideoQualities) {
        setVisible(text, hasTextTrack(player));
        setVisible(audio, hasAudioTrack(player));
        setVisible(video, hasVideoQualities || hasVideoTrack(player));
    }

    public static void setTracks(PlayerManager player, View text, View audio, View video, View speed) {
        setTracks(player, text, audio, video);
        setVisible(speed, hasSpeed(player));
    }

    public static void setMediaOptions(PlayerManager player, View edition, View chapter) {
        setVisible(edition, hasEdition(player));
        setVisible(chapter, hasChapter(player));
    }

    public static void setWebPlaybackMode(boolean active, View... nativeOnlyViews) {
        for (View view : nativeOnlyViews) setVisible(view, !active);
    }

    public static int getEngine(PlayerManager player) {
        if (player == null || player.isReleased()) return PlayerSetting.getEngine();
        return player.getEngine();
    }

    public static String getEngineText(PlayerManager player) {
        return ResUtil.getStringArray(R.array.select_engine)[getEngine(player)];
    }

    private static boolean hasTextTrack(PlayerManager player) {
        return player != null && (player.haveTrack(C.TRACK_TYPE_TEXT) || player.isVod());
    }

    private static boolean hasAudioTrack(PlayerManager player) {
        return player != null && (player.haveTrack(C.TRACK_TYPE_AUDIO) || player.isAudioSubtitleTranslationEnabled() || player.getDecoderMode(C.TRACK_TYPE_AUDIO) != null);
    }

    private static boolean hasVideoTrack(PlayerManager player) {
        return player != null && (player.haveTrack(C.TRACK_TYPE_VIDEO) || player.getDecoderMode(C.TRACK_TYPE_VIDEO) != null);
    }

    private static boolean hasSpeed(PlayerManager player) {
        return player != null && player.isVod();
    }

    private static boolean hasEdition(PlayerManager player) {
        return player != null && player.haveEdition();
    }

    private static boolean hasChapter(PlayerManager player) {
        return player != null && player.haveChapter();
    }

    private static void setVisible(View view, boolean visible) {
        if (view != null) view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }
}
