package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.databinding.DialogConfigBinding;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.ui.custom.CustomTextListener;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.UrlUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public class ConfigDialog extends BaseAlertDialog {

    private static final String TAG = "config";
    private static final String TYPE = "type";
    private static final String EDIT = "edit";
    private static final String ORIGINAL = "original";
    private static final String APPEND = "append";
    private static final String DRAFT_NAME = "draft_name";
    private static final String DRAFT_URL = "draft_url";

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

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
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
        original = savedInstanceState == null ? getUrl() : savedInstanceState.getString(ORIGINAL);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ORIGINAL, original);
        outState.putBoolean(APPEND, append);
        if (binding == null) return;
        outState.putString(DRAFT_NAME, binding.name.getText().toString());
        outState.putString(DRAFT_URL, binding.text.getText().toString());
    }

    private int getType() {
        return requireArguments().getInt(TYPE);
    }

    private boolean isEditing() {
        return requireArguments().getBoolean(EDIT);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        if (savedInstanceState != null) {
            binding.name.setText(savedInstanceState.getString(DRAFT_NAME, ""));
            binding.text.setText(savedInstanceState.getString(DRAFT_URL, original));
            append = savedInstanceState.getBoolean(APPEND, true);
        }
        return dialog;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogConfigBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        binding.text.setText(original);
        binding.button1.setText(isEditing() ? R.string.dialog_edit : R.string.dialog_positive);
    }

    @Override
    protected void initEvent() {
        binding.phone.setOnClickListener(view -> LocalConnectDialog.show(requireActivity(), "settings"));
        binding.choose.setOnClickListener(this::onChoose);
        binding.button1.setOnClickListener(this::onPositive);
        binding.button2.setOnClickListener(this::onNegative);
        binding.text.addTextChangedListener(new CustomTextListener() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                detect(s.toString());
            }
        });
        binding.text.setOnEditorActionListener((textView, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) binding.button1.performClick();
            return true;
        });
    }

    private String getUrl() {
        return switch (getType()) {
            case 0 -> VodConfig.getUrl();
            case 1 -> LiveConfig.getUrl();
            case 2 -> WallConfig.getUrl();
            default -> "";
        };
    }

    private void onChoose(View view) {
        FileChooser.from(launcher).show();
    }

    private void detect(String s) {
        if (append && "h".equalsIgnoreCase(s)) {
            append = false;
            binding.text.append("ttp://");
        } else if (append && "f".equalsIgnoreCase(s)) {
            append = false;
            binding.text.append("ile://");
        } else if (append && "a".equalsIgnoreCase(s)) {
            append = false;
            binding.text.append("ssets://");
        } else if (s.length() > 1) {
            append = false;
        } else if (s.isEmpty()) {
            append = true;
        }
    }

    private void onPositive(View view) {
        String name = binding.name.getText().toString().trim();
        String text = binding.text.getText().toString().trim();
        int type = getType();
        if (isEditing()) Config.find(original, type).url(text).update();
        if (text.isEmpty()) Config.delete(original, type);
        if (name.isEmpty()) ((ConfigListener) requireActivity()).setConfig(Config.find(text, type));
        else ((ConfigListener) requireActivity()).setConfig(Config.find(text, name, type));
        dismiss();
    }

    private void onNegative(View view) {
        dismiss();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() != ServerEvent.Type.SETTING) return;
        binding.name.setText(event.name());
        binding.text.setText(event.text());
    }

    @Override
    public void onStart() {
        super.onStart();
        setWidth(0.55f);
        if (getShowsDialog()) EventBus.getDefault().register(this);
    }

    @Override
    public void onStop() {
        super.onStop();
        if (getShowsDialog()) EventBus.getDefault().unregister(this);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> FileChooser.getFileUri(result, this::setConfig));

    private void setConfig(Uri uri) {
        if (!isAdded() || !getShowsDialog()) return;
        ((ConfigListener) requireActivity()).setConfig(Config.find(UrlUtil.toLocalUrl(uri), getType()));
        dismiss();
    }
}
