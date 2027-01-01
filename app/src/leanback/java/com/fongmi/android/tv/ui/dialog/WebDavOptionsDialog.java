package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.DimenRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.os.BundleCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogServiceBinding;
import com.fongmi.android.tv.databinding.DialogWebdavBinding;
import com.fongmi.android.tv.databinding.DialogWebdavOptionsBinding;
import com.fongmi.android.tv.databinding.ViewBackupProgressBinding;
import com.fongmi.android.tv.databinding.ViewWebdavConfirmationBinding;
import com.fongmi.android.tv.databinding.ViewWebdavOptionsBinding;
import com.fongmi.android.tv.databinding.ViewWebdavSyncActionsBinding;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.Util;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public final class WebDavOptionsDialog extends BaseSideSheetDialog {

    private static final String TAG = "webdav-options";
    private static final String OPTIONS_STATE = "optionsState";
    private static final String SYNC_ACTIONS = "syncActions";
    private static final String CONNECTION = "connection";

    private final OnBackPressedCallback pageBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (form.isConfirming()) finishConfirmation(false);
            else if (isShowingProgress()) progress.back();
            else showOptions();
        }
    };

    private DialogWebdavOptionsBinding binding;
    private DialogServiceBinding optionsPage;
    private WebDavOptionsForm form;
    private BackupProgressPanel progress;
    private WebDavConnectionForm connectionForm;
    private boolean remoteInputEnabled;
    private final ViewTreeObserver.OnGlobalFocusChangeListener inputFocus = (previous, focused) -> {
        if (connectionForm != null) connectionForm.rememberInputFocus(focused);
    };

    public static void show(FragmentManager manager) {
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new WebDavOptionsDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogWebdavOptionsBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        LayoutInflater inflater = LayoutInflater.from(binding.pages.getContext());
        ViewWebdavOptionsBinding options = ViewWebdavOptionsBinding.inflate(inflater);
        optionsPage = ServiceDialogActions.content(inflater, options.getRoot(), R.string.webdav_sync_now, R.string.translation_save);
        showPage(optionsPage.getRoot(), R.dimen.playback_dialog_spacing);
        progress = new BackupProgressPanel(ViewBackupProgressBinding.inflate(inflater, binding.pages, false));
        progress.hideTitle();
        progress.setOnBack(this::showOptions);
        form = new WebDavOptionsForm(this, options, this::openConfirmation, progress, this::openProgress);
        form.bind(optionsPage.button1, optionsPage.button3, binding.header, this::openConnection);
        OneShotPreDrawListener.add(binding.pages, () -> {
            if (!pageBack.isEnabled()) options.items.config.requestFocusFromTouch();
        });
    }

    @Override
    protected void initEvent() {
        Dialog dialog = requireDialog();
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        PlaybackDialog.bindBackCallback(this, pageBack);
        dialog.setOnKeyListener((ignored, key, event) -> connectionForm != null && connectionForm.moveInputFocus(dialog.getCurrentFocus(), key, event));
        optionsPage.button1.setOnClickListener(view -> form.save());
        optionsPage.button2.setOnClickListener(view -> dismiss());
        optionsPage.button3.setOnClickListener(view -> openSyncActions(false));
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (savedInstanceState == null) return;
        SparseArray<Parcelable> state = BundleCompat.getSparseParcelableArray(savedInstanceState, OPTIONS_STATE, Parcelable.class);
        if (state == null) return;
        optionsPage.getRoot().restoreHierarchyState(state);
        if (savedInstanceState.getBoolean(SYNC_ACTIONS)) openSyncActions(false);
        else if (savedInstanceState.getBoolean(CONNECTION)) openConnection();
    }

    @Override
    public void onStart() {
        super.onStart();
        EventBus.getDefault().register(this);
        binding.pages.getViewTreeObserver().addOnGlobalFocusChangeListener(inputFocus);
    }

    private void openSyncActions(boolean focusDelete) {
        if (!optionsPage.button3.isEnabled()) return;
        LayoutInflater inflater = LayoutInflater.from(binding.pages.getContext());
        ViewWebdavSyncActionsBinding actions = ViewWebdavSyncActionsBinding.inflate(inflater, binding.pages, false);
        actions.upload.setOnClickListener(view -> form.sync(true));
        actions.download.setOnClickListener(view -> form.sync(false));
        actions.delete.setOnClickListener(view -> form.confirmDelete());
        openPage(R.string.webdav_sync_now, actions.getRoot(), focusDelete ? actions.delete : actions.upload, R.dimen.dialog_list_spacing);
    }

    private void openProgress() {
        openPage(progress.title(), progress.getView(), progress.focusView(), R.dimen.playback_dialog_spacing);
    }

    private boolean isShowingProgress() {
        return binding.pages.getChildAt(0) == progress.getView();
    }

    private void openConfirmation(WebDavOptionsForm.Confirmation confirmation) {
        LayoutInflater inflater = LayoutInflater.from(binding.pages.getContext());
        ViewWebdavConfirmationBinding page = ViewWebdavConfirmationBinding.inflate(inflater, binding.pages, false);
        confirmation.bind(page, () -> finishConfirmation(true), () -> finishConfirmation(false));
        page.confirmationTitle.setVisibility(View.GONE);
        View root = page.getRoot();
        root.setPaddingRelative(root.getPaddingStart(), 0, root.getPaddingEnd(), root.getPaddingBottom());
        DialogActions.setActionFocusable(page.confirmationScroll, false);
        page.confirmationScroll.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                DialogActions.setActionFocusable(view, view.canScrollVertically(1) || view.canScrollVertically(-1)));
        openPage(confirmation.title(), root, page.button2, R.dimen.playback_dialog_spacing);
    }

    private void finishConfirmation(boolean accepted) {
        var page = form.finishConfirmation(accepted);
        if (page == WebDavOptionsForm.Page.SYNC_ACTIONS) openSyncActions(true);
        else if (page == WebDavOptionsForm.Page.OPTIONS_RESET) showOptions(binding.header.reset);
        else if (page == WebDavOptionsForm.Page.PROGRESS) openProgress();
        else if (page == WebDavOptionsForm.Page.OPTIONS) showOptions(optionsPage.button3);
    }

    private void openConnection() {
        LayoutInflater inflater = LayoutInflater.from(binding.pages.getContext());
        DialogWebdavBinding fields = DialogWebdavBinding.inflate(inflater);
        DialogServiceBinding connection = ServiceDialogActions.content(inflater, fields.getRoot(), R.string.phone_input, R.string.translation_save);
        connectionForm = new WebDavConnectionForm(this, fields, connection.button1, connection.button2, this::showOptions);
        connectionForm.bindRemoteInput(connection.button3);
        connection.button3.setOnClickListener(this::openRemoteInput);
        connection.button1.setOnClickListener(view -> connectionForm.save());
        connection.button2.setOnClickListener(view -> showOptions());
        fields.getRoot().setFocusable(false);
        openPage(R.string.webdav_connection, connection.getRoot(), fields.url, R.dimen.playback_dialog_spacing);
    }

    private void openRemoteInput(View view) {
        WebDavConnectionForm current = connectionForm;
        if (current == null || current.isBusy()) return;
        PermissionUtil.requestLocalNetwork(this, granted -> {
            if (!granted || !isAdded() || connectionForm != current || current.isBusy()) return;
            current.restoreInputFocus();
            if (LocalConnectDialog.showInput(this)) remoteInputEnabled = true;
        });
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() != ServerEvent.Type.SETTING || !remoteInputEnabled || connectionForm == null || getParentFragmentManager().isStateSaved()) return;
        if (connectionForm.onRemoteInput(requireDialog().getCurrentFocus(), event.text())) LocalConnectDialog.dismissInput(this);
    }

    private void openPage(@StringRes int title, View page, View focus, @DimenRes int spacing) {
        showTitle(title, false);
        showPage(page, spacing);
        pageBack.setEnabled(true);
        OneShotPreDrawListener.add(focus, focus::requestFocusFromTouch);
    }

    private void showOptions() {
        showOptions(connectionForm == null ? optionsPage.button3 : binding.header.connection);
    }

    private void showOptions(View focus) {
        if (connectionForm != null) {
            if (connectionForm.isBusy()) return;
            Util.hideKeyboard(binding.pages);
            connectionForm.close();
            connectionForm = null;
            remoteInputEnabled = false;
        }
        pageBack.setEnabled(false);
        showTitle(R.string.setting_webdav, true);
        showPage(optionsPage.getRoot(), R.dimen.playback_dialog_spacing);
        if (!focus.requestFocusFromTouch()) optionsPage.button2.requestFocusFromTouch();
    }

    private void showTitle(@StringRes int title, boolean showActions) {
        binding.header.title.setText(title);
        binding.header.actions.setVisibility(showActions ? View.VISIBLE : View.GONE);
        View root = binding.getRoot();
        int inset = getResources().getDimensionPixelSize(showActions ? R.dimen.dialog_action_header_top_inset : R.dimen.playback_dialog_inset);
        root.setPaddingRelative(root.getPaddingStart(), inset, root.getPaddingEnd(), root.getPaddingBottom());
    }

    private void showPage(View page, @DimenRes int spacing) {
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) binding.pages.getLayoutParams();
        params.topMargin = getResources().getDimensionPixelSize(spacing);
        binding.pages.setLayoutParams(params);
        binding.pages.removeAllViews();
        binding.pages.addView(page, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (!pageBack.isEnabled()) return;
        SparseArray<Parcelable> state = new SparseArray<>();
        optionsPage.getRoot().saveHierarchyState(state);
        outState.putSparseParcelableArray(OPTIONS_STATE, state);
        outState.putBoolean(CONNECTION, connectionForm != null);
        outState.putBoolean(SYNC_ACTIONS, connectionForm == null && !isShowingProgress() && form.shouldRestoreSyncActions());
    }

    @Override
    public void onStop() {
        binding.pages.getViewTreeObserver().removeOnGlobalFocusChangeListener(inputFocus);
        EventBus.getDefault().unregister(this);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        pageBack.setEnabled(false);
        if (connectionForm != null) connectionForm.close();
        if (form != null) form.close();
        connectionForm = null;
        remoteInputEnabled = false;
        form = null;
        progress = null;
        optionsPage = null;
        binding = null;
        super.onDestroyView();
    }
}
