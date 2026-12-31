package com.fongmi.android.tv.ui.activity;

import android.app.PendingIntent;
import android.app.SearchManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.MenuItem;
import android.view.View;
import android.widget.RelativeLayout;

import androidx.annotation.NonNull;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.KeepJobService;
import com.fongmi.android.tv.KeepNotification;
import com.fongmi.android.tv.KeepUpdater;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.api.node.NodeRuntime;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.databinding.ActivityHomeBinding;
import com.fongmi.android.tv.db.BackupManager;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.event.CastEvent;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.event.ServerEvent;
import com.fongmi.android.tv.event.StateEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.playback.ExternalPlayback;
import com.fongmi.android.tv.receiver.ShortcutReceiver;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.service.PlaybackServiceConnection;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.ThemeTextView;
import com.fongmi.android.tv.ui.dialog.ReceiveDialog;
import com.fongmi.android.tv.ui.fragment.VodFragment;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.net.OkHttp;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.navigation.NavigationBarView;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.EnumSet;

public class HomeActivity extends BaseActivity implements NavigationBarView.OnItemSelectedListener {

    private static final String STATE_ACTION_HANDLED = "action_handled";
    private static final String STATE_NAVIGATION_VISIBLE = "navigation_visible";
    private static volatile int instanceCount;

    public static boolean isRunning() {
        return instanceCount > 0;
    }

    private final EnumSet<ConfigEvent.Type> pendingConfig = EnumSet.noneOf(ConfigEvent.Type.class);
    private ActivityHomeBinding mBinding;
    private Intent pendingAction;
    private CastState mCastState;
    private boolean actionReady;
    private boolean autoOpenLive;
    private boolean navigationWasVisible;

    @Override
    protected ViewBinding getBinding() {
        mBinding = ActivityHomeBinding.inflate(getLayoutInflater());
        restoreNavigation();
        return mBinding;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        playbackConnection().cancelMediaSearch();
        pendingAction = intent;
        consumeAction();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != ExternalPlayback.REQUEST_CODE) return;
        setResult(resultCode, data);
        finish();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        instanceCount++;
        autoOpenLive = savedInstanceState == null;
        navigationWasVisible = savedInstanceState != null && savedInstanceState.getBoolean(STATE_NAVIGATION_VISIBLE);
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        if (savedInstanceState == null || !savedInstanceState.getBoolean(STATE_ACTION_HANDLED)) pendingAction = getIntent();
        ViewModelProvider provider = new ViewModelProvider(this);
        mCastState = provider.get(CastState.class);
        provider.get(SiteViewModel.class).getAction().observe(this, result -> WebActivity.handleAction(this, result));
        mBinding.navigation.setOnItemSelectedListener(this);
        mBinding.rail.setOnItemSelectedListener(this);
        if (getSupportFragmentManager().getPrimaryNavigationFragment() == null) change(HomePage.VOD);
        mBinding.getRoot().addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> layoutNavigation(right - left, bottom - top));
        Updater.get().start(this, false);
        checkPermission();
    }

    private void checkAction(Intent intent) {
        if (Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_VIEW.equals(intent.getAction())) {
            ExternalPlayback.open(this, intent, this::loadLive);
        } else if (Intent.ACTION_SEARCH.equals(intent.getAction())) {
            String keyword = intent.getStringExtra(SearchManager.QUERY);
            if (!TextUtils.isEmpty(keyword)) SearchActivity.start(this, keyword);
        } else if (MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(intent.getAction())) {
            searchAndPlay(intent.getStringExtra(SearchManager.QUERY));
        } else if (KeepNotification.ACTION.equals(intent.getAction())) {
            KeepNotification.open(this);
        }
    }

    private void searchAndPlay(String query) {
        if (isDestroyed()) return;
        playbackConnection().playFromSearch(query == null ? "" : query.trim());
    }

    private PlaybackServiceConnection playbackConnection() {
        return new ViewModelProvider(this).get(PlaybackServiceConnection.class);
    }

    private void consumeAction() {
        if (!actionReady || pendingAction == null) return;
        Intent intent = pendingAction;
        pendingAction = null;
        checkAction(intent);
    }

    private void onConfigReady() {
        actionReady = true;
        consumeAction();
    }

    private void checkPermission() {
        boolean requestingNetwork = !PermissionUtil.hasLocalNetwork(this);
        PermissionUtil.requestLocalNetwork(this, granted -> onNetworkPermissionResult(granted, requestingNetwork));
    }

    private void onNetworkPermissionResult(boolean allGranted, boolean requestingNetwork) {
        PermissionUtil.requestNotify(this);
        if (allGranted && requestingNetwork) WebDavSync.onForeground();
        initConfig();
    }

    private void initConfig() {
        KeepUpdater.cancelBackground();
        VodConfig vod = VodConfig.get().init();
        LiveConfig live = LiveConfig.get().init();
        String url = LiveConfig.getUrl();
        pendingConfig.add(ConfigEvent.Type.VOD);
        if (!TextUtils.isEmpty(url) && !url.equals(VodConfig.getUrl())) pendingConfig.add(ConfigEvent.Type.LIVE);
        live.load();
        vod.load(getCallback());
        WallConfig.get().init();
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void success() {
                onConfigReady();
            }

            @Override
            public void error(String msg) {
                onConfigReady();
                StateEvent.empty();
                Notify.show(msg);
            }
        };
    }

    private void loadLive(String url) {
        if (isFinishing() || isDestroyed()) return;
        LiveConfig.load(Config.find(url, 1), new Callback() {
            @Override
            public void success() {
                if (getIntent().getBooleanExtra(ExternalPlayback.FORWARD_RESULT, false)) startActivityForResult(new Intent(HomeActivity.this, LiveActivity.class).putExtra("empty", LiveConfig.isEmpty()), ExternalPlayback.REQUEST_CODE);
                else openLive();
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
                if (getIntent().getBooleanExtra(ExternalPlayback.FORWARD_RESULT, false)) finish();
            }
        });
    }

    @Override
    protected void onThemeChanged() {
        updateNavigationColors(mBinding.navigation);
        updateNavigationColors(mBinding.rail);
        for (Fragment fragment : getSupportFragmentManager().getFragments()) if (fragment instanceof VodFragment vod) vod.updateColors();
    }

    private void updateNavigationColors(NavigationBarView navigation) {
        navigation.setItemIconTintList(getColorStateList(R.color.selector_navigation_icon));
        navigation.setItemActiveIndicatorColor(MaterialColors.getColorStateListOrNull(this, com.google.android.material.R.attr.colorSecondaryContainer));
    }

    private void restoreNavigation() {
        if (navigationWasVisible) setNavigation();
        Fragment current = getSupportFragmentManager().getPrimaryNavigationFragment();
        if (current == null || current instanceof VodFragment) return;
        mBinding.navigation.getMenu().findItem(R.id.setting).setChecked(true);
        mBinding.rail.getMenu().findItem(R.id.setting).setChecked(true);
    }

    private void setNavigation() {
        boolean live = LiveConfig.hasUrl();
        setNavigation(mBinding.navigation, live);
        setNavigation(mBinding.rail, live);
    }

    private void setNavigation(NavigationBarView navigation, boolean live) {
        navigation.getMenu().findItem(R.id.vod).setVisible(true);
        navigation.getMenu().findItem(R.id.setting).setVisible(true);
        navigation.getMenu().findItem(R.id.live).setVisible(live);
        if (live) navigation.findViewById(R.id.live).setOnLongClickListener(this::addShortcut);
    }

    private NavigationBarView getNavigation() {
        return isVisible(mBinding.rail) ? mBinding.rail : mBinding.navigation;
    }

    private void layoutNavigation(int width, int height) {
        View root = mBinding.getRoot();
        int availableWidth = width - root.getPaddingLeft() - root.getPaddingRight();
        int availableHeight = height - root.getPaddingTop() - root.getPaddingBottom();
        boolean side = availableWidth >= ResUtil.dp2px(this, 840) && availableHeight >= ResUtil.dp2px(this, 480);
        if (side == isVisible(mBinding.rail)) return;
        int selected = getNavigation().getSelectedItemId();
        mBinding.rail.setVisibility(side ? View.VISIBLE : View.GONE);
        mBinding.navigation.setVisibility(side ? View.GONE : View.VISIBLE);
        if (selected != 0) getNavigation().getMenu().findItem(selected).setChecked(true);
        RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) mBinding.container.getLayoutParams();
        params.addRule(RelativeLayout.END_OF, side ? R.id.rail : 0);
        params.addRule(RelativeLayout.ABOVE, side ? 0 : R.id.navigation);
        mBinding.container.setLayoutParams(params);
    }

    private boolean openLive() {
        LiveActivity.start(this);
        return false;
    }

    private boolean addShortcut(View view) {
        ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(this, getString(R.string.nav_live)).setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher)).setIntent(new Intent(Intent.ACTION_VIEW, null, this, LiveActivity.class)).setShortLabel(getString(R.string.nav_live)).build();
        PendingIntent pendingIntent = PendingIntent.getBroadcast(this, 0, new Intent(this, ShortcutReceiver.class).setAction(ShortcutReceiver.ACTION), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        ShortcutManagerCompat.requestPinShortcut(this, info, pendingIntent.getIntentSender());
        return true;
    }

    public void change(HomePage page) {
        if (page == HomePage.VOD) getNavigation().setSelectedItemId(R.id.vod);
        else if (page == HomePage.SETTING) getNavigation().setSelectedItemId(R.id.setting);
        else page.show(getSupportFragmentManager());
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        pendingConfig.remove(event.type());
        switch (event.type()) {
            case VOD:
                RefreshEvent.home();
                KeepJobService.schedule();
                KeepUpdater.onForeground();
                break;
            case COMMON:
                setNavigation();
                break;
            case BOOT:
                openLiveOnStartup();
                break;
        }
    }

    private void openLiveOnStartup() {
        if (!autoOpenLive || isFinishing()) return;
        if (KeepNotification.ACTION.equals(getIntent().getAction()) && (!actionReady || !pendingConfig.isEmpty())) return;
        autoOpenLive = false;
        LiveActivity.start(this);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() != RefreshEvent.Type.THEME || !applyThemeColor()) return;
        onThemeChanged();
        ThemeTextView.updateColors(mBinding.container);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onCastEvent(CastEvent event) {
        if (App.activity() != this) return;
        mCastState.pending = event;
        showPendingCast();
    }

    private void showPendingCast() {
        if (mCastState.pending == null || App.activity() != this || getSupportFragmentManager().isStateSaved()) return;
        if (!(getSupportFragmentManager().getPrimaryNavigationFragment() instanceof VodFragment)) return;
        CastEvent event = mCastState.pending;
        mCastState.pending = null;
        ReceiveDialog.show(this, event);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        showPendingCast();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() == ServerEvent.Type.PUSH) VideoActivity.push(this, event.text());
        if (event.type() == ServerEvent.Type.SEARCH) SearchActivity.start(this, event.text());
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.setting) return HomePage.SETTING.show(getSupportFragmentManager());
        if (item.getItemId() == R.id.vod) {
            if (!HomePage.VOD.show(getSupportFragmentManager())) return false;
            showPendingCast();
            return true;
        }
        if (item.getItemId() == R.id.live) return openLive();
        return false;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(STATE_ACTION_HANDLED, pendingAction == null);
        outState.putBoolean(STATE_NAVIGATION_VISIBLE, getNavigation().getMenu().findItem(R.id.vod).isVisible());
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onBackInvoked() {
        if (!getNavigation().getMenu().findItem(R.id.vod).isVisible()) {
            setNavigation();
            return;
        }
        Fragment current = getSupportFragmentManager().getPrimaryNavigationFragment();
        if (current == null) return;
        HomePage parent = HomePage.parentOf(current);
        if (parent != null) {
            change(parent);
        } else if (current instanceof VodFragment vod && vod.canBack()) {
            if (PlaybackService.isRunning()) Util.moveToBackground(this);
            else super.onBackInvoked();
        }
    }

    @Override
    protected void onDestroy() {
        if (--instanceCount == 0 && !isChangingConfigurations()) {
            BackupManager.backupAutomatically();
            releaseResources();
        }
        super.onDestroy();
    }

    public static void releaseResources() {
        if (isRunning() || PlaybackService.isRunning()) return;
        LiveConfig.get().clear();
        VodConfig.get().destroy();
        OkHttp.get().clear();
        Source.get().exit();
        Server.get().stop();
        NodeRuntime.get().releaseIfUnused();
    }

    public static class CastState extends ViewModel {

        private CastEvent pending;
    }
}
