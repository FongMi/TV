package com.fongmi.android.tv.ui.dialog;

import android.text.method.PasswordTransformationMethod;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogWebdavBinding;
import com.fongmi.android.tv.db.WebDav;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.ui.custom.CustomTextListener;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.textfield.TextInputEditText;

import java.util.function.Consumer;

import okhttp3.HttpUrl;

final class WebDavConnectionForm {

    private final DialogFragment host;
    private final DialogWebdavBinding binding;
    private final View save;
    private final View cancel;
    private final Runnable onSaved;
    private View remoteInput;
    private View lastInputFocus;
    private HttpUrl directory;
    private WebDavSetting checkedConnection;
    private boolean busy;
    private boolean closed;

    WebDavConnectionForm(DialogFragment host, DialogWebdavBinding binding, View save, View cancel, Runnable onSaved) {
        this.host = host;
        this.binding = binding;
        this.save = save;
        this.cancel = cancel;
        this.onSaved = onSaved;
        bind();
    }

    private void bind() {
        WebDavSetting setting = WebDavSetting.get();
        directory = WebDav.directory(setting.url());
        binding.url.setText(setting.url());
        binding.username.setText(setting.username());
        binding.password.setText(setting.password());
        setCredentialsVisible(!setting.username().isEmpty() || !setting.password().isEmpty());
        if (WebDavSync.credentialsRequired()) showCredentialsRequired();
        binding.url.addTextChangedListener(new CustomTextListener() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                onDirectoryChanged(s);
            }
        });
        binding.url.setOnEditorActionListener((view, action, event) -> onDirectoryDone(action));
        setBusy(false);
    }

    private void onDirectoryChanged(CharSequence value) {
        HttpUrl next = WebDav.directory(value.toString());
        if (next != null && next.equals(directory)) return;
        directory = next;
        checkedConnection = null;
        binding.urlInput.setError(null);
        binding.status.setVisibility(View.GONE);
        if (!hasCredentials()) return;
        binding.usernameInput.setError(null);
        binding.username.setText("");
        binding.password.setText("");
        binding.password.setTransformationMethod(PasswordTransformationMethod.getInstance());
        binding.passwordInput.refreshEndIconDrawableState();
        setCredentialsVisible(false);
    }

    private void setCredentialsVisible(boolean visible) {
        binding.credentials.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.url.setImeOptions(visible ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
        binding.url.setNextFocusForwardId(visible ? R.id.username : View.NO_ID);
        bindInputFocus();
    }

    private View inputAction() {
        return remoteInput == null ? save : remoteInput;
    }

    private void bindInputFocus() {
        boolean visible = hasCredentials();
        int action = inputAction().getId();
        binding.url.setNextFocusDownId(visible ? R.id.username : action);
        binding.password.setNextFocusDownId(action);
        save.setNextFocusUpId(visible ? R.id.password : R.id.url);
        cancel.setNextFocusUpId(save.getNextFocusUpId());
        if (remoteInput != null) remoteInput.setNextFocusUpId(save.getNextFocusUpId());
    }

    void bindRemoteInput(View button) {
        remoteInput = button;
        bindInputFocus();
        DialogActions.setActionEnabled(remoteInput, !busy);
    }

    private boolean hasCredentials() {
        return binding.credentials.getVisibility() == View.VISIBLE;
    }

    void rememberInputFocus(View focused) {
        if (isInput(focused)) lastInputFocus = focused;
    }

    void restoreInputFocus() {
        View input = lastInputFocus != null && lastInputFocus.isShown() ? lastInputFocus : binding.url;
        input.requestFocusFromTouch();
    }

    private boolean isInput(View view) {
        return view == binding.url || view == binding.username || view == binding.password;
    }

    boolean onRemoteInput(View focused, String text) {
        if (busy || closed || !isInput(focused) || !focused.isShown()) return false;
        TextInputEditText input = (TextInputEditText) focused;
        input.setText(text);
        input.setSelection(input.length());
        if (input == binding.url) onDirectoryDone(EditorInfo.IME_ACTION_DONE);
        return true;
    }

    boolean moveInputFocus(View focused, int key, KeyEvent event) {
        if (focused == null || event.getAction() != KeyEvent.ACTION_DOWN || !event.hasNoModifiers()) return false;
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!vertical && key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(focused);
        if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) return false;
        if (!vertical) return movePasswordFocus(focused, key);
        if (binding.passwordInput.hasFocus()) focused = binding.password;
        if (!isInput(focused)) return false;
        int id = key == KeyEvent.KEYCODE_DPAD_UP ? focused.getNextFocusUpId() : focused.getNextFocusDownId();
        View action = inputAction();
        View target = id == action.getId() ? action : binding.getRoot().findViewById(id);
        return target != null && target.requestFocus();
    }

    private boolean movePasswordFocus(View focused, int key) {
        if (!binding.passwordInput.hasFocus()) return false;
        View icon = binding.passwordInput.findViewById(com.google.android.material.R.id.text_input_end_icon);
        boolean rtl = binding.passwordInput.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean towardIcon = key == (rtl ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        if (towardIcon && focused == binding.password) return icon.requestFocus();
        return !towardIcon && focused == icon && binding.password.requestFocus();
    }

    private WebDavSetting readSetting() {
        String username = binding.username.getText().toString().trim();
        String password = binding.password.getText().toString();
        binding.urlInput.setError(directory == null ? host.getString(R.string.webdav_invalid_url) : null);
        boolean validUser = username.indexOf(':') < 0 && (!username.isEmpty() || password.isEmpty());
        binding.usernameInput.setError(validUser ? null : host.getString(R.string.webdav_invalid_username));
        if (directory == null || !validUser) {
            (directory == null ? binding.url : binding.username).requestFocus();
            return null;
        }
        return WebDavSetting.get().connection(directory.toString(), username, password);
    }

    private boolean onDirectoryDone(int action) {
        if (action != EditorInfo.IME_ACTION_DONE) return false;
        if (busy) return true;
        WebDavSetting setting = readSetting();
        if (setting == null) return true;
        Util.hideKeyboard(binding.url);
        if (!setting.sameConnection(WebDavSetting.get())) checkUpload(setting, this::onComplete);
        return true;
    }

    void save() {
        if (busy) return;
        WebDavSetting setting = readSetting();
        if (setting == null) return;
        checkUpload(setting, result -> onCheckedForSave(setting, result));
    }

    private boolean needsCheck(WebDavSetting setting) {
        if (setting.sameConnection(WebDavSetting.get())) return WebDavSync.credentialsRequired();
        return checkedConnection == null || !setting.sameConnection(checkedConnection);
    }

    private void checkUpload(WebDavSetting setting, Consumer<WebDavSync.Result> callback) {
        if (!needsCheck(setting)) {
            callback.accept(WebDavSync.Result.SUCCESS);
            return;
        }
        showStatus(host.getString(R.string.webdav_check_progress));
        setBusy(true);
        PermissionUtil.requestLocalNetwork(host, granted -> {
            if (closed) return;
            if (granted) WebDavSync.checkUpload(setting, result -> onChecked(setting, result, callback));
            else onComplete(WebDavSync.error(R.string.device_network_denied));
        });
    }

    private void onChecked(WebDavSetting setting, WebDavSync.Result result, Consumer<WebDavSync.Result> callback) {
        if (closed) return;
        checkedConnection = result.error() == null ? setting : null;
        callback.accept(result);
    }

    private void onCheckedForSave(WebDavSetting setting, WebDavSync.Result result) {
        if (result.error() == null) saveConnection(setting);
        else onComplete(result);
    }

    private void saveConnection(WebDavSetting setting) {
        setBusy(false);
        WebDavSync.save(WebDavSetting.get().connection(setting.url(), setting.username(), setting.password()));
        onSaved.run();
    }

    private void onComplete(WebDavSync.Result result) {
        setBusy(false);
        if (result.credentialsRequired()) {
            showCredentialsRequired();
            binding.username.requestFocus();
            return;
        }
        showStatus(result.error());
        if (Util.isLeanback()) save.requestFocus();
    }

    private void showStatus(String message) {
        binding.status.setText(message);
        binding.status.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    private void showCredentialsRequired() {
        setCredentialsVisible(true);
        showStatus(binding.username.length() == 0 ? null : host.getString(R.string.webdav_auth_failed));
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        host.setCancelable(!busy);
        binding.url.setEnabled(!busy);
        binding.username.setEnabled(!busy);
        binding.passwordInput.setEnabled(!busy);
        DialogActions.setActionEnabled(save, !busy);
        DialogActions.setActionEnabled(cancel, !busy);
        if (remoteInput != null) DialogActions.setActionEnabled(remoteInput, !busy);
    }

    boolean isBusy() {
        return busy;
    }

    void close() {
        closed = true;
    }
}
