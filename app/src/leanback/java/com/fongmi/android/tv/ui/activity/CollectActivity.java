package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Collect;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.ActivityCollectBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.model.CollectViewModel;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.adapter.CollectAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.PagerTabs;
import com.fongmi.android.tv.ui.fragment.CollectFragment;
import com.google.gson.reflect.TypeToken;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.List;

public class CollectActivity extends BaseActivity {

    private static final String STATE_SITE = "site";
    private static final String STATE_VIDEO = "video";

    private ActivityCollectBinding mBinding;
    private CollectAdapter mAdapter;
    private SearchViewModel mViewModel;
    private PagerTabs mTabs;
    private String mPendingSite;
    private Bundle mPendingFocus;
    private boolean mUserInteracted;

    public static void start(Activity activity, String keyword) {
        Intent intent = new Intent(activity, CollectActivity.class);
        intent.putExtra("keyword", keyword);
        activity.startActivity(intent);
    }

    private String getKeyword() {
        return getIntent().getStringExtra("keyword");
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityCollectBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        cancelRestore();
        setIntent(intent);
        if (!getSupportFragmentManager().isStateSaved()) startSearch();
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            mPendingSite = savedInstanceState.getString(STATE_SITE);
            mPendingFocus = savedInstanceState.getBundle(STATE_VIDEO);
        }
        mBinding.recycler.setAdapter(mAdapter = new CollectAdapter());
        mTabs = new PagerTabs(mBinding.recycler, mBinding.pager);
        mViewModel = new ViewModelProvider(this).get(SearchViewModel.class);
        addPages(mViewModel.getPages().getValue());
        setPages();
        mViewModel.getPages().observe(this, this::addPages);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        int position = mBinding.pager.getCurrentItem();
        if (mPendingSite != null) outState.putString(STATE_SITE, mPendingSite);
        else if (position > 0 && position < mAdapter.getItemCount()) outState.putString(STATE_SITE, mAdapter.get(position).getSite().getKey());
        outState.putBundle(STATE_VIDEO, saveFocus());
        super.onSaveInstanceState(outState);
    }

    @Nullable
    private Bundle saveFocus() {
        if (mPendingFocus != null) return mPendingFocus;
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (!(fragment instanceof CollectFragment page)) continue;
            Bundle focus = page.saveFocus();
            if (focus != null) return focus;
        }
        return null;
    }

    @Nullable
    public Bundle takeFocus(String site) {
        if (mPendingFocus == null || !site.equals(mPendingFocus.getString("tab"))) return null;
        Bundle focus = mPendingFocus;
        mPendingFocus = null;
        return focus;
    }

    public boolean canRestoreFocus() {
        return !mUserInteracted;
    }

    private void cancelRestore() {
        mPendingSite = null;
        mPendingFocus = null;
        mUserInteracted = true;
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        cancelRestore();
    }

    private void setPages() {
        mTabs.setPages(this, position -> CollectFragment.newInstance(getKeyword(), mAdapter.get(position).getSite().getKey()));
    }

    private void saveKeyword() {
        List<String> items = Setting.getKeyword().isEmpty() ? new ArrayList<>() : App.gson().fromJson(Setting.getKeyword(), TypeToken.getParameterized(List.class, String.class).getType());
        items.remove(getKeyword());
        items.add(0, getKeyword());
        if (items.size() > 9) items.remove(9);
        Setting.putKeyword(App.gson().toJson(items));
    }

    private void startSearch() {
        saveKeyword();
        if (mAdapter.getItemCount() > 0) {
            mTabs.reset(getSupportFragmentManager(), CollectFragment.class);
            mAdapter.clear();
            setPages();
        }
        mBinding.result.setText("");
        mViewModel.reset(getKeyword());
        searchWhenSitesReady();
        if (mViewModel.waitingForSites) VodConfig.get().loadInitialConfig();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mViewModel.matches(getKeyword())) searchWhenSitesReady();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!mViewModel.matches(getKeyword())) startSearch();
        restoreSite();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (event.isVod() && mViewModel != null && !isFinishing() && !getSupportFragmentManager().isStateSaved()) searchWhenSitesReady();
    }

    private void searchWhenSitesReady() {
        if (!mViewModel.waitingForSites) return;
        List<Site> sites = VodConfig.get().getSites();
        if (sites.isEmpty()) return;
        mViewModel.search(sites);
    }

    private void addPages(List<Collect> pages) {
        int start = mAdapter.getItemCount();
        int count = pages.size();
        for (int position = start; position < count; position++) mAdapter.add(pages.get(position));
        if (start == count) return;
        if (start == 0) mBinding.result.setText(getString(R.string.collect_result, getKeyword()));
        if (mBinding.pager.getAdapter() == null) return;
        mBinding.pager.getAdapter().notifyDataSetChanged();
        restoreSite();
    }

    private void restoreSite() {
        if (mPendingSite == null) return;
        for (int i = 0; i < mAdapter.getItemCount(); i++) {
            if (!mPendingSite.equals(mAdapter.get(i).getSite().getKey())) continue;
            mPendingSite = null;
            mBinding.pager.setCurrentItem(i, false);
            return;
        }
    }

    @Override
    protected void onBackInvoked() {
        mViewModel.stopSearch();
        super.onBackInvoked();
    }

    @Override
    protected void onDestroy() {
        mTabs.release();
        super.onDestroy();
    }

    public static class SearchViewModel extends CollectViewModel {

        private String keyword;
        private boolean waitingForSites;

        private boolean matches(String keyword) {
            return this.keyword != null && this.keyword.equals(keyword);
        }

        private void reset(String keyword) {
            stopSearch();
            this.keyword = keyword;
            waitingForSites = true;
            clearPages();
        }

        private void search(List<Site> sites) {
            waitingForSites = false;
            search(sites.stream().filter(Site::isSearchable).toList(), keyword);
        }

        @Nullable
        public Collect getPage(String key) {
            for (Collect page : getPages().getValue()) if (page.getSite().getKey().equals(key)) return page;
            return null;
        }

        @Override
        public void stopSearch() {
            waitingForSites = false;
            super.stopSearch();
        }
    }
}
