package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.os.BundleCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogServiceBinding;
import com.fongmi.android.tv.databinding.DialogWebdavBinding;
import com.fongmi.android.tv.databinding.ViewWebdavOptionsBinding;
import com.fongmi.android.tv.databinding.ViewWebdavOptionsTitleBinding;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public final class WebDavOptionsDialog extends BaseAlertDialog {

    private static final String TAG = "webdav-options";
    private static final String OPTIONS_STATE = "optionsState";

    private final OnBackPressedCallback connectionBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            showOptions();
        }
    };

    private FrameLayout pages;
    private ViewWebdavOptionsBinding binding;
    private ViewWebdavOptionsTitleBinding header;
    private DialogServiceBinding optionsPage;
    private SparseArray<Parcelable> optionsState;
    private WebDavOptionsForm form;
    private WebDavConnectionForm connectionForm;
    private boolean remoteInputEnabled;
    private final ViewTreeObserver.OnGlobalFocusChangeListener inputFocus = (previous, focused) -> {
        if (connectionForm != null) connectionForm.rememberInputFocus(focused);
    };

    public static void show(FragmentManager manager) {
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new WebDavOptionsDialog().showNow(manager, TAG);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) optionsState = BundleCompat.getSparseParcelableArray(savedInstanceState, OPTIONS_STATE, Parcelable.class);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding;
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        MaterialAlertDialogBuilder builder = builder();
        LayoutInflater inflater = LayoutInflater.from(builder.getContext());
        header = ViewWebdavOptionsTitleBinding.inflate(inflater);
        binding = ViewWebdavOptionsBinding.inflate(inflater);
        optionsPage = ServiceDialogActions.content(inflater, binding.getRoot(), R.string.webdav_sync_now, R.string.translation_save);
        pages = new FrameLayout(builder.getContext());
        showPage(optionsPage.getRoot());
        return builder.setCustomTitle(header.getRoot()).setView(pages);
    }

    @Override
    public void onStart() {
        super.onStart();
        setWidth(0.55f);
        EventBus.getDefault().register(this);
        pages.getViewTreeObserver().addOnGlobalFocusChangeListener(inputFocus);
        if (form != null) return;
        AlertDialog dialog = (AlertDialog) requireDialog();
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getOnBackPressedDispatcher().addCallback(this, connectionBack);
        dialog.setOnKeyListener((ignored, key, event) -> connectionForm != null && connectionForm.moveInputFocus(dialog.getCurrentFocus(), key, event));
        form = new WebDavOptionsForm(this, binding);
        form.bind(optionsPage.button1, optionsPage.button3, header.connection, this::openConnection);
        ServiceDialogActions.bind(dialog, view -> form.save());
        optionsPage.button3.setOnClickListener(view -> form.chooseSync());
        if (optionsState == null) OneShotPreDrawListener.add(binding.items.config, binding.items.config::requestFocusFromTouch);
        else restoreConnection();
    }

    private void restoreConnection() {
        optionsPage.getRoot().restoreHierarchyState(optionsState);
        optionsState = null;
        openConnection();
    }

    private void openConnection() {
        LayoutInflater inflater = LayoutInflater.from(pages.getContext());
        DialogWebdavBinding fields = DialogWebdavBinding.inflate(inflater);
        DialogServiceBinding connection = ServiceDialogActions.content(inflater, fields.getRoot(), R.string.phone_input, R.string.translation_save);
        connectionForm = new WebDavConnectionForm(this, fields, connection.button1, connection.button2, this::showOptions);
        connectionForm.bindRemoteInput(connection.button3);
        connection.button3.setOnClickListener(this::openRemoteInput);
        connection.button1.setOnClickListener(view -> connectionForm.save());
        connection.button2.setOnClickListener(view -> showOptions());
        fields.getRoot().setFocusable(false);
        header.title.setText(R.string.webdav_connection);
        header.connection.setVisibility(View.INVISIBLE);
        Window window = requireDialog().getWindow();
        if (window != null) window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        showPage(connection.getRoot());
        connectionBack.setEnabled(true);
        OneShotPreDrawListener.add(fields.url, fields.url::requestFocusFromTouch);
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

    private void showOptions() {
        if (connectionForm == null || connectionForm.isBusy()) return;
        Util.hideKeyboard(pages);
        connectionForm.close();
        connectionForm = null;
        remoteInputEnabled = false;
        connectionBack.setEnabled(false);
        header.title.setText(R.string.webdav_options);
        header.connection.setVisibility(View.VISIBLE);
        showPage(optionsPage.getRoot());
        Window window = requireDialog().getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        header.connection.requestFocusFromTouch();
    }

    private void showPage(View page) {
        pages.removeAllViews();
        pages.addView(page, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (connectionForm == null) return;
        SparseArray<Parcelable> state = new SparseArray<>();
        optionsPage.getRoot().saveHierarchyState(state);
        outState.putSparseParcelableArray(OPTIONS_STATE, state);
    }

    @Override
    public void onStop() {
        pages.getViewTreeObserver().removeOnGlobalFocusChangeListener(inputFocus);
        EventBus.getDefault().unregister(this);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        connectionBack.remove();
        connectionBack.setEnabled(false);
        if (connectionForm != null) connectionForm.close();
        if (form != null) form.close();
        connectionForm = null;
        remoteInputEnabled = false;
        form = null;
        optionsPage = null;
        pages = null;
        binding = null;
        header = null;
        super.onDestroyView();
    }
}
