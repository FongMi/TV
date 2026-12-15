package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivitySettingOutputBinding;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ResUtil;

public class SettingOutputActivity extends BaseActivity {

    private ActivitySettingOutputBinding mBinding;
    private String[] renderModes;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SettingOutputActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivitySettingOutputBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        renderModes = ResUtil.getStringArray(R.array.select_render);
        setVisible();
        mBinding.render.requestFocus();
        refresh();
    }

    @Override
    protected void initEvent() {
        mBinding.render.setOnClickListener(this::setRender);
        mBinding.tunnel.setOnClickListener(this::setTunnel);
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

    private void setAAC(View view) {
        OutputSetting.putPreferAAC(!OutputSetting.isPreferAAC());
        mBinding.aacText.setText(Setting.getSwitch(OutputSetting.isPreferAAC()));
    }
}
