package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.view.View;
import android.widget.Button;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServiceBinding;
import com.fongmi.android.tv.player.audio.AudioTranslationProbe;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.AudioTranslationSetting.CredentialError;
import com.fongmi.android.tv.setting.AudioTranslationSetting.Credentials;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.textfield.TextInputEditText;

public final class AudioTranslationServiceForm {

    private final ViewTranslationServiceBinding binding;
    private final AudioTranslationService service;
    private final Credentials original;
    @Nullable private Button testAction;
    @Nullable private AudioTranslationProbe probe;

    public AudioTranslationServiceForm(ViewTranslationServiceBinding binding, AudioTranslationService service) {
        this.binding = binding;
        this.service = service;
        original = AudioTranslationSetting.getCredentials(service);
        bindEnabled();
        bindCredentials();
        bindEdits();
    }

    private void bindEnabled() {
        binding.translationEnabled.setChecked(AudioTranslationSetting.isEnabled(service));
        binding.translationEnabledRow.setOnClickListener(view -> binding.translationEnabled.performClick());
        binding.translationEnabled.setOnCheckedChangeListener((button, checked) -> clearCredentialErrors());
    }

    private void bindCredentials() {
        binding.translationKey.setText(original.key());
        if (service == AudioTranslationService.CLOUDFLARE) bindCloudflareCredentials();
    }

    private void bindEdits() {
        TranslationServiceControls.watchTextChanges(this::onCredentialsChanged, binding.translationKey, binding.translationAccount);
    }

    private void onCredentialsChanged() {
        clearCredentialErrors();
        clearTest();
    }

    private void bindCloudflareCredentials() {
        binding.translationKeyInput.setHint(R.string.translation_cloudflare_token);
        binding.translationAccountInput.setVisibility(View.VISIBLE);
        binding.translationAccount.setText(original.account());
    }

    private Credentials readCredentials() {
        return new Credentials(value(binding.translationKey), value(binding.translationAccount));
    }

    public boolean save() {
        Credentials config = readCredentials();
        boolean enabled = binding.translationEnabled.isChecked();
        if ((enabled || !config.key().isEmpty()) && !validate(config)) return false;
        if (!config.equals(original)) AudioTranslationSetting.putCredentials(service, config);
        AudioTranslationSetting.putEnabled(service, enabled);
        return true;
    }

    public void bindTestAction(Button button) {
        testAction = button;
        button.setOnClickListener(this::onTest);
        updateTestAction();
    }

    private void onTest(View view) {
        boolean running = probe != null;
        clearTest();
        if (running) return;
        Credentials config = readCredentials();
        if (!validate(config)) return;
        Util.hideKeyboard(view);
        var selection = AudioTranslationSetting.selection(service, config, "en", AudioTranslationSetting.getModel(service));
        AudioTranslationProbe task = new AudioTranslationProbe(view.getResources());
        probe = task;
        updateTestAction();
        showFeedback(view.getContext().getString(R.string.module_testing), false);
        new Thread(() -> runTest(task, selection), "Audio translation test").start();
    }

    private void runTest(AudioTranslationProbe task, AudioTranslationService.Selection selection) {
        AudioTranslationProbe.Result result = task.run(selection);
        App.post(() -> showTestResult(task, result));
    }

    private void showTestResult(AudioTranslationProbe task, AudioTranslationProbe.Result result) {
        if (probe != task) return;
        probe = null;
        updateTestAction();
        Context context = binding.getRoot().getContext();
        if (result.error() != 0) showFeedback(context.getString(result.error()), true);
        else showFeedback(context.getString(R.string.audio_translation_test_result, result.translation(), result.elapsedNanos() / 1_000_000_000.0), false);
    }

    private void showFeedback(CharSequence message, boolean error) {
        TranslationServiceControls.showFeedback(binding.translationTestResult, message, error);
    }

    private void updateTestAction() {
        if (testAction != null) testAction.setText(probe == null ? R.string.module_test : R.string.translation_stop_test);
    }

    private void clearTest() {
        if (probe != null) probe.cancel();
        probe = null;
        updateTestAction();
        binding.translationTestResult.setVisibility(View.GONE);
    }

    public void close() {
        clearTest();
        testAction = null;
    }

    private boolean validate(Credentials config) {
        clearCredentialErrors();
        CredentialError error = AudioTranslationSetting.getCredentialError(service, config);
        if (error == null) return true;
        switch (error) {
            case KEY -> TranslationServiceControls.showFieldError(binding.translationKeyInput, R.string.translation_invalid_key);
            case KEY_TYPE -> TranslationServiceControls.showFieldError(binding.translationKeyInput, R.string.audio_translation_doubao_key_required);
            case ACCOUNT -> TranslationServiceControls.showFieldError(binding.translationAccountInput, R.string.translation_cloudflare_invalid_account);
        }
        return false;
    }

    private void clearCredentialErrors() {
        binding.translationKeyInput.setError(null);
        binding.translationAccountInput.setError(null);
    }

    private static String value(TextInputEditText field) {
        return field.getText() == null ? "" : field.getText().toString().strip();
    }
}
