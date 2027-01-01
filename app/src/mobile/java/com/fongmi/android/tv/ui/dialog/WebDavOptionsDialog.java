package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogWebdavMobileBinding;
import com.fongmi.android.tv.databinding.DialogWebdavOptionsBinding;
import com.fongmi.android.tv.databinding.ViewBackupProgressBinding;
import com.fongmi.android.tv.databinding.ViewWebdavConfirmationBinding;
import com.fongmi.android.tv.databinding.ViewWebdavConnectionBinding;
import com.fongmi.android.tv.databinding.ViewWebdavSyncActionsBinding;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.sidesheet.SideSheetDialog;

public final class WebDavOptionsDialog extends SettingsSheet {

    private static final String TAG = "webdav-options";
    private static final String PAGE = "page";
    private static final int CONNECTION = 1;
    private static final int SYNC_ACTIONS = 2;

    private DialogWebdavMobileBinding binding;
    private WebDavOptionsForm form;
    private BackupProgressPanel progress;
    private View secondaryPage;
    private WebDavConnectionForm connectionForm;

    public static void show(FragmentManager manager) {
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new WebDavOptionsDialog().showNow(manager, TAG);
    }

    @Override
    protected boolean canAdaptSheet() {
        return connectionForm == null && form != null && !form.isBusy() && secondaryPage != progress.getView() && super.canAdaptSheet();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogWebdavMobileBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        DialogWebdavOptionsBinding page = binding.optionsPage;
        progress = new BackupProgressPanel(ViewBackupProgressBinding.inflate(getLayoutInflater(), binding.getRoot(), false));
        progress.setOnBack(this::showOptions);
        form = new WebDavOptionsForm(this, page.options, this::openConfirmation, progress, this::openProgress);
        form.bind(page.save, page.syncNow, page.header, this::openConnection);
        page.save.setOnClickListener(view -> form.save());
        page.syncNow.setOnClickListener(view -> openSyncActions());
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (savedInstanceState == null) return;
        if (savedInstanceState.getInt(PAGE) == CONNECTION) openConnection();
        else if (savedInstanceState.getInt(PAGE) == SYNC_ACTIONS) openSyncActions();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (connectionForm != null) outState.putInt(PAGE, CONNECTION);
        else if (secondaryPage != null && secondaryPage != progress.getView() && form.shouldRestoreSyncActions()) outState.putInt(PAGE, SYNC_ACTIONS);
    }

    private void openConnection() {
        ViewWebdavConnectionBinding connection = ViewWebdavConnectionBinding.inflate(getLayoutInflater(), binding.getRoot(), false);
        connectionForm = new WebDavConnectionForm(this, connection.fields, connection.button1, connection.button2, this::showOptions);
        connection.button1.setOnClickListener(view -> connectionForm.save());
        connection.button2.setOnClickListener(view -> showOptions());
        showPage(wrapConnection(connection.getRoot()));
    }

    private View wrapConnection(View content) {
        if (!(requireDialog() instanceof SideSheetDialog)) return content;
        NestedScrollView scroll = new NestedScrollView(content.getContext());
        scroll.setLayoutParams(content.getLayoutParams());
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content);
        return scroll;
    }

    private void openSyncActions() {
        ViewWebdavSyncActionsBinding actions = ViewWebdavSyncActionsBinding.inflate(getLayoutInflater(), binding.getRoot(), false);
        actions.upload.setOnClickListener(view -> form.sync(true));
        actions.download.setOnClickListener(view -> form.sync(false));
        actions.delete.setOnClickListener(view -> form.confirmDelete());
        showPage(actions.getRoot());
    }

    private void openProgress() {
        showPage(progress.getView());
    }

    private void openConfirmation(WebDavOptionsForm.Confirmation confirmation) {
        ViewWebdavConfirmationBinding page = ViewWebdavConfirmationBinding.inflate(getLayoutInflater(), binding.getRoot(), false);
        confirmation.bind(page, () -> finishConfirmation(true), () -> finishConfirmation(false));
        showPage(page.getRoot());
    }

    private void finishConfirmation(boolean accepted) {
        var page = form.finishConfirmation(accepted);
        if (page == WebDavOptionsForm.Page.SYNC_ACTIONS) openSyncActions();
        else if (page == WebDavOptionsForm.Page.PROGRESS) openProgress();
        else if (page != null) showOptions();
    }

    private void showPage(View page) {
        if (secondaryPage != null) binding.getRoot().removeView(secondaryPage);
        binding.optionsPage.getRoot().setVisibility(View.GONE);
        binding.getRoot().addView(secondaryPage = page);
        setBackCallbackEnabled(true);
    }

    private void showOptions() {
        if (connectionForm != null) {
            if (connectionForm.isBusy()) return;
            Util.hideKeyboard(secondaryPage);
            connectionForm.close();
            connectionForm = null;
        }
        binding.getRoot().removeView(secondaryPage);
        secondaryPage = null;
        binding.optionsPage.getRoot().setVisibility(View.VISIBLE);
        setBackCallbackEnabled(false);
        updatePresentation();
    }

    @Override
    protected void onBackInvoked() {
        if (secondaryPage == null) return;
        if (form.isConfirming()) finishConfirmation(false);
        else if (secondaryPage == progress.getView()) progress.back();
        else showOptions();
    }

    @Override
    public void onDestroyView() {
        if (form != null) form.close();
        if (connectionForm != null) connectionForm.close();
        connectionForm = null;
        secondaryPage = null;
        progress = null;
        form = null;
        binding = null;
        super.onDestroyView();
    }
}
