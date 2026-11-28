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
        if (this.text.equals(text)) return;
        this.text = text;
        render();
    }

    public void applyStyle() {
        SubtitleSetting.applyStyle(captions.get());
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
