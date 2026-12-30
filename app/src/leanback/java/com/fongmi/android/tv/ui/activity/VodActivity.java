package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Cache;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.databinding.ActivityVodBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.adapter.TypeAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.PagerTabs;
import com.fongmi.android.tv.ui.fragment.FolderFragment;
import com.fongmi.android.tv.utils.KeyUtil;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class VodActivity extends BaseActivity implements TypeAdapter.OnClickListener {

    private ActivityVodBinding mBinding;
    private TypeAdapter mAdapter;
    private SiteViewModel mViewModel;
    private PageState mPageState;
    private PagerTabs mTabs;
    private boolean mUserInteracted;

    public static void start(Activity activity, Result result) {
        start(activity, VodConfig.get().getHome().getKey(), result, true);
    }

    public static void start(Activity activity, String key, Result result) {
        start(activity, key, result, false);
    }

    private static void start(Activity activity, String key, Result result, boolean home) {
        if (result == null || result.getTypes().isEmpty()) return;
        Intent intent = new Intent(activity, VodActivity.class);
        intent.putExtra("key", key);
        intent.putExtra("result", result);
        intent.putExtra("home", home);
        activity.startActivity(intent);
    }

    private String getKey() {
        return getIntent().getStringExtra("key");
    }

    private Result getResult() {
        return getIntent().getParcelableExtra("result");
    }

    @Nullable
    private Class getType() {
        int position = mBinding.pager.getCurrentItem();
        return position < mAdapter.getItemCount() ? mAdapter.get(position) : null;
    }

    @Nullable
    private FolderFragment getFragment() {
        Class type = getType();
        if (type == null) return null;
        for (Fragment fragment : getSupportFragmentManager().getFragments()) if (fragment instanceof FolderFragment folder && type.equals(folder.getType())) return folder;
        return null;
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityVodBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mPageState = new ViewModelProvider(this).get(PageState.class);
        mBinding.recycler.setAdapter(mAdapter = new TypeAdapter(this));
        mTabs = new PagerTabs(mBinding.recycler, mBinding.pager);
        setPages();
        setViewModel(savedInstanceState);
    }

    private void setPages() {
        mAdapter.addAll(getResult().getTypes());
        mTabs.setPages(this, position -> FolderFragment.newInstance(getKey(), mAdapter.get(position)));
    }

    private void setViewModel(Bundle savedInstanceState) {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getAction().observe(this, result -> WebActivity.handleAction(this, result));
        mViewModel.getResult().observe(this, this::restoreFilters);
        if (!mPageState.waitingForSite()) return;
        if (savedInstanceState == null) mPageState.siteReady.setValue(true);
        else if (!VodConfig.get().getSites().isEmpty() || VodConfig.get().getConfig().isEmpty()) restoreSite();
        else VodConfig.get().loadInitialConfig();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (event.isVod() && mPageState.waitingForSite()) restoreSite();
    }

    private void restoreSite() {
        VodConfig config = VodConfig.get();
        if (getIntent().getBooleanExtra("home", false) && getKey().equals(config.getHome().getKey())) {
            mPageState.loadingFilters = true;
            mViewModel.homeContent();
        } else {
            mPageState.siteReady.setValue(!config.getSite(getKey()).isEmpty());
        }
    }

    private void restoreFilters(Result result) {
        if (!mPageState.loadingFilters) return;
        mPageState.loadingFilters = false;
        Cache.clear().put(result);
        mViewModel.clearResult();
        mAdapter.notifyItemRangeChanged(0, mAdapter.getItemCount());
        mPageState.siteReady.setValue(true);
    }

    private void applyHomeContent(Result result) {
        mPageState.pending = null;
        mPageState.loadingFilters = false;
        mTabs.reset(getSupportFragmentManager(), FolderFragment.class);
        mPageState.pages.clear();
        getIntent().putExtra("result", result);
        Cache.clear().put(result);
        if (!Boolean.TRUE.equals(mPageState.siteReady.getValue())) mPageState.siteReady.setValue(true);
        setPages();
    }

    private boolean isFilterVisible() {
        Class type = getType();
        return type != null && type.getFilter();
    }

    private void updateFilter(Class item) {
        int position = mAdapter.indexOf(item);
        if (!hasCategory(item, position)) return;
        mBinding.pager.setCurrentItem(position, false);
        FolderFragment fragment = getFragment();
        boolean hasFilters = fragment == null ? !Cache.get(item).isEmpty() : fragment.hasFilters();
        if (!hasFilters && !item.getFilter()) return;
        item.setFilter(!item.getFilter());
        if (fragment != null) fragment.toggleFilter(item.getFilter());
        mAdapter.notifyItemRangeChanged(position, 1);
    }

    private boolean hasCategory(Class item, int position) {
        return position >= 0 && mAdapter.get(position) == item;
    }

    public void closeFilter() {
        if (isFilterVisible()) updateFilter(getType());
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (event.getType() == RefreshEvent.Type.CATEGORY) refreshPage();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onHomeContentLoaded(RefreshEvent.HomeContentLoaded event) {
        if (!getIntent().getBooleanExtra("home", false) || !event.siteKey().equals(getKey())) return;
        if (getSupportFragmentManager().isStateSaved()) mPageState.pending = event.result();
        else applyHomeContent(event.result());
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (mPageState == null || mPageState.pending == null) return;
        applyHomeContent(mPageState.pending);
    }

    @Override
    protected void onDestroy() {
        if (mTabs != null) mTabs.release();
        super.onDestroy();
    }

    @Override
    public void onItemClick(Class item) {
        updateFilter(item);
    }

    @Override
    public void onRefresh(Class item) {
        int position = mAdapter.indexOf(item);
        if (!hasCategory(item, position)) return;
        mBinding.pager.setCurrentItem(position, false);
        refreshPage();
    }

    private void refreshPage() {
        FolderFragment fragment = getFragment();
        if (fragment != null) fragment.onRefresh();
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        mUserInteracted = true;
    }

    public boolean canRestoreFocus() {
        return !mUserInteracted;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (KeyUtil.isMenuKey(event)) {
            if (mBinding.recycler.hasFocus()) mTabs.selectPage();
            Class type = getType();
            if (type != null) updateFilter(type);
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onBackInvoked() {
        if (isFilterVisible()) {
            closeFilter();
            return;
        }
        FolderFragment fragment = getFragment();
        if (fragment != null && fragment.moveToTop()) return;
        if (fragment != null && fragment.canBack()) fragment.goBack();
        else super.onBackInvoked();
    }

    public static class PageState extends ViewModel {

        private final Map<String, List<Result>> pages = new HashMap<>();
        private final MutableLiveData<Boolean> siteReady = new MutableLiveData<>();
        private boolean loadingFilters;
        private Result pending;

        private boolean waitingForSite() {
            return siteReady.getValue() == null && !loadingFilters;
        }

        public LiveData<Boolean> getSiteReady() {
            return siteReady;
        }

        public void save(String key, List<Result> items) {
            pages.put(key, items);
        }

        @Nullable
        public List<Result> take(String key) {
            return pages.remove(key);
        }
    }
}
