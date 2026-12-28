package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.os.Build;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.RequiresApi;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Util;

import java.util.List;

final class DialogButtonFocus implements Window.Callback {

    private final Window window;
    private final Window.Callback callback;

    private DialogButtonFocus(Window window, Window.Callback callback) {
        this.window = window;
        this.callback = callback;
    }

    static void bind(Dialog dialog) {
        if (!Util.isLeanback() || dialog == null) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        Window.Callback callback = window.getCallback();
        if (callback != null && !(callback instanceof DialogButtonFocus)) window.setCallback(new DialogButtonFocus(window, callback));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getKeyCode() != KeyEvent.KEYCODE_DPAD_DOWN || !event.hasNoModifiers()) return callback.dispatchKeyEvent(event);
        View focused = window.getCurrentFocus();
        View positive = findPositiveButton();
        if (focused == null || !canFocus(positive)) return callback.dispatchKeyEvent(event);
        View footer = findFooter(positive);
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(focused);
        if (footer == null || contains(footer, focused) || insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) return callback.dispatchKeyEvent(event);

        boolean handled = callback.dispatchKeyEvent(event);
        View next = window.getCurrentFocus();
        if (next == positive) return true;
        if (!handled && next == focused && focused.isAttachedToWindow()) next = focused.focusSearch(View.FOCUS_DOWN);
        if (contains(footer, next) && canFocus(positive) && positive.requestFocus()) return true;
        return handled;
    }

    private View findPositiveButton() {
        View positive = window.findViewById(android.R.id.button1);
        return positive != null && positive.isShown() ? positive : window.getDecorView().findViewWithTag("dialog_positive");
    }

    private View findFooter(View positive) {
        View actions = window.findViewById(R.id.serviceActions);
        if (actions != null && contains(actions, positive)) return actions;
        return positive.getParent() instanceof View parent ? parent : null;
    }

    private static boolean contains(View root, View child) {
        for (View view = child; view != null; view = view.getParent() instanceof View parent ? parent : null) {
            if (view == root) return true;
        }
        return false;
    }

    private static boolean canFocus(View view) {
        return view != null && view.isShown() && view.isEnabled() && view.isFocusable();
    }

    @Override
    public boolean dispatchKeyShortcutEvent(KeyEvent event) {
        return callback.dispatchKeyShortcutEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return callback.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        return callback.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchTrackballEvent(MotionEvent event) {
        return callback.dispatchTrackballEvent(event);
    }

    @Override
    public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
        return callback.dispatchPopulateAccessibilityEvent(event);
    }

    @Override
    public View onCreatePanelView(int featureId) {
        return callback.onCreatePanelView(featureId);
    }

    @Override
    public boolean onCreatePanelMenu(int featureId, Menu menu) {
        return callback.onCreatePanelMenu(featureId, menu);
    }

    @Override
    public boolean onPreparePanel(int featureId, View view, Menu menu) {
        return callback.onPreparePanel(featureId, view, menu);
    }

    @Override
    public boolean onMenuOpened(int featureId, Menu menu) {
        return callback.onMenuOpened(featureId, menu);
    }

    @Override
    public boolean onMenuItemSelected(int featureId, MenuItem item) {
        return callback.onMenuItemSelected(featureId, item);
    }

    @Override
    public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {
        callback.onWindowAttributesChanged(attrs);
    }

    @Override
    public void onContentChanged() {
        callback.onContentChanged();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        callback.onWindowFocusChanged(hasFocus);
    }

    @Override
    public void onAttachedToWindow() {
        callback.onAttachedToWindow();
    }

    @Override
    public void onDetachedFromWindow() {
        callback.onDetachedFromWindow();
    }

    @Override
    public void onPanelClosed(int featureId, Menu menu) {
        callback.onPanelClosed(featureId, menu);
    }

    @Override
    public boolean onSearchRequested() {
        return callback.onSearchRequested();
    }

    @Override
    public boolean onSearchRequested(SearchEvent event) {
        return callback.onSearchRequested(event);
    }

    @Override
    public ActionMode onWindowStartingActionMode(ActionMode.Callback action) {
        return callback.onWindowStartingActionMode(action);
    }

    @Override
    public ActionMode onWindowStartingActionMode(ActionMode.Callback action, int type) {
        return callback.onWindowStartingActionMode(action, type);
    }

    @Override
    public void onActionModeStarted(ActionMode mode) {
        callback.onActionModeStarted(mode);
    }

    @Override
    public void onActionModeFinished(ActionMode mode) {
        callback.onActionModeFinished(mode);
    }

    @Override
    public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> groups, Menu menu, int deviceId) {
        callback.onProvideKeyboardShortcuts(groups, menu, deviceId);
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Override
    public void onPointerCaptureChanged(boolean hasCapture) {
        callback.onPointerCaptureChanged(hasCapture);
    }
}
