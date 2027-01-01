package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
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
    private String displayedToken;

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
        MaterialAlertDialogBuilder builder = saveBuilder();
        ViewSubtitleServiceBinding previous = binding;
        binding = ViewSubtitleServiceBinding.inflate(LayoutInflater.from(builder.getContext()));
        bindService(previous);
        builder.setTitle(getService().label);
        return ServiceDialogActions.attach(builder, binding.getRoot(), supportsPhoneInput() ? R.string.phone_input : 0);
    }

    private void bindService(@Nullable ViewSubtitleServiceBinding previous) {
        Service service = getService();
        binding.serviceKeyInput.setVisibility(service.needsToken ? View.VISIBLE : View.GONE);
        if (service == Service.ASSRT) binding.serviceKeyInput.setHint(R.string.subtitle_search_token_hint);
        if (previous != null) {
            binding.serviceEnabled.setChecked(previous.serviceEnabled.isChecked());
            copyKeyDraft(previous.serviceKey, binding.serviceKey);
            return;
        }
        var option = SubtitleServiceSetting.getOption(service);
        binding.serviceEnabled.setChecked(option.enabled());
        displayedToken = option.token();
        binding.serviceKey.setText(displayedToken);
        binding.serviceKey.setSelection(displayedToken.length());
    }

    private static void copyKeyDraft(EditText source, EditText target) {
        target.setText(source.getText().toString());
        int start = source.getSelectionStart();
        int end = source.getSelectionEnd();
        if (start >= 0 && end >= 0) target.setSelection(start, end);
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
        DialogButtonFocus.bind(getDialog());
        AlertDialog dialog = (AlertDialog) requireDialog();
        ServiceDialogActions.bind(dialog, view -> saveAndDismiss());
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Util.isLeanback()) bindTvFocus(dialog);
        if (supportsPhoneInput()) bindPhoneInput(dialog);
    }

    private void bindPhoneInput(AlertDialog dialog) {
        ServiceDialogActions.find(dialog, android.R.id.button3).setOnClickListener(view -> LocalConnectDialog.show(requireActivity(), "settings"));
        EventBus.getDefault().register(this);
    }

    private void bindTvFocus(AlertDialog dialog) {
        setWidth(0.55f);
        binding.getRoot().setFocusable(false);
        boolean hasKey = getService().needsToken;
        binding.serviceEnabled.setNextFocusDownId(hasKey ? R.id.serviceKey : android.R.id.button1);
        int previous = hasKey ? R.id.serviceKey : R.id.serviceEnabled;
        ServiceDialogActions.find(dialog, android.R.id.button1).setNextFocusUpId(previous);
        ServiceDialogActions.find(dialog, android.R.id.button2).setNextFocusUpId(previous);
        if (hasKey) {
            ServiceDialogActions.find(dialog, android.R.id.button3).setNextFocusUpId(previous);
            dialog.setOnKeyListener((ignored, key, event) -> moveTvKeyFocus(dialog, key, event));
        }
        OneShotPreDrawListener.add(binding.getRoot(), binding.serviceEnabled::requestFocusFromTouch);
    }

    private boolean moveTvKeyFocus(AlertDialog dialog, int key, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || !event.hasNoModifiers() || !binding.serviceKeyInput.hasFocus()) return false;
        if (key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN) return false;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(binding.getRoot());
        if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) return false;
        View target = key == KeyEvent.KEYCODE_DPAD_UP ? binding.serviceEnabled : ServiceDialogActions.find(dialog, android.R.id.button3);
        return target.requestFocus();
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
        String editedToken = getEditedToken();
        if (enabled && !SubtitleServiceSetting.canEnable(service, editedToken)) {
            int message = service == Service.ASSRT ? R.string.subtitle_service_invalid_token : R.string.translation_invalid_key;
            binding.serviceKeyInput.setError(getText(message));
            return;
        }
        SubtitleServiceSetting.put(service, enabled, editedToken);
        getParentFragmentManager().setFragmentResult(RESULT, bundle(service));
        dismiss();
    }

    @Nullable
    private String getEditedToken() {
        var text = binding.serviceKey.getText();
        String token = text == null ? "" : text.toString().trim();
        return token.equals(displayedToken) ? null : token;
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() != ServerEvent.Type.SETTING) return;
        binding.serviceKey.setText(event.text());
        saveAndDismiss();
    }

    @Override
    public void onDestroyView() {
        if (!isRebuildingDialog()) {
            binding = null;
            displayedToken = null;
        }
        super.onDestroyView();
    }
}
