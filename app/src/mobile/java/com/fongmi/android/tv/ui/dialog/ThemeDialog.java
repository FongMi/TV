package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;

import androidx.annotation.NonNull;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogThemeBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.adapter.ThemeAdapter;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class ThemeDialog extends BaseAlertDialog implements ThemeAdapter.OnClickListener {

    private static final String TAG = "theme";
    private static final String PREVIEW_COLOR = "preview_color";

    private DialogThemeBinding binding;
    private ThemeAdapter adapter;
    private int previewColor;

    public static void show(Fragment fragment) {
        FragmentManager manager = fragment.getChildFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new ThemeDialog().showNow(manager, TAG);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        previewColor = Setting.getThemeColor();
        if (savedInstanceState != null) previewColor = savedInstanceState.getInt(PREVIEW_COLOR, previewColor);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(PREVIEW_COLOR, previewColor);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogThemeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setTitle(R.string.setting_theme_color).setView(getBinding().getRoot())
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> applyColor());
    }

    @Override
    protected void initView() {
        binding.recycler.setAdapter(adapter = new ThemeAdapter(this, previewColor));
        showPreview();
    }

    @Override
    public void onItemClick(int color) {
        if (previewColor == color) return;
        previewColor = color;
        adapter.setSelected(color);
        showPreview();
    }

    private Context getPreviewContext() {
        Context activity = requireContext();
        Context preview = activity.getApplicationContext().createConfigurationContext(activity.getResources().getConfiguration());
        preview = new ContextThemeWrapper(preview, R.style.Theme_App);
        int seed = Setting.getDynamicColor(previewColor);
        if (seed == 0) return preview;
        return DynamicColors.wrapContextIfAvailable(preview, new DynamicColorsOptions.Builder().setContentBasedSource(seed).build());
    }

    private void showPreview() {
        binding.preview.removeAllViews();
        LayoutInflater.from(getPreviewContext()).inflate(R.layout.view_theme_preview, binding.preview, true);
    }

    private void applyColor() {
        int color = previewColor;
        if (color == Setting.getThemeColor()) return;
        Listener listener = (Listener) requireParentFragment();
        dismissNow();
        listener.setTheme(color);
    }

    @Override
    public void onDestroyView() {
        if (binding != null) binding.recycler.setAdapter(null);
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    public interface Listener {

        void setTheme(int color);
    }
}

