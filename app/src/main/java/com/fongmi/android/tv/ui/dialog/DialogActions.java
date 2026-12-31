package com.fongmi.android.tv.ui.dialog;

import android.view.View;

import androidx.appcompat.content.res.AppCompatResources;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.button.MaterialButton;

final class DialogActions {

    private DialogActions() {
    }

    static void markDestructive(MaterialButton button) {
        button.setTextColor(AppCompatResources.getColorStateList(button.getContext(), R.color.selector_dialog_error_text));
        button.setStrokeColor(AppCompatResources.getColorStateList(button.getContext(), R.color.selector_dialog_error_stroke));
    }

    static void setActionEnabled(View action, boolean enabled) {
        action.setEnabled(enabled);
        setActionFocusable(action, enabled);
    }

    static void setActionFocusable(View action, boolean focusable) {
        if (!Util.isLeanback()) return;
        action.setFocusableInTouchMode(focusable);
        action.setFocusable(focusable);
    }
}
