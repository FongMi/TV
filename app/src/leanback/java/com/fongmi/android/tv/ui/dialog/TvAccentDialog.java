package com.fongmi.android.tv.ui.dialog;

import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogPlaybackChoicesBinding;
import com.fongmi.android.tv.setting.ThemePalette;
import com.fongmi.android.tv.setting.TvAccent;

public final class TvAccentDialog extends BaseSideSheetDialog {

    private static final String TAG = "tv_accent";

    private DialogPlaybackChoicesBinding binding;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        new TvAccentDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogPlaybackChoicesBinding.inflate(inflater, container, false);
    }

    @Override
    protected int getWidth(View host) {
        return ListSheetWidth.get(host, binding.choices);
    }

    @Override
    protected void initView() {
        binding.title.setText(R.string.setting_theme_color);
        ThemePalette current = TvAccent.get();
        for (ThemePalette accent : ThemePalette.values()) {
            if (accent == ThemePalette.WALLPAPER) continue;
            View row = PlaybackDialog.addActionRow(binding.choices, getText(accent.getLabel()), view -> selectAccent(accent));
            applyPreviewColors(row, accent);
            if (accent == current) markCurrent(row);
        }
    }

    private void applyPreviewColors(View row, ThemePalette accent) {
        Resources resources = row.getResources();
        Resources.Theme theme = resources.newTheme();
        theme.applyStyle(R.style.Theme_App, true);
        if (accent.getTvOverlay() != 0) theme.applyStyle(accent.getTvOverlay(), true);
        GradientDrawable background = (GradientDrawable) row.getBackground().mutate();
        background.setColor(resources.getColorStateList(R.color.selector_tv_accent_preview_background, theme));
        TextView text = row.findViewById(R.id.text);
        text.setTextColor(resources.getColorStateList(R.color.selector_tv_accent_preview_text, theme));
    }

    private void markCurrent(View row) {
        row.setSelected(true);
        TextView text = row.findViewById(R.id.text);
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_action_check, 0);
        TextViewCompat.setCompoundDrawableTintList(text, text.getTextColors());
        PlaybackDialogFocus.request(binding.getRoot(), row);
    }

    private void selectAccent(ThemePalette accent) {
        Listener listener = (Listener) requireActivity();
        dismissNow();
        listener.setAccent(accent);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    public interface Listener {

        void setAccent(ThemePalette accent);
    }
}
