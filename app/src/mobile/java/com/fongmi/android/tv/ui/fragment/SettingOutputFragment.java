package com.fongmi.android.tv.ui.fragment;

import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.FragmentSettingOutputBinding;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class SettingOutputFragment extends BaseFragment {

    private FragmentSettingOutputBinding mBinding;
    private String[] renderModes;

    public static SettingOutputFragment newInstance() {
        return new SettingOutputFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentSettingOutputBinding.inflate(inflater, container, false);
    }

    @Override
    public void onResume() {
        super.onResume();
        renderModes = ResUtil.getStringArray(R.array.select_render);
        setVisible();
        refresh();
    }

    @Override
    protected void initEvent() {
        mBinding.render.setOnClickListener(this::setRender);
        mBinding.dolbyVisionOutput.setOnClickListener(this::showDolbyVisionOutput);
        mBinding.tunnel.setOnClickListener(this::setTunnel);
        mBinding.motion.setOnClickListener(this::showMotion);
        mBinding.aac.setOnClickListener(this::setAAC);
    }

    private void setVisible() {
        boolean exo = PlayerSetting.isExo();
        mBinding.tunnel.setVisibility(exo ? View.VISIBLE : View.GONE);
    }

    private void refresh() {
        updateRenderAndTunnel();
        mBinding.audioPassThroughText.setText(Setting.getSwitch(OutputSetting.isAudioPassThrough()));
        mBinding.mpvGpuNextText.setText(Setting.getSwitch(OutputSetting.isMpvGpuNext()));
        mBinding.mpvVulkanText.setText(Setting.getSwitch(OutputSetting.isMpvVulkan()));
        mBinding.aacText.setText(Setting.getSwitch(OutputSetting.isPreferAAC()));
    }

    private void setRender(View view) {
        OutputSetting.putRender((OutputSetting.getRender() + 1) % renderModes.length);
        updateRenderAndTunnel();
    }

    private void setTunnel(View view) {
        if (PlayerSetting.isMpv()) return;
        OutputSetting.putTunnel(!OutputSetting.isTunnel());
        updateRenderAndTunnel();
    }

    private void updateRenderAndTunnel() {
        mBinding.renderText.setText(renderModes[OutputSetting.getRender()]);
        mBinding.tunnelText.setText(Setting.getSwitch(OutputSetting.isTunnel()));
    }

    private void showDolbyVisionOutput(View view) {
        String[] items = ResUtil.getStringArray(R.array.select_dolby_vision_output);
    }

    private void onDolbyVisionOutput(DialogInterface dialog, int which) {
        dialog.dismiss();
    }

    private void showMotion(View view) {
        String[] items = ResUtil.getStringArray(R.array.select_motion);
        new MaterialAlertDialogBuilder(requireActivity()).setTitle(R.string.player_motion).setNegativeButton(R.string.dialog_negative, null).setSingleChoiceItems(items, OutputSetting.getMotion(), this::onMotion).show();
    }

    private void onMotion(DialogInterface dialog, int which) {
        OutputSetting.putMotion(which);
        setVisible();
        Notify.show(R.string.player_motion_restart);
        dialog.dismiss();
    }

    private void setAAC(View view) {
        OutputSetting.putPreferAAC(!OutputSetting.isPreferAAC());
        mBinding.aacText.setText(Setting.getSwitch(OutputSetting.isPreferAAC()));
    }

    @Override
    public void onDestroyView() {
        mBinding = null;
        super.onDestroyView();
    }
}
