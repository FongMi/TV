package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.databinding.DialogConfigBinding;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.ui.custom.CustomTextListener;
import com.fongmi.android.tv.ui.fragment.SettingFragment;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.UrlUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class ConfigDialog extends BaseAlertDialog {

    private static final String TAG = "config-editor";
    private static final String TYPE = "type";
    private static final String EDIT = "edit";
    private static final String ORIGINAL = "original";

    private DialogConfigBinding binding;
    private boolean append = true;
    private String original;

    public static ConfigDialog create() {
        ConfigDialog dialog = new ConfigDialog();
        dialog.setArguments(new Bundle());
        return dialog;
    }

    public ConfigDialog vod() {
        requireArguments().putInt(TYPE, 0);
        return this;
    }

    public ConfigDialog live() {
        requireArguments().putInt(TYPE, 1);
        return this;
    }

    public ConfigDialog wall() {
        requireArguments().putInt(TYPE, 2);
        return this;
    }

    public ConfigDialog edit() {
        requireArguments().putBoolean(EDIT, true);
        return this;
    }

    public void show(Fragment fragment) {
        FragmentManager manager = fragment.getChildFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) showNow(manager, TAG);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() == null) {
            setShowsDialog(false);
            dismissAllowingStateLoss();
            return;
        }
        original = savedInstanceState == null ? getConfig().getUrl() : savedInstanceState.getString(ORIGINAL, getConfig().getUrl());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ORIGINAL, original);
    }

    private int getType() {
        return requireArguments().getInt(TYPE);
    }

    private boolean isEditing() {
        return requireArguments().getBoolean(EDIT);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogConfigBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        int type = getType();
        return saveBuilder().setTitle(type == 0 ? R.string.setting_vod : type == 1 ? R.string.setting_live : R.string.setting_wall).setView(getBinding().getRoot()).setPositiveButton(isEditing() ? R.string.dialog_edit : R.string.dialog_positive, this::onPositive).setNegativeButton(R.string.dialog_negative, null);
    }

    @Override
    protected void initView() {
        binding.name.setText(getConfig().getName());
        binding.url.setText(original);
        binding.input.setVisibility(isEditing() ? View.VISIBLE : View.GONE);
        binding.url.setSelection(TextUtils.isEmpty(original) ? 0 : original.length());
    }

    @Override
    protected void initEvent() {
        binding.choose.setEndIconOnClickListener(this::onChoose);
        TooltipCompat.setTooltipText(binding.choose.findViewById(com.google.android.material.R.id.text_input_end_icon), binding.choose.getEndIconContentDescription());
        binding.url.addTextChangedListener(new CustomTextListener() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                detect(s.toString());
            }
        });
        binding.url.setOnEditorActionListener((textView, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) onPositive(null, 0);
            return true;
        });
    }

    private Config getConfig() {
        return switch (getType()) {
            case 0 -> VodConfig.get().getConfig();
            case 1 -> LiveConfig.get().getConfig();
            case 2 -> WallConfig.get().getConfig();
            default -> null;
        };
    }

    private void onChoose(View view) {
        FileChooser.from(launcher).show();
    }

    private void detect(String s) {
        if (append && "h".equalsIgnoreCase(s)) {
            append = false;
            binding.url.append("ttp://");
        } else if (append && "f".equalsIgnoreCase(s)) {
            append = false;
            binding.url.append("ile://");
        } else if (append && "a".equalsIgnoreCase(s)) {
            append = false;
            binding.url.append("ssets://");
        } else if (s.length() > 1) {
            append = false;
        } else if (s.isEmpty()) {
            append = true;
        }
    }

    private void onPositive(DialogInterface dialog, int which) {
        String url = binding.url.getText().toString().trim();
        String name = binding.name.getText().toString().trim();
        int type = getType();
        if (isEditing()) Config.find(original, type).url(url).name(name).update();
        if (url.isEmpty()) Config.delete(original, type);
        ((ConfigListener) requireParentFragment()).setConfig(Config.find(url, type));
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onFileResult);

    private void onFileResult(ActivityResult result) {
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null || !canApplyFile()) return;
        Uri uri = data.getData();
        if (!FileChooser.isFileSource(uri)) return;
        if (ContentResolver.SCHEME_CONTENT.equalsIgnoreCase(uri.getScheme())) PermissionUtil.requestFile(this, granted -> resolveFile(uri));
        else resolveFile(uri);
    }

    private void resolveFile(Uri uri) {
        if (canApplyFile()) FileChooser.getFileUri(uri, this::onFileReady);
    }

    private boolean canApplyFile() {
        return getDialog() != null && isAdded() && !getParentFragmentManager().isStateSaved();
    }

    private void onFileReady(Uri uri) {
        if (!canApplyFile()) return;
        ((SettingFragment) requireParentFragment()).loadConfig(Config.find(UrlUtil.toLocalUrl(uri), getType()));
        dismiss();
    }
}
