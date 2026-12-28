package com.fongmi.android.tv.ui.custom;

import static androidx.appcompat.R.attr.colorError;
import static com.google.android.material.R.attr.colorOnSurfaceVariant;

import android.graphics.Rect;
import android.text.Editable;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.StringRes;

import com.fongmi.android.tv.utils.Util;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;

final class TranslationServiceControls {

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
        message.setTextColor(MaterialColors.getColor(message, error ? colorError : colorOnSurfaceVariant));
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
