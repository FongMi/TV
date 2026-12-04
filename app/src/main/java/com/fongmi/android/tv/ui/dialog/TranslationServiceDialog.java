package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServiceBinding;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.ui.custom.AudioTranslationServiceForm;
import com.fongmi.android.tv.ui.custom.TranslationServiceForm;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.stream.Stream;

public final class TranslationServiceDialog extends BaseAlertDialog {

    public static final String RESULT = "translation_service_changed";
    private static final String TAG = "TranslationServiceDialog";
    private static final String SERVICE = "service";
    private static final String AUDIO = "audio";

    private ViewTranslationServiceBinding binding;
    @Nullable private Service service;
    @Nullable private AudioTranslationService audioService;
    @Nullable private TranslationServiceForm form;
    @Nullable private AudioTranslationServiceForm audioForm;

    public static void show(FragmentManager manager, Service service) {
        show(manager, service.name(), false);
    }

    public static void show(FragmentManager manager, AudioTranslationService service) {
        show(manager, service.name(), true);
    }

    private static void show(FragmentManager manager, String service, boolean audio) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        Bundle arguments = new Bundle();
        arguments.putString(SERVICE, service);
        arguments.putBoolean(AUDIO, audio);
        TranslationServiceDialog dialog = new TranslationServiceDialog();
        dialog.setArguments(arguments);
        dialog.showNow(manager, TAG);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String name = requireArguments().getString(SERVICE);
        if (requireArguments().getBoolean(AUDIO)) audioService = AudioTranslationService.find(name);
        else service = Service.find(name);
        if (service == null && audioService == null) {
            setShowsDialog(false);
            dismiss();
        }
    }

    @Override
    protected ViewBinding getBinding() {
        return binding;
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        MaterialAlertDialogBuilder builder = builder();
        binding = ViewTranslationServiceBinding.inflate(LayoutInflater.from(builder.getContext()));
        if (audioService != null) {
            audioForm = new AudioTranslationServiceForm(binding, audioService);
            builder.setTitle(audioService.label);
        } else {
            FragmentManager manager = getParentFragmentManager();
            form = new TranslationServiceForm(binding, service, () -> notifyChanged(manager));
            builder.setTitle(service.label);
        }
        return ServiceDialogActions.attach(builder, binding.getRoot(), R.string.module_test);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (form == null && audioForm == null) return;
        AlertDialog dialog = (AlertDialog) requireDialog();
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        TextView test = ServiceDialogActions.find(dialog, android.R.id.button3);
        if (form != null) form.bindTestAction(test);
        else audioForm.bindTestAction(test);
        ServiceDialogActions.bind(dialog, this::save);
        if (Util.isLeanback()) bindTvFocus(dialog, test);
        if (form != null) form.refreshModels();
    }

    private void bindTvFocus(AlertDialog dialog, View test) {
        setWidth(0.55f);
        binding.getRoot().setFocusable(false);
        OneShotPreDrawListener.add(binding.getRoot(), binding.translationEnabled::requestFocusFromTouch);
        dialog.setOnKeyListener((ignored, key, event) -> moveTvFocus(dialog, test, key, event));
    }

    private boolean moveTvFocus(AlertDialog dialog, View test, int key, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!vertical && key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        if (binding.translationModelValue.isPopupShowing() || isKeyboardVisible()) return false;
        View focused = dialog.getCurrentFocus();
        if (focused == null) return false;
        return vertical ? moveVerticalFocus(focused, test, key) : moveKeyFieldFocus(focused, key);
    }

    private boolean moveVerticalFocus(View focused, View test, int key) {
        if (binding.translationKeyInput.hasFocus()) focused = binding.translationKey;
        if (binding.translationModel.hasFocus()) focused = binding.translationModelValue;
        if (focused == binding.chatgptManageUsage) focused = binding.chatgptAction;
        List<View> fields = focusableFields();
        int position = fields.indexOf(focused);
        if (focused.getParent() == test.getParent()) position = fields.size();
        if (position < 0) return false;
        int next = position + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
        if (next < 0 || next > fields.size()) return true;
        View target = next == fields.size() ? test : fields.get(next);
        return target.requestFocus();
    }

    private List<View> focusableFields() {
        var credentials = binding.translationCredentials;
        boolean endpointFirst = credentials.indexOfChild(binding.translationAccountInput) < credentials.indexOfChild(binding.translationKeyInput);
        View first = endpointFirst ? binding.translationAccount : binding.translationKey;
        View second = endpointFirst ? binding.translationKey : binding.translationAccount;
        return Stream.of(binding.translationEnabled, first, second, binding.chatgptAction, binding.translationModelValue, binding.translationCustomModel)
                .filter(view -> view.isShown() && view.isEnabled()).toList();
    }

    private boolean moveKeyFieldFocus(View focused, int key) {
        if (!binding.translationKeyInput.hasFocus()) return false;
        View icon = binding.translationKeyInput.findViewById(com.google.android.material.R.id.text_input_end_icon);
        boolean rtl = binding.translationKeyInput.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean towardIcon = key == (rtl ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        if (towardIcon && focused == binding.translationKey) return icon.requestFocus();
        return !towardIcon && focused == icon && binding.translationKey.requestFocus();
    }

    private boolean isKeyboardVisible() {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(binding.getRoot());
        return insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
    }

    private void save(View view) {
        if (!(form != null ? form.save() : audioForm.save())) return;
        if (audioForm != null) notifyChanged(getParentFragmentManager());
        dismiss();
    }

    private static void notifyChanged(FragmentManager manager) {
        if (!manager.isDestroyed()) manager.setFragmentResult(RESULT, Bundle.EMPTY);
    }

    @Override
    public void onDestroyView() {
        if (form != null) form.close();
        if (audioForm != null) audioForm.close();
        form = null;
        audioForm = null;
        binding = null;
        super.onDestroyView();
    }
}
