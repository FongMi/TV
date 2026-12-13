package com.fongmi.android.tv.ui.custom;

import androidx.annotation.Nullable;
import androidx.media3.common.text.Cue;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import androidx.media3.ui.SubtitleViewOverlay;

import com.fongmi.android.tv.setting.SubtitleSetting;

import java.util.List;

public final class LiveSubtitleOverlay {

    private static final String TAG = "liveSubtitleTranslation";

    private final SubtitleViewOverlay captions = new SubtitleViewOverlay(this::initialize);
    private String text = "";
    private boolean secondary;

    public void bind(@Nullable PlayerView view) {
        captions.bind(view);
    }

    public void unbind(PlayerView view) {
        captions.unbind(view);
    }

    public void show(String text) {
        show(text, false);
    }

    public void show(String text, boolean secondary) {
        if (this.text.equals(text) && this.secondary == secondary) return;
        this.text = text;
        this.secondary = secondary;
        updatePosition(captions.getSubtitleView());
        captions.setCues(text.isEmpty() ? List.of() : List.of(new Cue.Builder().setText(text).build()));
    }

    public boolean hasText() {
        return !text.isEmpty();
    }

    public void applyStyle() {
        SubtitleView view = captions.getSubtitleView();
        SubtitleSetting.applyStyle(view);
        updatePosition(view);
    }

    private void updatePosition(@Nullable SubtitleView view) {
        if (view != null) view.setBottomPosition(SubtitleSetting.getBottomPosition(secondary));
    }

    private void initialize(SubtitleView view) {
        view.setTag(TAG);
        SubtitleSetting.applyStyle(view);
        updatePosition(view);
    }
}
