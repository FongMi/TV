package com.fongmi.android.tv.ui.custom;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServiceBinding;
import com.fongmi.android.tv.setting.CustomTranslationSetting;
import com.fongmi.android.tv.setting.CustomTranslationSetting.Mode;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Field;

final class CustomTranslationServiceForm {

    private final ViewTranslationServiceBinding binding;
    private final CustomTranslationSetting settings = CustomTranslationSetting.current();
    private final Mode mode;
    private final Config original;

    CustomTranslationServiceForm(ViewTranslationServiceBinding binding, Mode mode) {
        this.binding = binding;
        this.mode = mode;
        original = settings.connection(mode);
        bindConnectionFields();
        bindConnection(original);
        binding.translationEnabled.setChecked(settings.isEnabled(mode));
        TranslationServiceControls.watchTextChanges(this::clearToken, binding.translationAccount);
    }

    private void bindConnectionFields() {
        var endpoint = binding.translationAccountInput;
        var token = binding.translationKeyInput;
        var endpointParams = (ViewGroup.MarginLayoutParams) endpoint.getLayoutParams();
        var tokenParams = (ViewGroup.MarginLayoutParams) token.getLayoutParams();
        tokenParams.topMargin = endpointParams.topMargin;
        endpointParams.topMargin = 0;
        binding.translationCredentials.removeView(endpoint);
        binding.translationCredentials.addView(endpoint, 0, endpointParams);
        token.setHint(R.string.translation_optional_token);
        endpoint.setHint(R.string.translation_base_url);
        endpoint.setVisibility(View.VISIBLE);
    }

    Config readConfig() {
        return CustomTranslationSetting.config(value(binding.translationAccount), value(binding.translationKey));
    }

    boolean checkCurrent() {
        if (settings.isCurrent(mode)) return true;
        showConfigurationChanged();
        return false;
    }

    boolean save(boolean enabled) {
        if (!checkCurrent()) return false;
        Config draft = readConfig();
        boolean changed = !draft.equals(original);
        if ((changed || enabled) && !validateConnection(changed ? draft : settings.connection(mode))) return false;
        boolean saved = changed ? settings.save(mode, draft, enabled) : settings.saveEnabled(mode, enabled);
        if (saved) return true;
        showConfigurationChanged();
        return false;
    }

    private boolean validateConnection(Config config) {
        binding.translationKeyInput.setError(null);
        binding.translationAccountInput.setError(null);
        Field error = config.validate();
        if (error == null) return true;
        if (error == Field.KEY) TranslationServiceControls.showFieldError(binding.translationKeyInput, R.string.translation_invalid_key);
        else TranslationServiceControls.showFieldError(binding.translationAccountInput, R.string.translation_custom_invalid_url);
        return false;
    }

    private void bindConnection(Config config) {
        binding.translationAccount.setText(config.endpoint());
        binding.translationKey.setText(config.key());
    }

    private void clearToken() {
        binding.translationKey.setText("");
    }

    private void showConfigurationChanged() {
        var context = binding.getRoot().getContext();
        TranslationServiceControls.showFeedback(binding.translationTestResult, context.getText(R.string.translation_custom_config_changed), true);
    }

    private static String value(EditText field) {
        return field.getText() == null ? "" : field.getText().toString();
    }
}
