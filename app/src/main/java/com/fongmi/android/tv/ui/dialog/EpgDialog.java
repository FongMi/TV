package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.databinding.DialogEpgBinding;
import com.fongmi.android.tv.ui.custom.EpgGuideView;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.time.ZoneId;
import java.util.List;
import java.util.function.Consumer;

public class EpgDialog extends BaseSideSheetDialog {

    private static final String TAG = "epg";

    private DialogEpgBinding binding;
    private Consumer<EpgData> onProgram;
    private Runnable onClose;
    private int contentWidth;

    @Nullable
    public static EpgDialog show(FragmentActivity activity, View livePanel, Channel channel, List<EpgData> items, ZoneId zoneId, @Nullable EpgData selected, Consumer<EpgData> onProgram, Runnable onClose) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return null;
        EpgDialog dialog = new EpgDialog();
        dialog.onProgram = onProgram;
        dialog.onClose = onClose;
        dialog.showNow(manager, TAG);
        EpgGuideView guide = dialog.binding.getRoot();
        guide.applyLiveLayout(livePanel);
        guide.open(channel, items, zoneId, selected);
        return dialog;
    }

    @Override
    @NonNull
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        SideSheetDialog dialog = createDialog(this, R.style.ThemeOverlay_EpgSideSheetDialog);
        dialog.setSheetEdge(Gravity.LEFT);
        return dialog;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogEpgBinding.inflate(inflater, container, false);
    }

    @Override
    protected int getWidth(View host) {
        int width = host.getWidth();
        int maxWidth = Math.min(ResUtil.dp2px(host.getContext(), 560), width - Math.min(ResUtil.dp2px(host.getContext(), 32), width / 8));
        return contentWidth > 0 ? Math.min(contentWidth, maxWidth) : maxWidth;
    }

    private void setContentWidth(int width) {
        if (contentWidth == width) return;
        contentWidth = width;
        updateWidth();
    }

    @Override
    protected void initEvent() {
        if (onProgram == null) return;
        EpgGuideView guide = binding.getRoot();
        guide.setOnProgramClickListener(onProgram);
        guide.setOnContentWidthChangedListener(this::setContentWidth);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (onProgram == null) dismissAllowingStateLoss();
    }

    public void setGuide(Channel channel, List<EpgData> items, ZoneId zoneId, @Nullable EpgData selected) {
        if (binding == null) return;
        binding.getRoot().setGuide(channel, items, zoneId, selected);
    }

    public void setSelected(@Nullable EpgData selected) {
        if (binding != null) binding.getRoot().setSelected(selected);
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        if (onClose != null) onClose.run();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
