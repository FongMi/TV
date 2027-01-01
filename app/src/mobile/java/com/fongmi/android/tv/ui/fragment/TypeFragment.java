package com.fongmi.android.tv.ui.fragment;

import android.content.res.Configuration;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.Product;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Filter;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.bean.Value;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.FragmentTypeBinding;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.SearchActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.adapter.VodAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.CustomScroller;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

public class TypeFragment extends BaseFragment implements CustomScroller.Callback, VodAdapter.OnClickListener, SwipeRefreshLayout.OnRefreshListener {

    private HashMap<String, String> mExtends;
    private FragmentTypeBinding mBinding;
    private CustomScroller mScroller;
    private SiteViewModel mViewModel;
    private VodAdapter mAdapter;
    private Page mPage;

    record Page(List<Vod> items, int number, int count) {
    }

    public static TypeFragment newInstance(String key, String typeId, Style style, HashMap<String, String> extend, boolean folder, int y) {
        Bundle args = new Bundle();
        args.putInt("y", y);
        args.putString("key", key);
        args.putString("page", UUID.randomUUID().toString());
        args.putString("typeId", typeId);
        args.putBoolean("folder", folder);
        args.putParcelable("style", style);
        args.putSerializable("extend", extend);
        TypeFragment fragment = new TypeFragment();
        fragment.setArguments(args);
        return fragment;
    }

    private String getKey() {
        return getArguments().getString("key");
    }

    private String getTypeId() {
        return getArguments().getString("typeId");
    }

    private Style getStyle() {
        return isFolder() ? Style.list() : getSite().getStyle(getArguments().getParcelable("style"));
    }

    private HashMap<String, String> getExtend() {
        return (HashMap<String, String>) getArguments().getSerializable("extend");
    }

    private int getY() {
        return getArguments().getInt("y");
    }

    private boolean isFolder() {
        return getArguments().getBoolean("folder");
    }

    private boolean isHome() {
        return "home".equals(getTypeId());
    }

    private Site getSite() {
        return VodConfig.get().getSite(getKey());
    }

    private FolderFragment getParent() {
        return (FolderFragment) getParentFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentTypeBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        mBinding.progressLayout.showProgress();
        mScroller = new CustomScroller(this);
        mExtends = getExtend();
        setRecyclerView();
        restorePage();
    }

    private void restorePage() {
        if (isHome() || !(getParent().getParentFragment() instanceof VodFragment vod)) return;
        mPage = vod.takePage(requireArguments().getString("page"));
        if (mPage == null) return;
        setViewModel();
        mBinding.progressLayout.showContent();
        mScroller.setPage(mPage.number(), mPage.count());
        updateStyle(mPage.items().get(0));
        mAdapter.setItems(mPage.items());
    }

    private void savePage() {
        if (mPage == null || isRemoving()) return;
        if (getParent().getParentFragment() instanceof VodFragment vod) vod.savePage(requireArguments().getString("page"), mPage);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mViewModel != null) return;
        setViewModel();
        getVideo();
    }

    @Override
    protected void initEvent() {
        mBinding.swipeLayout.setOnRefreshListener(this);
        mBinding.recycler.addOnScrollListener(mScroller);
    }

    private void setRecyclerView() {
        mBinding.recycler.setTranslationY(-ResUtil.dp2px(getY()));
        mBinding.recycler.setHasFixedSize(true);
        mBinding.recycler.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) view.post(() -> {
                if (mBinding != null && mBinding.recycler == view) updateGrid();
            });
        });
        setStyle(getStyle());
    }

    private void setStyle(Style style) {
        mBinding.recycler.setAdapter(mAdapter = new VodAdapter(this, style));
        mBinding.recycler.setLayoutManager(style.isList() ? new LinearLayoutManager(requireActivity()) : new GridLayoutManager(requireActivity(), 1));
        updateGrid();
    }

    public void updateGrid() {
        if (mAdapter != null) Product.updateVodGrid(mBinding.recycler, mAdapter.getStyle(), mAdapter::setSize);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateGrid();
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.clearResult();
        mViewModel.getResult().observe(getViewLifecycleOwner(), this::setAdapter);
    }

    private void getHome() {
        VodAdapter adapter = mAdapter;
        adapter.clear(() -> {
            if (mAdapter == adapter) mViewModel.homeContent();
        });
    }

    private void getVideo() {
        mPage = null;
        mScroller.reset();
        VodAdapter adapter = mAdapter;
        adapter.clear(() -> {
            if (mAdapter == adapter) loadFirstPage();
        });
    }

    private void loadFirstPage() {
        if (!mBinding.swipeLayout.isRefreshing()) mBinding.progressLayout.showProgress();
        if (isHome()) setAdapter(getParent().getResult());
        else getVideo(getTypeId(), "1");
    }

    public void updateHomeContent() {
        if (isHome() && mViewModel != null) getVideo();
    }

    private void getVideo(String typeId, String page) {
        mViewModel.categoryContent(getKey(), typeId, page, true, mExtends);
    }

    private void setAdapter(Result result) {
        if (result == null) return;
        boolean first = mScroller.first();
        int size = result.getList().size();
        mBinding.progressLayout.showContent(first, size);
        mBinding.swipeLayout.setRefreshing(false);
        mScroller.endLoading(result);
        if (size > 0) addVideo(result);
    }

    private void updateStyle(Vod item) {
        Style style = item.getStyle(getStyle());
        if (!style.equals(mAdapter.getStyle())) setStyle(style);
    }

    private void addVideo(Result result) {
        updateStyle(result.getVod());
        VodAdapter adapter = mAdapter;
        int page = mScroller.getPage();
        adapter.addAll(result.getList(), () -> {
            if (mAdapter != adapter || isHome()) return;
            mPage = new Page(adapter.getItems(), page, result.getPageCount());
            checkMore(mBinding);
        });
    }

    private void checkMore(FragmentTypeBinding binding) {
        binding.recycler.post(() -> {
            if (mBinding == binding) mScroller.checkMore(binding.recycler);
        });
    }

    public void scrollToTop() {
        if (mBinding != null) mBinding.recycler.smoothScrollToPosition(0);
    }

    public void setFilter(String key, Value value) {
        if (mAdapter == null) return;
        if (value.isSelected()) mExtends.put(key, value.getV());
        else mExtends.remove(key);
        onRefresh();
    }

    public List<Filter> getFilters() {
        return mExtends == null ? Collections.emptyList() : getParent().getType().getFilters().stream().map(this::copyFilter).toList();
    }

    private Filter copyFilter(Filter filter) {
        Filter copy = filter.copy();
        Value selected = mExtends.containsKey(copy.getKey()) ? Value.create(mExtends.get(copy.getKey())) : null;
        copy.getValue().forEach(value -> value.setSelected(value.equals(selected)));
        return copy;
    }

    @Override
    public void onRefresh() {
        if (mViewModel == null) return;
        if (isHome()) getHome();
        else getVideo();
    }

    @Override
    public boolean onLoadMore(String page) {
        if (isHome()) return false;
        getVideo(getTypeId(), page);
        return true;
    }

    @Override
    public void onItemClick(Vod item) {
        if (item.isAction()) {
            new ViewModelProvider(requireActivity()).get(SiteViewModel.class).action(getKey(), item.getAction());
        } else if (item.isFolder()) {
            getParent().openFolder(item.getId(), mExtends);
        } else {
            if (getSite().isIndex()) SearchActivity.start(requireActivity(), item.getName());
            else VideoActivity.start(requireActivity(), getKey(), item, isFolder() ? item.getName() : null);
        }
    }

    @Override
    public void onDestroyView() {
        savePage();
        mBinding.recycler.removeOnScrollListener(mScroller);
        mBinding.swipeLayout.setOnRefreshListener(null);
        mBinding.recycler.setAdapter(null);
        mBinding = null;
        mScroller = null;
        mAdapter = null;
        mPage = null;
        mViewModel = null;
        mExtends = null;
        super.onDestroyView();
    }

    @Override
    public boolean onLongClick(Vod item) {
        if (item.isAction() || item.isFolder()) return false;
        SearchActivity.start(requireActivity(), item.getName());
        return true;
    }
}
