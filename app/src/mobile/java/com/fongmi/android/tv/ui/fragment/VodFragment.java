package com.fongmi.android.tv.ui.fragment;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Value;
import com.fongmi.android.tv.databinding.FragmentVodBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.event.StateEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.impl.FilterListener;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.HistoryActivity;
import com.fongmi.android.tv.ui.activity.KeepActivity;
import com.fongmi.android.tv.ui.activity.SearchActivity;
import com.fongmi.android.tv.ui.adapter.TypeAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.dialog.FilterDialog;
import com.fongmi.android.tv.ui.dialog.HistoryDialog;
import com.fongmi.android.tv.ui.dialog.LinkDialog;
import com.fongmi.android.tv.ui.dialog.SiteDialog;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class VodFragment extends BaseFragment implements ConfigListener, SiteListener, FilterListener, TypeAdapter.OnClickListener {

    private static final String SOURCE = "categorySource";
    private static final String PAGES = "categoryPages";
    private static final String SELECTED = "selectedCategory";

    private final AppBarLayout.OnOffsetChangedListener mAppBarOffset = this::onAppBarOffsetChanged;

    private final ViewPager2.OnPageChangeCallback mPageCallback = new ViewPager2.OnPageChangeCallback() {
        @Override
        public void onPageSelected(int position) {
            selectCategory(position);
        }
    };

    private FragmentVodBinding mBinding;
    private SiteViewModel mViewModel;
    private PageState mPageState;
    private TypeAdapter mAdapter;
    private Result mResult;
    private String mPageSource;
    private ArrayList<String> mPageKeys;
    private String mSelectedType;

    public static VodFragment newInstance() {
        return new VodFragment();
    }

    @Nullable
    private FolderFragment getFragment() {
        if (mBinding == null || mSelectedType == null) return null;
        for (Fragment fragment : getChildFragmentManager().getFragments()) if (fragment instanceof FolderFragment folder && mSelectedType.equals(folder.getType().getTypeId())) return folder;
        return null;
    }

    private Site getHome() {
        return VodConfig.get().getHome();
    }

    private Config getConfig() {
        return VodConfig.get().getConfig();
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPageState = new ViewModelProvider(this).get(PageState.class);
        if (savedInstanceState == null) return;
        mPageSource = savedInstanceState.getString(SOURCE);
        mPageKeys = savedInstanceState.getStringArrayList(PAGES);
        mSelectedType = savedInstanceState.getString(SELECTED);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(SOURCE, mPageSource);
        outState.putStringArrayList(PAGES, mPageKeys);
        outState.putString(SELECTED, mSelectedType);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentVodBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        EventBus.getDefault().register(this);
        mBinding.title.setSelected(true);
        setRecyclerView();
        setViewModel();
        showProgress();
        setTitle();
        setLogo();
    }

    @Override
    protected void initEvent() {
        mBinding.top.setOnClickListener(this::onTop);
        mBinding.logo.setOnClickListener(this::onLogo);
        mBinding.link.setOnClickListener(this::onLink);
        mBinding.title.setOnClickListener(this::onSite);
        mBinding.filter.setOnClickListener(this::onFilter);
        mBinding.filter.setOnLongClickListener(this::onLink);
        mBinding.toolbar.setOnMenuItemClickListener(this::onMenuItemClick);
        mBinding.appBar.addOnOffsetChangedListener(mAppBarOffset);
        mBinding.pager.registerOnPageChangeCallback(mPageCallback);
    }

    private void onAppBarOffsetChanged(AppBarLayout appBar, int verticalOffset) {
        float factor = Math.abs(verticalOffset * 1f / appBar.getTotalScrollRange());
        int padding = (int) (ResUtil.dp2px(12) * factor);
        if (mBinding.type.getPaddingTop() == padding) return;
        mBinding.type.setPadding(mBinding.type.getPaddingStart(), padding, mBinding.type.getPaddingEnd(), mBinding.type.getPaddingBottom());
    }

    private void setRecyclerView() {
        mBinding.type.setItemAnimator(null);
        mBinding.type.setAdapter(mAdapter = new TypeAdapter(this));
        setPager();
    }

    private void setPager() {
        mBinding.pager.setAdapter(new PageAdapter());
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(getViewLifecycleOwner(), this::setAdapter);
    }

    private void setAdapter(Result result) {
        if (result.hasHomeContent() || mResult == null || !getPageSource().equals(mPageSource)) setCategories(result);
        hideProgress();
        showContent();
    }

    private void selectCategory(int position) {
        if (position >= 0 && position < mAdapter.getItemCount()) {
            mSelectedType = mAdapter.get(position).getTypeId();
            if (mBinding.type.hasPendingAdapterUpdates()) mBinding.type.scrollToPosition(position);
            else mBinding.type.smoothScrollToPosition(position);
            mAdapter.setSelected(position);
        }
        setFabVisible(position);
    }

    public void updateColors() {
        if (mBinding == null) return;
        updateFabColors(mBinding.filter);
        updateFabColors(mBinding.link);
        updateFabColors(mBinding.top);
    }

    private void updateFabColors(FloatingActionButton button) {
        button.setBackgroundTintList(MaterialColors.getColorStateListOrNull(requireContext(), com.google.android.material.R.attr.colorSecondaryContainer));
        button.setImageTintList(MaterialColors.getColorStateListOrNull(requireContext(), com.google.android.material.R.attr.colorOnSecondaryContainer));
    }

    private void setFabVisible(int position) {
        if (position < 0 || position >= mAdapter.getItemCount()) {
            mBinding.top.setVisibility(View.INVISIBLE);
            mBinding.link.setVisibility(View.VISIBLE);
            mBinding.filter.setVisibility(View.GONE);
        } else if (!mAdapter.get(position).getFilters().isEmpty()) {
            mBinding.top.setVisibility(View.INVISIBLE);
            mBinding.link.setVisibility(View.GONE);
            mBinding.filter.show();
        } else {
            mBinding.top.setVisibility(View.INVISIBLE);
            mBinding.filter.setVisibility(View.GONE);
            mBinding.link.show();
        }
    }

    private void setTitle() {
        List<String> items = Arrays.asList(getHome().getName(), getConfig().getName(), getString(R.string.app_name));
        Optional<String> optional = items.stream().filter(s -> !TextUtils.isEmpty(s)).findFirst();
        optional.ifPresent(s -> mBinding.title.setText(s));
    }

    private void onTop(View view) {
        Optional.ofNullable(getFragment()).ifPresent(FolderFragment::scrollToTop);
        mBinding.top.setVisibility(View.INVISIBLE);
        if (mBinding.filter.getVisibility() == View.INVISIBLE) mBinding.filter.show();
        else if (mBinding.link.getVisibility() == View.INVISIBLE) mBinding.link.show();
    }

    private boolean onLink(View view) {
        LinkDialog.show(this);
        return true;
    }

    private void onLogo(View view) {
        HistoryDialog.create().vod().readOnly().show(this);
    }

    private void onSite(View view) {
        SiteDialog.create().change().show(this);
    }

    private void onFilter(View view) {
        FolderFragment fragment = getFragment();
        if (fragment == null) return;
        var filters = fragment.getFilters();
        if (!filters.isEmpty()) FilterDialog.create().filter(filters).show(this);
    }

    private boolean onMenuItemClick(MenuItem item) {
        if (item.getItemId() == R.id.keep) KeepActivity.start(requireActivity());
        else if (item.getItemId() == R.id.search) SearchActivity.start(requireActivity());
        else if (item.getItemId() == R.id.history) HistoryActivity.start(requireActivity());
        return true;
    }

    private void showProgress() {
        mBinding.progress.getRoot().setVisibility(View.VISIBLE);
    }

    private void hideProgress() {
        mBinding.progress.getRoot().setVisibility(View.GONE);
    }

    private void hideContent() {
        mBinding.type.setVisibility(View.GONE);
        mBinding.pager.setVisibility(View.INVISIBLE);
    }

    private void showContent() {
        mBinding.type.setVisibility(mAdapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
        mBinding.pager.setVisibility(View.VISIBLE);
    }

    private void homeContent() {
        if (!getPageSource().equals(mPageSource)) {
            showProgress();
            hideContent();
            if (!getChildFragmentManager().isStateSaved()) setCategories(Result.empty());
        }
        mViewModel.homeContent();
    }

    private String getPageSource() {
        return getConfig().getUrl() + "\n" + getHome().getKey();
    }

    private void setCategories(Result result) {
        String source = getPageSource();
        String selected = source.equals(mPageSource) ? mSelectedType : null;
        ArrayList<String> pages = getPageKeys(result);
        boolean reusePages = source.equals(mPageSource) && pages.equals(mPageKeys);
        if (!reusePages && mBinding.pager.getAdapter() != null) clearPages();
        mPageSource = source;
        mPageKeys = pages;
        mAdapter.setItems(mResult = result);
        if (pages.isEmpty()) {
            mSelectedType = null;
            setFabVisible(-1);
            return;
        }
        if (reusePages) {
            updatePages();
            mBinding.pager.getAdapter().notifyDataSetChanged();
        } else {
            setPager();
        }
        int position = Math.max(0, mAdapter.getPosition(selected));
        mBinding.pager.setCurrentItem(position, false);
        selectCategory(position);
    }

    private ArrayList<String> getPageKeys(Result result) {
        ArrayList<String> pages = new ArrayList<>();
        if (!result.getList().isEmpty()) pages.add("home");
        for (Class type : result.getTypes()) pages.add(Uri.encode(type.getTypeId()) + ":" + type.isFolder() + ":" + type.getLand() + ":" + type.getCircle() + ":" + type.getRatio());
        return pages;
    }

    private void updatePages() {
        for (Fragment fragment : getChildFragmentManager().getFragments()) {
            if (!(fragment instanceof FolderFragment folder)) continue;
            int position = mAdapter.getPosition(folder.getType().getTypeId());
            if (position >= 0) folder.updateCategory(mAdapter.get(position));
        }
    }

    private void clearPages() {
        mBinding.pager.setAdapter(null);
        FragmentTransaction transaction = getChildFragmentManager().beginTransaction();
        for (Fragment fragment : getChildFragmentManager().getFragments()) {
            if (fragment instanceof FilterDialog dialog) dialog.dismiss();
            if (fragment instanceof FolderFragment) transaction.remove(fragment);
        }
        if (!transaction.isEmpty()) transaction.commitNow();
        mPageState.pages.clear();
    }

    public static class PageState extends ViewModel {

        private final Map<String, TypeFragment.Page> pages = new HashMap<>();
    }

    void savePage(String key, TypeFragment.Page page) {
        mPageState.pages.put(key, page);
    }

    @Nullable
    TypeFragment.Page takePage(String key) {
        return mPageState.pages.remove(key);
    }

    public Result getResult() {
        return mResult == null ? new Result() : mResult;
    }

    private void setLogo() {
        ImgUtil.logo(mBinding.logo);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (event.type() == ConfigEvent.Type.VOD) setLogo();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        switch (event.getType()) {
            case HOME:
                setTitle();
                homeContent();
                break;
            case SIZE:
                for (Fragment fragment : getChildFragmentManager().getFragments()) if (fragment instanceof FolderFragment folder) folder.updateGrid();
                homeContent();
                break;
            case CATEGORY:
                Optional.ofNullable(getFragment()).ifPresent(FolderFragment::onRefresh);
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onHomeContent(RefreshEvent.HomeContent event) {
        Site site = getHome();
        if (event.matchesSite(site.getKey())) mViewModel.refreshHomeContent(site);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onStateEvent(StateEvent event) {
        switch (event.type()) {
            case EMPTY:
                hideProgress();
                break;
            case PROGRESS:
                showProgress();
                break;
        }
    }

    @Override
    public void setConfig(Config config) {
        FragmentVodBinding binding = mBinding;
        VodConfig.load(config, new Callback() {
            @Override
            public void start() {
                showProgress();
                hideContent();
                setTitle();
                setLogo();
            }

            @Override
            public void error(String msg) {
                Notify.dismiss();
                Notify.show(msg);
                if (mBinding == binding) showContent();
            }
        });
    }

    @Override
    public void setSite(Site item) {
        VodConfig.get().setHome(item);
    }

    @Override
    public void onItemClick(int position, Class item) {
        if (position < 0 || position >= mAdapter.getItemCount() || mAdapter.get(position) != item) return;
        mBinding.pager.setCurrentItem(position);
        mAdapter.setSelected(position);
    }

    @Override
    public void setFilter(String key, Value value) {
        Optional.ofNullable(getFragment()).ifPresent(fragment -> fragment.setFilter(key, value));
    }

    public boolean canBack() {
        FolderFragment fragment = getFragment();
        if (fragment == null || !fragment.canBack()) return true;
        fragment.goBack();
        return false;
    }

    @Override
    public void onDestroyView() {
        EventBus.getDefault().unregister(this);
        mBinding.appBar.removeOnOffsetChangedListener(mAppBarOffset);
        mBinding.pager.unregisterOnPageChangeCallback(mPageCallback);
        mBinding.pager.setAdapter(null);
        mBinding.type.setAdapter(null);
        mBinding = null;
        mAdapter = null;
        mResult = null;
        super.onDestroyView();
    }

    class PageAdapter extends FragmentStateAdapter {

        PageAdapter() {
            super(getChildFragmentManager(), getViewLifecycleOwner().getLifecycle());
        }

        @NonNull
        @Override
        public Fragment createFragment(int position) {
            return FolderFragment.newInstance(getHome().getKey(), mAdapter.get(position), 4);
        }

        @Override
        public int getItemCount() {
            return mAdapter.getItemCount();
        }

        @Override
        public long getItemId(int position) {
            return containsItem(position) ? position : RecyclerView.NO_ID;
        }

        @Override
        public boolean containsItem(long itemId) {
            return mPageKeys != null && itemId >= 0 && itemId < mPageKeys.size();
        }
    }
}
