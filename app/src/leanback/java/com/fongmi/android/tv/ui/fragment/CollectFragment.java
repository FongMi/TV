package com.fongmi.android.tv.ui.fragment;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRow;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.Product;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Collect;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.FragmentTypeBinding;
import com.fongmi.android.tv.model.CollectViewModel;
import com.fongmi.android.tv.ui.activity.CollectActivity;
import com.fongmi.android.tv.ui.activity.CollectActivity.SearchViewModel;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.activity.VodActivity;
import com.fongmi.android.tv.ui.activity.WebActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.CustomRowPresenter;
import com.fongmi.android.tv.ui.custom.CustomScroller;
import com.fongmi.android.tv.ui.custom.CustomSelector;
import com.fongmi.android.tv.ui.custom.VodFocus;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.google.common.collect.Lists;

import java.util.ArrayList;
import java.util.List;

public class CollectFragment extends BaseFragment implements CustomScroller.Callback, VodPresenter.OnClickListener {

    private final VodFocus mFocus = new VodFocus(this::canRestoreFocus);
    private FragmentTypeBinding mBinding;
    private ArrayObjectAdapter mAdapter;
    private ArrayObjectAdapter mLast;
    private CustomScroller mScroller;
    private CollectViewModel mViewModel;
    private Collect mCollect;
    private int mItemCount;

    public static CollectFragment newInstance(String keyword, String siteKey) {
        Bundle args = new Bundle();
        args.putString("keyword", keyword);
        args.putString("site", siteKey);
        CollectFragment fragment = new CollectFragment();
        fragment.setArguments(args);
        return fragment;
    }

    private String getKeyword() {
        return requireArguments().getString("keyword");
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentTypeBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setRecyclerView();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mViewModel == null) setViewModel();
        else restoreFocus();
    }

    @Nullable
    public Bundle saveFocus() {
        if (mBinding == null || mCollect == null) return null;
        Bundle focus = mFocus.save(mBinding.recycler, mCollect.getPage());
        if (focus != null) focus.putString("tab", mCollect.getSite().getKey());
        return focus;
    }

    private boolean canRestoreFocus() {
        return getActivity() instanceof CollectActivity activity && activity.canRestoreFocus();
    }

    private void restoreFocus() {
        if (isResumed() && mCollect != null) mFocus.restore(mBinding.recycler, mAdapter, mCollect.getPage(), mScroller);
    }

    private void setRecyclerView() {
        CustomSelector selector = new CustomSelector();
        selector.addPresenter(ListRow.class, new CustomRowPresenter(R.dimen.vod_list_spacing), VodPresenter.class);
        mBinding.recycler.setAdapter(new ItemBridgeAdapter(mAdapter = new ArrayObjectAdapter(selector)));
        mBinding.recycler.addOnScrollListener(mScroller = new CustomScroller(this));
        mBinding.recycler.setHeader(getActivity(), R.id.result, R.id.recycler);
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(CollectViewModel.class);
        mViewModel.getAction().observe(getViewLifecycleOwner(), result -> WebActivity.handleAction(requireActivity(), result));
        SearchViewModel search = new ViewModelProvider(requireActivity()).get(SearchViewModel.class);
        mCollect = search.getPage(requireArguments().getString("site"));
        if (mCollect == null) return;
        mFocus.set(((CollectActivity) requireActivity()).takeFocus(mCollect.getSite().getKey()));
        mScroller.setPage(mCollect.getPage(), mCollect.getPageCount());
        addSearchResults();
        if (isAllSites()) search.getPages().observe(getViewLifecycleOwner(), pages -> addSearchResults());
        else mViewModel.getResult().observe(getViewLifecycleOwner(), this::onSiteResult);
    }

    private boolean checkLastSize(List<Vod> items) {
        if (mLast == null || items.isEmpty()) return false;
        int size = Product.getColumn() - mLast.size();
        if (size == 0) return false;
        size = Math.min(size, items.size());
        mLast.addAll(mLast.size(), items.subList(0, size));
        addVideo(items.subList(size, items.size()));
        return true;
    }

    private void addSearchResults() {
        List<Vod> items = mCollect.getList();
        if (mItemCount >= items.size()) return;
        addVideo(items.subList(mItemCount, items.size()));
        mItemCount = items.size();
        restoreFocus();
    }

    private void onSiteResult(Result result) {
        if (mViewModel.addPage(result) == null) return;
        mScroller.setPage(mCollect.getPage(), mCollect.getPageCount());
        if (result.getList().isEmpty()) {
            mFocus.endPaging();
            restoreFocus();
        } else {
            addSearchResults();
        }
    }

    private void addVideo(List<Vod> items) {
        if (getActivity() == null || getActivity().isFinishing() || checkLastSize(items)) return;
        List<ListRow> rows = new ArrayList<>();
        VodPresenter presenter = new VodPresenter(this);
        for (List<Vod> part : Lists.partition(items, Product.getColumn())) rows.add(createVideoRow(part, presenter));
        mAdapter.addAll(mAdapter.size(), rows);
    }

    private ListRow createVideoRow(List<Vod> items, VodPresenter presenter) {
        mLast = new ArrayObjectAdapter(presenter);
        mLast.addAll(0, items);
        return new ListRow(mLast);
    }

    @Override
    public void onItemClick(Vod item) {
        if (item.isAction()) {
            mViewModel.action(item.getSiteKey(), item.getAction());
            return;
        }
        requireActivity().setResult(Activity.RESULT_OK);
        if (item.isFolder()) VodActivity.start(requireActivity(), item.getSiteKey(), Result.folder(item));
        else VideoActivity.collect(requireActivity(), item.getSiteKey(), item);
    }

    @Override
    public boolean onLongClick(Vod item) {
        return false;
    }

    private boolean isAllSites() {
        return "all".equals(mCollect.getSite().getKey());
    }

    @Override
    public boolean onLoadMore(String page) {
        return isResumed() && mViewModel != null && mViewModel.loadMore(mCollect, getKeyword(), page);
    }

    @Override
    public void onPause() {
        mFocus.release();
        if (requireActivity().getLifecycle().getCurrentState() == Lifecycle.State.RESUMED) mBinding.recycler.moveToTop();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        mFocus.release();
        mBinding.recycler.removeOnScrollListener(mScroller);
        mBinding.recycler.setAdapter(null);
        mBinding = null;
        mAdapter = null;
        mLast = null;
        mScroller = null;
        mCollect = null;
        mViewModel = null;
        mItemCount = 0;
        super.onDestroyView();
    }
}
