package com.fongmi.android.tv.ui.dialog;

import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogPassBinding;
import com.fongmi.android.tv.impl.PassListener;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetDialog;

public final class PassDialog extends PlaybackSheetDialog {

    private static final int MAX_WIDTH_DP = 320;

    private DialogPassBinding binding;

    public static PassDialog create() {
        return new PassDialog();
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof PassDialog) return;
        show(manager, null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogPassBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        BottomSheetDialog dialog = (BottomSheetDialog) requireDialog();
        dialog.getBehavior().setMaxWidth(ResUtil.dp2px(requireContext(), MAX_WIDTH_DP));
        Window window = dialog.getWindow();
        int keyboard = Util.isLeanback() ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE;
        if (window != null) window.setSoftInputMode(keyboard | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        binding.pass.requestFocus();
    }

    @Override
    protected void initEvent() {
        binding.button1.setOnClickListener(view -> confirm());
        binding.pass.setOnEditorActionListener(this::onDone);
    }

    private void confirm() {
        String pass = binding.pass.getText().toString().trim();
        if (!pass.isEmpty()) ((PassListener) requireActivity()).setPass(pass);
        dismiss();
    }

    private boolean onDone(TextView view, int actionId, KeyEvent event) {
        if (actionId != EditorInfo.IME_ACTION_DONE) return false;
        confirm();
        return true;
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
