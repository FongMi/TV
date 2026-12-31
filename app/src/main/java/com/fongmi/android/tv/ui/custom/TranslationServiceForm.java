package com.fongmi.android.tv.ui.custom;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.ListPopupWindow;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServiceBinding;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslationProbe;
import com.fongmi.android.tv.setting.CustomTranslationSetting.Mode;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.ServiceOption;
import com.fongmi.android.tv.setting.TranslationModelCatalog;
import com.fongmi.android.tv.setting.chatgpt.ChatGptAccount;
import com.fongmi.android.tv.setting.chatgpt.ChatGptSignIn;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.textfield.TextInputEditText;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class TranslationServiceForm {

    private static final long MODEL_REFRESH_DELAY_MS = 750;

    private ViewTranslationServiceBinding binding;
    private final Service service;
    private final Config original;
    private final Config displayed;
    @Nullable private final CustomTranslationServiceForm custom;
    private final Runnable modelRefresh = this::refreshModels;
    @Nullable private final Runnable onChanged;
    private List<ModelOption> modelOptions = List.of();
    @Nullable private ListPopupWindow accountPicker;
    @Nullable private String selectedModel;
    @Nullable private SignInRequest signIn;
    @Nullable private SubtitleTranslationProbe probe;
    @Nullable private TextView testAction;
    private boolean signingOut;
    private boolean closed;

    public TranslationServiceForm(ViewTranslationServiceBinding binding, Service service, @Nullable Runnable onChanged) {
        this.binding = binding;
        this.service = service;
        this.onChanged = onChanged;
        ServiceOption option = SubtitleTranslationSetting.getOption(service);
        original = SubtitleTranslationSetting.getLocalConfig(service);
        displayed = option.config();
        custom = service == Service.CUSTOM ? new CustomTranslationServiceForm(binding, Mode.SUBTITLE) : null;
        selectedModel = original.model();
        if (custom == null) {
            String account = service == Service.CLOUDFLARE ? displayed.endpoint() : null;
            TranslationServiceControls.setCredentials(binding, option.enabled(), displayed.key(), account);
        }
        bindConfig();
        bindEvents();
    }

    public void rebind(ViewTranslationServiceBinding binding) {
        dismissPopups();
        TranslationServiceControls.copyDraft(this.binding, binding);
        this.binding = binding;
        modelOptions = List.of();
        if (custom != null) custom.bind(binding);
        bindConfig();
        bindEvents();
    }

    private Context getContext() {
        return binding.getRoot().getContext();
    }

    private void bindEvents() {
        TranslationServiceControls.bindCredentials(binding, service == Service.CLOUDFLARE, this::clearErrors, this::onCredentialsEdited);
        binding.translationModelValue.setOnItemClickListener((parent, view, position, id) -> selectModel(modelOptions.get(position)));
        binding.chatgptAction.setOnClickListener(this::onChatGptAction);
        binding.chatgptManageUsage.setOnClickListener(view -> openBrowser(ChatGptAccount.USAGE_URL));
        TranslationServiceControls.watchTextChanges(this::onFormEdited, binding.translationCustomModel);
    }

    private void onCredentialsEdited() {
        onFormEdited();
        if (!closed && service.hasModel()) App.post(modelRefresh, MODEL_REFRESH_DELAY_MS);
    }

    private void onFormEdited() {
        updateModelLabel();
        onConfigChanged();
    }

    private void bindConfig() {
        boolean hasKey = service.hasKey();
        boolean hasCredentials = hasKey || service == Service.CHATGPT;
        boolean hasModel = service.hasModel();
        binding.translationCredentials.setVisibility(hasCredentials ? View.VISIBLE : View.GONE);
        binding.translationKeyInput.setVisibility(hasKey ? View.VISIBLE : View.GONE);
        binding.translationModel.setVisibility(hasModel ? View.VISIBLE : View.GONE);
        binding.translationCustomModelInput.setVisibility(selectedModel == null ? View.VISIBLE : View.GONE);
        if (hasModel && Util.isMobile()) binding.translationModelValue.ellipsizeMiddle();
        if (!hasCredentials && hasModel) bindModelFirstFieldSpacing();
        updateModelLabel();
        bindChatGptAccount();
    }

    private void bindModelFirstFieldSpacing() {
        var params = (ViewGroup.MarginLayoutParams) binding.translationModel.getLayoutParams();
        params.topMargin = getContext().getResources().getDimensionPixelSize(R.dimen.service_dialog_first_field_spacing);
        binding.translationModel.setLayoutParams(params);
    }

    private void bindModelOptions(Config config) {
        List<ModelOption> options = getModelOptions(config);
        if (modelOptions.equals(options)) return;
        binding.translationModelValue.dismissDropDown();
        modelOptions = options;
        binding.translationModelValue.setOptions(options.stream().map(ModelOption::label).toArray(String[]::new));
    }

    private List<ModelOption> getModelOptions(Config config) {
        List<ModelOption> options = new ArrayList<>();
        for (String model : config.getModels()) options.add(new ModelOption(model, model));
        String configured = config.getModel();
        if (!configured.isEmpty() && options.stream().noneMatch(option -> configured.equals(option.id()))) options.add(new ModelOption(configured, configured));
        if (service == Service.DOUBAO || service == Service.OPENAI && !config.endpoint().isEmpty() && !Config.isOfficialOpenAi(config.getUrl())) options.add(new ModelOption(null, getContext().getString(R.string.translation_custom_model)));
        return options;
    }

    private void selectModel(ModelOption choice) {
        onConfigChanged();
        String previous = readConfig().model();
        selectedModel = choice.id();
        binding.translationCustomModelInput.setVisibility(selectedModel == null ? View.VISIBLE : View.GONE);
        if (selectedModel == null) {
            binding.translationCustomModel.setText(previous);
            binding.translationCustomModel.requestFocus();
        }
        updateModelLabel();
    }

    private void bindChatGptAccount() {
        binding.chatgptAccount.setVisibility(service == Service.CHATGPT ? View.VISIBLE : View.GONE);
        if (service != Service.CHATGPT) return;
        ChatGptAccount.Profile active = ChatGptAccount.get().active();
        binding.chatgptUser.setText(active == null ? null : active.label());
        binding.chatgptUser.setVisibility(active == null ? View.GONE : View.VISIBLE);
        binding.chatgptAction.setEnabled(!signingOut);
        binding.chatgptManageUsage.setVisibility(active == null ? View.GONE : View.VISIBLE);
        binding.chatgptAction.setText(signIn != null ? R.string.dialog_negative : active == null ? R.string.chatgpt_sign_in : R.string.chatgpt_sign_out);
    }

    private void onChatGptAction(View view) {
        if (signIn != null) {
            cancelSignIn();
            bindChatGptAccount();
            return;
        }
        ChatGptAccount.Profile active = ChatGptAccount.get().active();
        if (active == null) chooseChatGptAccount();
        else signOut(active);
    }

    private void chooseChatGptAccount() {
        List<ChatGptAccount.Profile> profiles = ChatGptAccount.get().profiles();
        if (profiles.isEmpty()) {
            startSignIn(null);
            return;
        }
        Context context = getContext();
        List<String> labels = new ArrayList<>();
        for (ChatGptAccount.Profile profile : profiles) labels.add(profile.label());
        labels.add(context.getString(R.string.chatgpt_another_account));
        if (accountPicker != null) accountPicker.dismiss();
        ListPopupWindow popup = new ListPopupWindow(context);
        popup.setAnchorView(binding.chatgptAction);
        popup.setWidth(binding.translationEnabledRow.getWidth());
        popup.setModal(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, labels));
        popup.setOnItemClickListener((parent, view, position, id) -> onAccountSelected(popup, profiles, position));
        accountPicker = popup;
        popup.show();
    }

    private void onAccountSelected(ListPopupWindow popup, List<ChatGptAccount.Profile> profiles, int position) {
        popup.dismiss();
        startSignIn(position < profiles.size() ? profiles.get(position).clientId() : null);
    }

    private void startSignIn(@Nullable String clientId) {
        clearTest();
        SignInRequest request = new SignInRequest();
        signIn = request;
        bindChatGptAccount();
        showFeedback(getContext().getString(R.string.chatgpt_pending), false);
        new Thread(() -> runSignIn(request, clientId), "ChatGPT sign-in").start();
    }

    private void launchSignIn(SignInRequest request, ChatGptSignIn attempt) {
        if (signIn != request) {
            attempt.close();
            return;
        }
        request.attempt = attempt;
        if (!openBrowser(attempt.url())) {
            cancelSignIn();
            bindChatGptAccount();
        }
    }

    private boolean openBrowser(String url) {
        try {
            getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
            return true;
        } catch (ActivityNotFoundException e) {
            Notify.show(R.string.chatgpt_browser_required);
            return false;
        }
    }

    private void runSignIn(SignInRequest request, @Nullable String clientId) {
        int result = 0;
        ChatGptAccount account = ChatGptAccount.get();
        try (ChatGptSignIn attempt = account.begin(clientId)) {
            App.post(() -> launchSignIn(request, attempt));
            account.complete(attempt);
        } catch (ChatGptSignIn.DeniedException | ChatGptAccount.PermissionException e) {
            result = R.string.chatgpt_permission;
        } catch (IOException e) {
            result = R.string.chatgpt_error;
        }
        int message = result;
        App.post(() -> finishSignIn(request, message));
    }

    private void finishSignIn(SignInRequest request, int message) {
        if (signIn != request) return;
        clearTest();
        signIn = null;
        bindChatGptAccount();
        if (message != 0) showFeedback(getContext().getString(message), true);
        else notifyChanged();
    }

    private void cancelSignIn() {
        SignInRequest request = signIn;
        if (request == null) return;
        signIn = null;
        if (request.attempt != null) request.attempt.close();
        clearTest();
    }

    private void signOut(ChatGptAccount.Profile active) {
        clearTest();
        signingOut = true;
        bindChatGptAccount();
        new Thread(() -> revokeChatGptSession(active), "ChatGPT sign-out").start();
    }

    private void revokeChatGptSession(ChatGptAccount.Profile active) {
        int result;
        try {
            result = ChatGptAccount.get().signOut(active.clientId()) ? 0 : R.string.chatgpt_signed_out_locally;
        } catch (IOException e) {
            result = R.string.chatgpt_sign_out_error;
        }
        int message = result;
        App.post(() -> finishSignOut(message));
    }

    private void finishSignOut(int message) {
        signingOut = false;
        if (!closed) bindChatGptAccount();
        notifyChanged();
        Notify.show(message);
    }

    private void updateModelLabel() {
        if (!service.hasModel()) return;
        Config config = SubtitleTranslationSetting.resolve(readConfig());
        bindModelOptions(config);
        String model = selectedModel == null ? null : config.getModel();
        String label = model == null ? getContext().getString(R.string.translation_custom_model) : model;
        binding.translationModelValue.setChoice(modelOptions.indexOf(new ModelOption(model, label)), label);
    }

    public void refreshModels() {
        if (closed || !service.hasModel()) return;
        TranslationModelCatalog.refresh(SubtitleTranslationSetting.resolve(readConfig()), this::onModelsUpdated);
    }

    private void onModelsUpdated() {
        if (closed) return;
        String previous = binding.translationModelValue.getText().toString();
        updateModelLabel();
        if (!previous.contentEquals(binding.translationModelValue.getText())) clearTest();
    }

    private Config readConfig() {
        if (custom != null) return custom.readConfig();
        String model = selectedModel == null ? value(binding.translationCustomModel) : selectedModel;
        boolean editableEndpoint = service == Service.CLOUDFLARE;
        String endpoint = editableEndpoint ? value(binding.translationAccount) : original.endpoint();
        Config draft = new Config(service, endpoint, value(binding.translationKey), model);
        boolean connectionUnchanged = draft.key().equals(displayed.key()) && (!editableEndpoint || draft.endpoint().equals(displayed.endpoint()));
        return connectionUnchanged ? new Config(service, original.endpoint(), original.key(), model) : draft;
    }

    private static String value(TextInputEditText field) {
        return field.getText() == null ? "" : field.getText().toString();
    }

    private void clearErrors() {
        binding.translationAccountInput.setError(null);
        binding.translationKeyInput.setError(null);
        binding.translationCustomModelInput.setError(null);
    }

    private void onConfigChanged() {
        clearErrors();
        clearTest();
    }

    public boolean save() {
        if (signIn != null || signingOut) return false;
        boolean enabled = binding.translationEnabled.isChecked();
        if (custom != null) {
            if (!custom.save(enabled)) return false;
        } else {
            Config config = readConfig();
            if (enabled && !validate(SubtitleTranslationSetting.resolve(config))) return false;
            SubtitleTranslationSetting.putConfig(config, enabled);
        }
        notifyChanged();
        return true;
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private boolean validate(Config config) {
        clearErrors();
        if (service == Service.CHATGPT && !SubtitleTranslationSetting.isReady(config)) {
            showFeedback(getContext().getString(R.string.chatgpt_permission), true);
            return false;
        }
        SubtitleTranslationSetting.Field error = config.validate();
        if (error == null) return true;
        showError(error);
        return false;
    }

    public void bindTestAction(TextView button) {
        testAction = button;
        button.setOnClickListener(this::onTest);
        updateTestAction();
    }

    private void updateTestAction() {
        if (testAction != null) testAction.setText(probe == null ? R.string.module_test : R.string.translation_stop_test);
    }

    private void onTest(View view) {
        if (probe != null) {
            clearTest();
            return;
        }
        if (signIn != null || signingOut) return;
        clearTest();
        if (custom != null && !custom.checkCurrent()) return;
        Config config = SubtitleTranslationSetting.resolve(readConfig());
        if (!validate(config)) return;
        String language = SubtitleTranslationSetting.getTargetLanguage();
        Util.hideKeyboard(view);
        SubtitleTranslationProbe task = new SubtitleTranslationProbe();
        probe = task;
        updateTestAction();
        showFeedback(getContext().getString(R.string.module_testing), false);
        new Thread(() -> runTest(task, config, language), "Subtitle translation test").start();
    }

    private void runTest(SubtitleTranslationProbe task, Config config, String language) {
        SubtitleTranslationProbe.Result result = task.run(config, language);
        App.post(() -> showTestResult(task, result, language));
    }

    private void showTestResult(SubtitleTranslationProbe task, SubtitleTranslationProbe.Result result, String language) {
        if (probe != task) return;
        probe = null;
        updateTestAction();
        if (result.error() != 0) showFeedback(getContext().getString(result.error()), true);
        else showFeedback(getContext().getString(R.string.translation_test_result, SubtitleTranslationProbe.sample(language), result.translation()), false);
    }

    private void showFeedback(CharSequence text, boolean error) {
        TranslationServiceControls.showFeedback(binding.translationTestResult, text, error);
    }

    private void clearTest() {
        if (probe != null) probe.cancel();
        probe = null;
        updateTestAction();
        binding.translationTestResult.setVisibility(View.GONE);
    }

    private void showError(SubtitleTranslationSetting.Field error) {
        switch (error) {
            case ENDPOINT -> showEndpointError();
            case KEY -> TranslationServiceControls.showFieldError(binding.translationKeyInput, R.string.translation_invalid_key);
            case MODEL -> showModelError();
        }
    }

    private void showEndpointError() {
        if (service == Service.CUSTOM) TranslationServiceControls.showFieldError(binding.translationAccountInput, R.string.translation_custom_invalid_url);
        else if (service == Service.CLOUDFLARE) TranslationServiceControls.showFieldError(binding.translationAccountInput, R.string.translation_cloudflare_invalid_account);
        else showFeedback(getContext().getString(R.string.content_translation_check_settings), true);
    }

    private void showModelError() {
        if (selectedModel == null) {
            TranslationServiceControls.showFieldError(binding.translationCustomModelInput, R.string.translation_invalid_model);
            return;
        }
        var model = binding.translationModelValue;
        Util.hideKeyboard(model);
        model.requestFocus();
        model.showDropDown();
    }

    public void close() {
        closed = true;
        App.removeCallbacks(modelRefresh);
        clearTest();
        cancelSignIn();
        testAction = null;
        dismissPopups();
    }

    private void dismissPopups() {
        binding.translationModelValue.dismissDropDown();
        if (accountPicker != null) accountPicker.dismiss();
        accountPicker = null;
    }

    private static final class SignInRequest {
        @Nullable private ChatGptSignIn attempt;
    }

    private record ModelOption(@Nullable String id, String label) {
    }
}
