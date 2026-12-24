package com.fongmi.android.tv.ui.custom;

import android.view.MotionEvent;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.libass.LibassPlayerViewController.SubtitleDragTarget;

import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.SubtitleSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SliderUtil;

import java.util.Objects;

final class SubtitleDrag {

    private final Player player;
    private final MediaItem mediaItem;
    private final SubtitleDragTarget target;
    private final float startX;
    private final float startY;

    @Nullable
    static SubtitleDrag find(PlayerManager owner, PlayerView playerView, MotionEvent event, boolean edge) {
        Player player = owner.getPlayer();
        if (player == null || player != playerView.getPlayer()) return null;
        int reach = edge ? 0 : ResUtil.dp2px(playerView.getContext(), 12);
        SubtitleDragTarget target = owner.getSubtitleDragTarget(playerView, event.getRawX(), event.getRawY(), reach);
        return target == null ? null : new SubtitleDrag(player, target, event);
    }

    private SubtitleDrag(Player player, SubtitleDragTarget target, MotionEvent event) {
        this.player = player;
        this.mediaItem = player.getCurrentMediaItem();
        this.target = target;
        this.startX = event.getRawX();
        this.startY = event.getRawY();
    }

    boolean isCurrent(@Nullable PlayerManager owner, PlayerView playerView) {
        return owner != null && owner.getPlayer() == player && playerView.getPlayer() == player && Objects.equals(mediaItem, player.getCurrentMediaItem()) && target.isCurrent();
    }

    float distanceX(MotionEvent event) {
        return Math.abs(event.getRawX() - startX);
    }

    float distanceY(MotionEvent event) {
        return Math.abs(event.getRawY() - startY);
    }

    void preview(MotionEvent event) {
        target.setBottomPosition(getBottomPosition(event));
    }

    void cancel() {
        target.setBottomPosition(SubtitleSetting.getBottomPosition(target.isSecondary()));
    }

    void commit(PlayerManager owner, MotionEvent event) {
        float percent = getBottomPosition(event) * 100f;
        boolean secondary = target.isSecondary();
        if (secondary) {
            float value = SliderUtil.snap(100f - percent, SubtitleSetting.MIN_SECONDARY_POSITION, SubtitleSetting.MAX_SECONDARY_POSITION, SubtitleSetting.SECONDARY_POSITION_STEP);
            if (value != SubtitleSetting.getSecondaryPosition()) SubtitleSetting.putSecondaryPosition(value);
        } else {
            float value = SliderUtil.snap(percent, SubtitleSetting.MIN_POSITION, SubtitleSetting.MAX_POSITION, SubtitleSetting.POSITION_STEP);
            if (value != SubtitleSetting.getPosition()) SubtitleSetting.putPosition(value);
        }
        target.setBottomPosition(SubtitleSetting.getBottomPosition(secondary));
        owner.applySubtitleStyle();
    }

    private float getBottomPosition(MotionEvent event) {
        return target.getBottomPosition(event.getRawY() - startY);
    }
}
