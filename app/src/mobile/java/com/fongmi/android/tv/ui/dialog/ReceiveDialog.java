package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.databinding.DialogReceiveBinding;
import com.fongmi.android.tv.event.CastEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;

public class ReceiveDialog extends PlaybackSheetDialog {

    private static final String TAG = "receive-cast";

    private DialogReceiveBinding binding;
    private CastEvent event;
    private boolean loading;
    private boolean pendingCast;

    public static void show(FragmentActivity activity, CastEvent event) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (activity.isFinishing() || manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        ReceiveDialog dialog = new ReceiveDialog();
        dialog.event = event;
        dialog.showNow(manager, TAG);
    }

    @Override
    protected boolean hasDialogContent() {
        return event != null;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogReceiveBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        History item = event.history();
        binding.name.setText(item.getVodName());
        showLoading();
        binding.from.setText(event.device().getName());
        ImgUtil.load(item.getVodName(), item.getVodPic(), binding.image);
    }

    @Override
    protected void initEvent() {
        binding.frame.setOnClickListener(v -> onReceiveCast());
    }

    private void setLoading(boolean loading) {
        this.loading = loading;
        if (binding != null) showLoading();
    }

    private void showLoading() {
        binding.frame.setEnabled(!loading);
        binding.frame.setContentDescription(loading ? null : getText(R.string.play));
        binding.play.setVisibility(loading ? View.GONE : View.VISIBLE);
        binding.progress.getRoot().setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void onReceiveCast() {
        if (VodConfig.get().getConfig().equals(event.config())) {
            VideoActivity.cast(requireActivity(), event.history());
            dismiss();
        } else {
            setLoading(true);
            VodConfig.load(event.config(), getCallback());
        }
    }

    private void resumeCast() {
        if (!pendingCast || !isResumed() || getParentFragmentManager().isStateSaved() || getDialog() == null || !getDialog().isShowing()) return;
        pendingCast = false;
        onReceiveCast();
    }

    @Override
    public void onResume() {
        super.onResume();
        resumeCast();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void success() {
                pendingCast = true;
                setLoading(false);
                resumeCast();
            }

            @Override
            public void error(String msg) {
                if (binding != null) Notify.show(msg);
                setLoading(false);
            }
        };
    }
}
