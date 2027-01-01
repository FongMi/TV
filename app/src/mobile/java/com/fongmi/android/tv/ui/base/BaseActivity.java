package com.fongmi.android.tv.ui.base;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.custom.CustomWallView;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public abstract class BaseActivity extends AppCompatActivity {

    private Resources.Theme dayTheme;
    private Resources.Theme nightTheme;
    private int themeColor;
    private int nightMode;

    protected abstract ViewBinding getBinding();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        enableEdgeToEdge();
        nightMode = ResUtil.getNightMode(this);
        applyThemeColor();
        super.onCreate(savedInstanceState);
        setContentView(getBinding().getRoot());
        EventBus.getDefault().register(this);
        initView(savedInstanceState);
        setBackCallback();
        initEvent();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        int mode = ResUtil.getNightMode(this);
        if (nightMode == mode) return;
        nightMode = mode;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) getTheme().applyStyle(R.style.Theme_App, true);
        else if (themeColor != 0) applyDynamicColor();
        else getTheme().rebase();
        onThemeChanged();
    }

    protected final boolean applyThemeColor() {
        int color = Setting.getDynamicColor();
        if (color == themeColor || !DynamicColors.isDynamicColorAvailable()) return false;
        themeColor = color;
        dayTheme = null;
        nightTheme = null;
        if (color == 0) setTheme(null);
        else applyDynamicColor();
        return true;
    }

    public static Context createThemeContext(Context base, int color) {
        Context context = new ContextThemeWrapper(base, R.style.Theme_App);
        if (color == 0) return context;
        DynamicColorsOptions options = new DynamicColorsOptions.Builder().setContentBasedSource(color).build();
        return DynamicColors.wrapContextIfAvailable(context, options);
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private void applyDynamicColor() {
        Resources.Theme theme = getDynamicTheme();
        if (theme == null) {
            theme = createThemeContext(getBaseContext(), themeColor).getTheme();
            if (nightMode == Configuration.UI_MODE_NIGHT_YES) nightTheme = theme;
            else dayTheme = theme;
        }
        theme.rebase();
        setTheme(theme);
    }

    private Resources.Theme getDynamicTheme() {
        return nightMode == Configuration.UI_MODE_NIGHT_YES ? nightTheme : dayTheme;
    }

    protected void onThemeChanged() {
    }

    @Override
    public Resources getResources() {
        Resources.Theme theme = getDynamicTheme();
        return theme == null ? super.getResources() : theme.getResources();
    }

    @Override
    public AssetManager getAssets() {
        return getResources().getAssets();
    }

    @Override
    public void setContentView(View view) {
        super.setContentView(view);
        if (!customWall()) return;
        ((ViewGroup) findViewById(android.R.id.content)).addView(new CustomWallView(this, null), 0, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    protected FragmentActivity getActivity() {
        return this;
    }

    protected boolean customWall() {
        return true;
    }

    protected void initView(Bundle savedInstanceState) {
    }

    protected void initEvent() {
    }

    protected boolean isVisible(View view) {
        return view.getVisibility() == View.VISIBLE;
    }

    protected boolean isGone(View view) {
        return view.getVisibility() == View.GONE;
    }

    protected void setPadding(ViewGroup layout) {
        setPadding(layout, false);
    }

    protected void setPadding(ViewGroup layout, boolean leftOnly) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        DisplayCutout cutout = ResUtil.getDisplay(this).getCutout();
        if (cutout == null) return;
        int top = cutout.getSafeInsetTop();
        int left = cutout.getSafeInsetLeft();
        int right = cutout.getSafeInsetRight();
        int bottom = cutout.getSafeInsetBottom();
        int padding = left | right | top | bottom;
        layout.setPadding(padding, 0, leftOnly ? 0 : padding, 0);
    }

    protected void noPadding(ViewGroup layout) {
        layout.setPadding(0, 0, 0, 0);
    }

    private void setBackCallback() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBackInvoked();
            }
        });
    }

    private void enableEdgeToEdge() {
        EdgeToEdge.enable(this, SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSubscribe(Object o) {
    }

    protected void onBackInvoked() {
        finish();
    }

    @Override
    protected void onDestroy() {
        EventBus.getDefault().unregister(this);
        super.onDestroy();
    }
}
