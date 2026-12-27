package com.fongmi.android.tv.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuProvider;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Collect;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.FragmentCollectBinding;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.FolderActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.activity.WebActivity;
import com.fongmi.android.tv.ui.adapter.CollectAdapter;
import com.fongmi.android.tv.ui.adapter.SearchAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.CustomScroller;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

public class CollectFragment extends BaseFragment implements MenuProvider, CollectAdapter.OnClickListener, SearchAdapter.OnClickListener, CustomScroller.Callback {

    private final List<Collect> mCollects = new ArrayList<>();
    private FragmentCollectBinding mBinding;
    private CollectAdapter mCollectAdapter;
    private SearchAdapter mSearchAdapter;
    private CustomScroller mScroller;
    private SiteViewModel mViewModel;
    private List<Site> mSites;
    private Collect mPendingPage;

    public static CollectFragment newInstance(String keyword) {
        Bundle args = new Bundle();
        args.putString("keyword", keyword);
        CollectFragment fragment = new CollectFragment();
        fragment.setArguments(args);
        return fragment;
    }

    private String getKeyword() {
        return getArguments().getString("keyword");
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentCollectBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initMenu() {
        if (isHidden()) return;
        AppCompatActivity activity = (AppCompatActivity) requireActivity();
        activity.setSupportActionBar(mBinding.toolbar);
        activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        activity.addMenuProvider(this, getViewLifecycleOwner(), Lifecycle.State.RESUMED);
        activity.setTitle(getKeyword());
    }

    @Override
    protected void initView() {
        mScroller = new CustomScroller(this);
        setRecyclerView();
        setViewModel();
        setSites();
        layoutResults(ResUtil.dp2px(requireContext(), getResources().getConfiguration().screenWidthDp));
        mBinding.getRoot().addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) layoutResults(right - left);
        });
        search();
    }

    @Override
    protected void initEvent() {
        mBinding.toolbar.setOnClickListener(this::onEdit);
    }

    private void onEdit(View view) {
        Bundle result = new Bundle();
        result.putBoolean("edit", true);
        getParentFragmentManager().setFragmentResult("result", result);
        getParentFragmentManager().popBackStack();
    }

    private void setRecyclerView() {
        mBinding.collect.setItemAnimator(null);
        mBinding.collect.setHasFixedSize(true);
        mBinding.collect.setAdapter(mCollectAdapter = new CollectAdapter(this));
        mBinding.recycler.setHasFixedSize(true);
        mBinding.recycler.addOnScrollListener(mScroller);
        mBinding.recycler.setAdapter(mSearchAdapter = new SearchAdapter(this));
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class).init();
        mViewModel.getSearch().observe(getViewLifecycleOwner(), this::setCollect);
        mViewModel.getResult().observe(getViewLifecycleOwner(), this::setSearch);
        mViewModel.getAction().observe(getViewLifecycleOwner(), result -> WebActivity.handleAction(requireActivity(), result));
    }

    private void setSites() {
        mSites = VodConfig.get().getSites().stream().filter(Site::isSearchable).toList();
    }

    private void layoutResults(int availableWidth) {
        Context context = mBinding.recycler.getContext();
        int width = 0;
        int space = ResUtil.dp2px(context, 48);
        int maxWidth = Math.min(availableWidth / 4, ResUtil.dp2px(context, 240));
        for (Site site : mSites) width = Math.max(width, ResUtil.getTextWidth(site.getName(), 14));
        int contentWidth = width + space;
        int minWidth = ResUtil.dp2px(context, 120);
        int siteWidth = Math.clamp(contentWidth, minWidth, Math.max(minWidth, maxWidth));
        ViewGroup.LayoutParams params = mBinding.collect.getLayoutParams();
        if (params.width != siteWidth) {
            params.width = siteWidth;
            mBinding.collect.setLayoutParams(params);
        }
        int resultsWidth = availableWidth - siteWidth - mBinding.recycler.getPaddingStart() - mBinding.recycler.getPaddingEnd();
        ((GridLayoutManager) mBinding.recycler.getLayoutManager()).setSpanCount(Math.max(1, resultsWidth / ResUtil.dp2px(context, 256)));
    }

    private void search() {
        if (mSites.isEmpty()) return;
        mCollects.clear();
        mCollects.add(Collect.all());
        mCollectAdapter.setItems(new ArrayList<>(mCollects), () -> mViewModel.searchContent(mSites, getKeyword(), false));
    }

    private void setCollect(Result result) {
        if (result == null || result.getList().isEmpty()) return;
        Collect item = Collect.create(result.getList());
        item.setPageCount(result.getPageCount());
        Collect all = mCollects.get(0);
        all.getList().addAll(result.getList());
        mCollects.add(item);
        mCollectAdapter.setItems(new ArrayList<>(mCollects));
        if (all.isSelected()) mSearchAdapter.setItems(new ArrayList<>(all.getList()));
    }

    private void setSearch(Result result) {
        if (result == null || mPendingPage == null) return;
        Collect item = mPendingPage;
        mPendingPage = null;
        if (!result.getList().isEmpty()) {
            item.getList().addAll(result.getList());
            item.setPage(item.getPage() + 1);
            item.setPageCount(result.getPageCount());
        } else if (result.getPageCount() != 0) {
            item.setPageCount(result.getPageCount());
        }
        if (item != mCollectAdapter.getActivated()) return;
        mScroller.setPage(item.getPage(), item.getPageCount());
        if (!result.getList().isEmpty()) mSearchAdapter.setItems(new ArrayList<>(item.getList()));
    }

    @Override
    public void onItemClick(int position, Collect item) {
        mSearchAdapter.setItems(new ArrayList<>(item.getList()), () -> mBinding.recycler.scrollToPosition(0));
        mCollectAdapter.setSelected(position);
        mScroller.setPage(item.getPage(), item.getPageCount());
    }

    @Override
    public void onItemClick(Vod item) {
        if (item.isAction()) mViewModel.action(item.getSiteKey(), item.getAction());
        else if (item.isFolder()) FolderActivity.start(requireActivity(), item.getSiteKey(), Result.folder(item));
        else VideoActivity.collect(requireActivity(), item.getSiteKey(), item);
    }

    @Override
    public boolean onLoadMore(String page) {
        Collect activated = mCollectAdapter.getActivated();
        if (activated == mPendingPage || "all".equals(activated.getSite().getKey())) return false;
        mPendingPage = activated;
        mViewModel.searchContent(activated.getSite(), getKeyword(), false, page);
        return true;
    }

    @Override
    public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
    }

    @Override
    public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
        if (menuItem.getItemId() == android.R.id.home) requireActivity().getOnBackPressedDispatcher().onBackPressed();
        return true;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (hidden) requireActivity().removeMenuProvider(this);
        else initMenu();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mPendingPage = null;
        mViewModel.stopSearch();
        requireActivity().removeMenuProvider(this);
    }
}
