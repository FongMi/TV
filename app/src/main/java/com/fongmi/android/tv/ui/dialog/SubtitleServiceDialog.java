package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewSubtitleServiceBinding;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.setting.SubtitleServiceSetting;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.ui.custom.CustomTextListener;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public final class SubtitleServiceDialog extends BaseAlertDialog {

    public static final String RESULT = "subtitle_service_changed";

    private static final String TAG = "SubtitleServiceDialog";
    private static final String SERVICE = "service";

    private ViewSubtitleServiceBinding binding;

    public static void show(FragmentManager manager, Service service) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        SubtitleServiceDialog dialog = new SubtitleServiceDialog();
        dialog.setArguments(bundle(service));
        dialog.showNow(manager, TAG);
    }

    private static Bundle bundle(Service service) {
        Bundle args = new Bundle();
        args.putString(SERVICE, service.name());
        return args;
    }

    static Service getService(Bundle args) {
        return Service.valueOf(args.getString(SERVICE));
    }

    private Service getService() {
        return getService(requireArguments());
    }

    @Override
    protected ViewBinding getBinding() {
        return binding;
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        MaterialAlertDialogBuilder builder = Util.isLeanback() ? new MaterialAlertDialogBuilder(requireActivity(), R.style.ThemeOverlay_TranslationServiceDialog) : builder();
        binding = ViewSubtitleServiceBinding.inflate(LayoutInflater.from(builder.getContext()));
        if (supportsPhoneInput()) builder.setNeutralButton(R.string.phone_input, null);
        return builder.setTitle(getService().label).setView(getBinding().getRoot()).setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.translation_save, null);
    }

    @Override
    protected void initView() {
        Service service = getService();
        binding.serviceEnabled.setChecked(SubtitleServiceSetting.getOption(service).enabled());
        binding.serviceKeyInput.setVisibility(service.needsToken ? View.VISIBLE : View.GONE);
        if (service == Service.ASSRT) binding.serviceKeyInput.setHint(R.string.subtitle_search_token_hint);
        String token = SubtitleServiceSetting.getToken(service);
        binding.serviceKey.setText(token);
        binding.serviceKey.setSelection(token.length());
    }

    @Override
    protected void initEvent() {
        binding.serviceEnabledRow.setOnClickListener(view -> binding.serviceEnabled.performClick());
        binding.serviceEnabled.setOnCheckedChangeListener((button, checked) -> binding.serviceKeyInput.setError(null));
        binding.serviceKey.addTextChangedListener(new CustomTextListener() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                binding.serviceKeyInput.setError(null);
            }
        });
        binding.serviceKey.setOnEditorActionListener((view, action, event) -> onEditorAction(action));
    }

    private boolean onEditorAction(int action) {
        if (action != EditorInfo.IME_ACTION_DONE) return false;
        saveAndDismiss();
        return true;
    }

    @Override
    public void onStart() {
        super.onStart();
        AlertDialog dialog = (AlertDialog) requireDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> saveAndDismiss());
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Util.isLeanback()) {
            setWidth(0.55f);
            binding.getRoot().setFocusable(false);
            OneShotPreDrawListener.add(binding.getRoot(), binding.serviceEnabled::requestFocusFromTouch);
        }
        if (supportsPhoneInput()) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> LocalConnectDialog.show(requireActivity(), "settings"));
            EventBus.getDefault().register(this);
        }
    }

    @Override
    public void onStop() {
        if (supportsPhoneInput()) EventBus.getDefault().unregister(this);
        super.onStop();
    }

    private boolean supportsPhoneInput() {
        return Util.isLeanback() && getService().needsToken;
    }

    private void saveAndDismiss() {
        Service service = getService();
        boolean enabled = binding.serviceEnabled.isChecked();
        String token = binding.serviceKey.getText() == null ? "" : binding.serviceKey.getText().toString();
        if (enabled && !SubtitleServiceSetting.canEnable(service, token)) {
            int message = service == Service.ASSRT ? R.string.subtitle_service_invalid_token : R.string.translation_invalid_key;
            binding.serviceKeyInput.setError(getText(message));
            return;
        }
        SubtitleServiceSetting.put(service, enabled, token);
        getParentFragmentManager().setFragmentResult(RESULT, bundle(service));
        dismiss();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() != ServerEvent.Type.SETTING) return;
        binding.serviceKey.setText(event.text());
        saveAndDismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
