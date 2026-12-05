package com.fongmi.android.tv.ui.custom;

import androidx.annotation.Nullable;
import androidx.media3.common.text.Cue;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;

import com.fongmi.android.tv.setting.SubtitleSetting;

import java.lang.ref.WeakReference;
import java.util.List;

public final class LiveSubtitleOverlay {

    private static final String TAG = "liveSubtitleTranslation";

    private WeakReference<PlayerView> host = new WeakReference<>(null);
    private WeakReference<SubtitleView> captions = new WeakReference<>(null);
    private String text = "";
    private boolean secondary;

    public void bind(@Nullable PlayerView view) {
        PlayerView previous = host.get();
        if (previous == view) return;
        SubtitleView current = captions.get();
        if (previous != null && current != null) previous.removeSubtitleView(current);
        captions.clear();
        host = new WeakReference<>(view);
        render();
    }

    public void unbind(PlayerView view) {
        if (host.get() == view) bind(null);
    }

    public void show(String text) {
        show(text, false);
    }

    public void show(String text, boolean secondary) {
        if (this.text.equals(text) && this.secondary == secondary) return;
        this.text = text;
        this.secondary = secondary;
        render();
    }

    public boolean hasText() {
        return !text.isEmpty();
    }

    public void applyStyle() {
        SubtitleView view = captions.get();
        SubtitleSetting.applyStyle(view);
        if (view != null) view.setBottomPosition(SubtitleSetting.getBottomPosition(secondary));
    }

    private void render() {
        PlayerView view = host.get();
        if (view == null) return;
        SubtitleView current = captions.get();
        if (current == null) {
            if (text.isEmpty()) return;
            current = createCaptions(view);
            captions = new WeakReference<>(current);
        }
        current.setBottomPosition(SubtitleSetting.getBottomPosition(secondary));
        current.setCues(text.isEmpty() ? List.of() : List.of(new Cue.Builder().setText(text).build()));
    }

    private static SubtitleView createCaptions(PlayerView view) {
        SubtitleView captions = new SubtitleView(view.getContext());
        captions.setTag(TAG);
        SubtitleSetting.applyStyle(captions);
        view.addSubtitleView(captions);
        return captions;
    }
}
