package com.fongmi.android.tv.ui.dialog;

import static androidx.appcompat.R.attr.colorError;
import static androidx.appcompat.R.attr.colorPrimary;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogModuleBinding;
import com.fongmi.android.tv.databinding.DialogModuleTitleBinding;
import com.fongmi.android.tv.model.ModuleViewModel;
import com.fongmi.android.tv.ui.activity.RestartActivity;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.RuntimeModule;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Arrays;
import java.util.List;

public class ModuleDialog extends BaseAlertDialog {

    private static final List<RuntimeModule> LEGACY_MODULES = List.of(RuntimeModule.BDJ, RuntimeModule.PYTHON, RuntimeModule.NODEJS, RuntimeModule.QUICKJS, RuntimeModule.THUNDER, RuntimeModule.MPV);

    private DialogModuleBinding binding;
    private ModuleViewModel model;
    private RuntimeModule module;

    public static ModuleDialog create(RuntimeModule module) {
        Bundle args = new Bundle();
        args.putString("module", module.name());
        ModuleDialog dialog = new ModuleDialog();
        dialog.setArguments(args);
        return dialog;
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof ModuleDialog) return;
        showNow(manager, null);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        module = getModule();
        if (module == null) {
            setShowsDialog(false);
            dismiss();
        }
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogModuleBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        model = ModuleViewModel.get(requireActivity(), module);
        model.refresh();
        MaterialAlertDialogBuilder builder = builder();
        builder.setCustomTitle(getTitle(builder.getContext())).setView(getBinding().getRoot());
        return Util.isLeanback() ? builder : builder.setPositiveButton(R.string.module_test, null).setNegativeButton(R.string.module_remove, (dialog, which) -> model.remove());
    }

    private View getTitle(Context context) {
        DialogModuleTitleBinding title = DialogModuleTitleBinding.inflate(LayoutInflater.from(context));
        title.icon.setImageResource(model.getIcon());
        title.title.setText(model.getTitle());
        ViewCompat.setAccessibilityHeading(title.title, true);
        return title.getRoot();
    }

    @Override
    protected void initView() {
        binding.description.setText(getDescription(module));
        model.getState().observe(this, this::render);
        model.getHealth().observe(this, health -> render(model.getState().getValue()));
    }

    @Nullable
    private RuntimeModule getModule() {
        Bundle args = requireArguments();
        String name = args.getString("module");
        if (name != null) return Arrays.stream(RuntimeModule.values()).filter(value -> value.name().equals(name)).findFirst().orElse(null);
        int index = args.getInt("index", -1);
        return index >= 0 && index < LEGACY_MODULES.size() ? LEGACY_MODULES.get(index) : null;
    }

    private int getDescription(RuntimeModule module) {
        return switch (module) {
            case MPV -> R.string.module_description_mpv;
            case OCR -> R.string.module_description_ocr;
            case BDJ -> R.string.module_description_bdj;
            case PYTHON -> R.string.module_description_python;
            case NODEJS -> R.string.module_description_nodejs;
            case QUICKJS -> R.string.module_description_quickjs;
            case THUNDER -> R.string.module_description_thunder;
            case SILERO -> R.string.module_description_silero;
            case NEWPIPE -> R.string.module_description_newpipe;
        };
    }

    @Override
    protected void initEvent() {
        if (Util.isLeanback()) {
            getAction().setOnClickListener(this::onAction);
            getRemove().setOnClickListener(this::onRemove);
            getCancel().setOnClickListener(view -> dismiss());
        }
    }

    private void onRemove(View view) {
        model.remove();
        dismiss();
    }

    private View getRemove() {
        if (Util.isLeanback()) return binding.getRoot().findViewById(R.id.remove);
        if (!(getDialog() instanceof AlertDialog dialog) || !dialog.isShowing()) return null;
        return dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
    }

    private View getCancel() {
        return binding.getRoot().findViewById(android.R.id.button2);
    }

    private TextView getAction() {
        if (Util.isLeanback()) return binding.getRoot().findViewById(R.id.test);
        if (!(getDialog() instanceof AlertDialog dialog) || !dialog.isShowing()) return null;
        return dialog.getButton(AlertDialog.BUTTON_POSITIVE);
    }

    private void onAction(View view) {
        ModuleViewModel.State state = model.getState().getValue();
        if (state.canRestart()) RestartActivity.start(requireActivity());
        else if (state.canInstall()) startDownload();
        else model.checkRuntime();
    }

    private void startDownload() {
        model.install();
        dismiss();
    }

    private void render(ModuleViewModel.State state) {
        View focused = Util.isLeanback() ? binding.getRoot().findFocus() : null;
        ModuleViewModel.Status runtime = state.runtime();
        String version = runtime == null ? null : runtime.installedVersion();
        boolean installed = version != null;
        ModuleViewModel.Health health = model.getHealth().getValue();
        renderStatus(state, version);
        renderHealth(health, installed);
        renderError(state.error() == null ? health.error() : state.error());
        renderActions(state, installed, installed && runtime.restartRequired(), focused);
    }

    private void renderStatus(ModuleViewModel.State state, String version) {
        int status = model.getStatusText(state);
        String text = getString(state.phase() == ModuleViewModel.Phase.TESTING ? model.getRuntimeText(state.runtime()) : status);
        binding.statusRow.setVisibility(status == R.string.module_not_installed ? View.GONE : View.VISIBLE);
        binding.status.setText(version == null ? text : getString(R.string.module_status_version, text, version));
        binding.progress.setContentDescription(getString(status));
        binding.progress.setVisibility(state.isBusy() && state.phase() != ModuleViewModel.Phase.INSTALLING ? View.VISIBLE : View.GONE);
    }

    private void renderError(String error) {
        binding.error.setVisibility(error == null ? View.GONE : View.VISIBLE);
        if (error != null) binding.error.setText(getString(R.string.module_failed, error));
    }

    private void renderHealth(ModuleViewModel.Health health, boolean installed) {
        Rect bounds = new Rect();
        String status = binding.status.getText().toString();
        binding.status.getPaint().getTextBounds(status, 0, status.length(), bounds);
        binding.health.setBaseline(Math.round((binding.health.getLayoutParams().height - bounds.top - bounds.bottom) / 2f));
        boolean passed = health.phase() == ModuleViewModel.HealthPhase.PASSED;
        binding.health.setVisibility(installed && (passed || health.phase() == ModuleViewModel.HealthPhase.FAILED) ? View.VISIBLE : View.INVISIBLE);
        binding.health.setImageResource(passed ? R.drawable.ic_action_check : R.drawable.ic_module_info);
        int color = passed ? colorPrimary : colorError;
        binding.health.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(binding.health, color)));
        binding.health.setContentDescription(getString(model.getHealthText(health)));
    }

    private void renderActions(ModuleViewModel.State state, boolean installed, boolean restart, View focused) {
        boolean remove = state.canRemove();
        boolean download = state.canInstall();
        boolean showAction = download || installed;
        View button = getRemove();
        if (button == null) return;
        TextView action = getAction();
        button.setVisibility(remove ? View.VISIBLE : View.GONE);
        action.setVisibility(showAction ? View.VISIBLE : View.GONE);
        action.setText(getActionText(download, installed, restart));
        DialogActions.setActionEnabled(action, download || state.canTest() || state.canRestart());
        if (Util.isLeanback()) {
            boolean hasActions = showAction || remove;
            getCancel().setVisibility(hasActions ? View.VISIBLE : View.GONE);
            ((View) action.getParent()).setVisibility(hasActions ? View.VISIBLE : View.GONE);
            binding.getRoot().setFocusable(!action.isEnabled() && !hasActions);
            if (focused != null && (!focused.isShown() || !focused.isEnabled() || !focused.isFocusable())) focusAction(action);
        }
    }

    private int getActionText(boolean download, boolean installed, boolean restart) {
        if (download) return installed ? R.string.module_update : R.string.module_download;
        return restart ? R.string.module_restart_action : R.string.module_test;
    }

    private void focusAction(View action) {
        if (action.isEnabled()) action.requestFocus();
        else if (getCancel().getVisibility() == View.VISIBLE) getCancel().requestFocus();
        else binding.getRoot().requestFocus();
    }

    @Override
    public void onStart() {
        super.onStart();
        DialogButtonFocus.bind(getDialog());
        if (!Util.isLeanback()) {
            AlertDialog dialog = (AlertDialog) requireDialog();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(this::onAction);
        }
        render(model.getState().getValue());
        if (Util.isLeanback()) focusAction(getAction());
    }

    @Override
    public void onDestroyView() {
        model.getState().removeObservers(this);
        model.getHealth().removeObservers(this);
        binding = null;
        model = null;
        super.onDestroyView();
    }
}
