package com.fongmi.android.tv.ui.custom;

import android.graphics.Rect;
import android.text.Editable;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServiceBinding;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.textfield.TextInputLayout;

public final class TranslationServiceControls {

    private TranslationServiceControls() {
    }

    static void setCredentials(ViewTranslationServiceBinding binding, boolean enabled, String key, @Nullable String account) {
        binding.translationEnabled.setChecked(enabled);
        binding.translationKey.setText(key);
        if (account != null) binding.translationAccount.setText(account);
    }

    static void bindCredentials(ViewTranslationServiceBinding binding, boolean cloudflare, Runnable clearErrors, Runnable onEdited) {
        if (cloudflare) {
            binding.translationKeyInput.setHint(R.string.translation_cloudflare_token);
            binding.translationAccountInput.setVisibility(View.VISIBLE);
        }
        binding.translationEnabledRow.setOnClickListener(view -> binding.translationEnabled.performClick());
        binding.translationEnabled.setOnCheckedChangeListener((button, checked) -> clearErrors.run());
        watchTextChanges(onEdited, binding.translationKey, binding.translationAccount);
    }

    public static void copyInput(EditText source, EditText target) {
        target.setText(source.getText().toString());
        int start = source.getSelectionStart();
        int end = source.getSelectionEnd();
        if (start >= 0 && end >= 0) target.setSelection(start, end);
    }

    static void copyDraft(ViewTranslationServiceBinding source, ViewTranslationServiceBinding target) {
        target.translationEnabled.setChecked(source.translationEnabled.isChecked());
        copyInput(source.translationAccount, target.translationAccount);
        copyInput(source.translationKey, target.translationKey);
        copyInput(source.translationCustomModel, target.translationCustomModel);
        TextView result = source.translationTestResult;
        if (result.getVisibility() != View.VISIBLE) return;
        target.translationTestResult.setActivated(result.isActivated());
        target.translationTestResult.setText(result.getText());
        target.translationTestResult.setVisibility(View.VISIBLE);
    }

    static void watchTextChanges(Runnable onChanged, EditText... fields) {
        for (EditText field : fields) watchTextChanges(field, onChanged);
    }

    private static void watchTextChanges(EditText field, Runnable onChanged) {
        field.addTextChangedListener(new CustomTextListener() {
            private String previous;

            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                previous = text.toString();
            }

            @Override
            public void afterTextChanged(Editable text) {
                boolean changed = !TextUtils.equals(previous, text);
                previous = null;
                if (changed) onChanged.run();
            }
        });
    }

    static void showFeedback(TextView message, CharSequence text, boolean error) {
        message.setActivated(error);
        message.setText(text);
        message.setVisibility(View.VISIBLE);
        reveal(message);
    }

    static void showFieldError(TextInputLayout field, @StringRes int error) {
        field.setError(field.getResources().getString(error));
        if (Util.isLeanback() && field.getEditText() != null) field.getEditText().requestFocus();
        reveal(field);
    }

    private static void reveal(View view) {
        view.post(() -> revealOnScreen(view));
    }

    private static void revealOnScreen(View view) {
        if (!view.isAttachedToWindow() || !view.isShown()) return;
        Rect bounds = new Rect();
        view.getDrawingRect(bounds);
        view.requestRectangleOnScreen(bounds);
    }
}
