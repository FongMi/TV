package com.fongmi.android.tv.ui.fragment;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.Product;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Cache;
import com.fongmi.android.tv.bean.Filter;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.bean.Value;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.FragmentTypeBinding;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.ui.activity.CollectActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.activity.VodActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.CustomRowPresenter;
import com.fongmi.android.tv.ui.custom.CustomScroller;
import com.fongmi.android.tv.ui.custom.CustomSelector;
import com.fongmi.android.tv.ui.custom.VodFocus;
import com.fongmi.android.tv.ui.presenter.FilterPresenter;
import com.fongmi.android.tv.ui.presenter.VodPresenter;
import com.fongmi.android.tv.utils.KeyUtil;
import com.google.common.collect.Lists;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

public class TypeFragment extends BaseFragment implements CustomScroller.Callback, VodPresenter.OnClickListener, SwipeRefreshLayout.OnRefreshListener {

    private static final String STATE_VIDEO = "video";
    private static final String STATE_HEADER = "headerVisible";

    private final VodFocus mFocus = new VodFocus(this::canRestoreFocus);

    private HashMap<String, String> mExtends;
    private FragmentTypeBinding mBinding;
    private ArrayObjectAdapter mAdapter;
    private ArrayObjectAdapter mLast;
    private VodPresenter mVodPresenter;
    private CustomScroller mScroller;
    private SiteViewModel mViewModel;
    private List<Filter> mFilters;
    private List<Result> mPages;
    private VodActivity.PageState mPageState;
    private boolean headerVisible;
    private boolean filterVisible;
    private OneShotPreDrawListener mScrollToTop;

    public static TypeFragment newInstance(String key, String typeId, Style style, @Nullable HashMap<String, String> extend, boolean folder) {
        Bundle args = new Bundle();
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

    private boolean isFolder() {
        return getArguments().getBoolean("folder");
    }

    private Style getStyle() {
        return isFolder() ? Style.list() : getSite().getStyle(getArguments().getParcelable("style"));
    }

    private HashMap<String, String> getExtend() {
        var extend = (HashMap<String, String>) requireArguments().getSerializable("extend");
        if (extend != null) return extend;
        extend = new HashMap<>();
        for (Filter filter : mFilters) if (filter.getInit() != null) extend.put(filter.getKey(), filter.getInit());
        requireArguments().putSerializable("extend", extend);
        return extend;
    }

    private List<Filter> getFilter() {
        String typeId = getTypeId();
        if (!Cache.contains(typeId)) typeId = getParent().getType().getTypeId();
        return Cache.copy(typeId);
    }

    private Site getSite() {
        return VodConfig.get().getSite(getKey());
    }

    private FolderFragment getParent() {
        return ((FolderFragment) getParentFragment());
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) return;
        mFocus.set(savedInstanceState.getBundle(STATE_VIDEO));
        headerVisible = savedInstanceState.getBoolean(STATE_HEADER, true);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_HEADER, headerVisible);
        if (mBinding == null || isHidden()) return;
        outState.putBundle(STATE_VIDEO, mFocus.save(mBinding.recycler, mPages == null ? 0 : mPages.size()));
    }

    private boolean canRestoreFocus() {
        return getActivity() instanceof VodActivity activity && activity.canRestoreFocus();
    }

    private void restoreFocus() {
        if (isResumed() && mFocus.restore(mBinding.recycler, mAdapter, mPages.size(), mScroller)) cancelScrollToTop();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentTypeBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        mScroller = new CustomScroller(this);
        setRecyclerView();
        if (requireActivity() instanceof VodActivity activity) {
            mPageState = new ViewModelProvider(activity).get(VodActivity.PageState.class);
            mPageState.getSiteReady().observe(getViewLifecycleOwner(), this::loadPage);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        loadPage(mPageState == null ? Boolean.TRUE : mPageState.getSiteReady().getValue());
    }

    private void loadPage(@Nullable Boolean ready) {
        if (!isResumed() || ready == null) return;
        if (!ready) {
            mBinding.progressLayout.showEmpty();
            return;
        }
        if (mViewModel != null) {
            toggleFilter(getParent().getType().getFilter());
            if (mPages != null && !mPages.isEmpty()) restoreFocus();
            return;
        }
        setViewModel();
        setFilters();
        toggleFilter(getParent().getType().getFilter());
        restorePages();
    }

    private void restorePages() {
        if (mPageState != null) mPages = mPageState.take(requireArguments().getString("page"));
        if (mPages == null) {
            mPages = new ArrayList<>();
            getVideo();
            return;
        }
        mBinding.progressLayout.showContent();
        mScroller.setPage(mPages.size(), mPages.get(mPages.size() - 1).getPageCount());
        for (Result page : mPages) addVideo(page);
        checkMore();
    }

    @Override
    protected void initEvent() {
        mBinding.swipeLayout.setOnRefreshListener(this);
        mBinding.recycler.addOnScrollListener(mScroller);
        mBinding.recycler.setOnKeyInterceptListener(this::onFilterKey);
    }

    @SuppressLint("RestrictedApi")
    private void setRecyclerView() {
        CustomSelector selector = new CustomSelector();
        selector.addPresenter(Vod.class, new VodPresenter(this, Style.list()));
        selector.addPresenter(ListRow.class, new CustomRowPresenter(R.dimen.vod_list_spacing), VodPresenter.class);
        selector.addPresenter(ListRow.class, new CustomRowPresenter(R.dimen.vod_filter_spacing, FocusHighlight.ZOOM_FACTOR_NONE, HorizontalGridView.FOCUS_SCROLL_ALIGNED), FilterPresenter.class);
        mBinding.recycler.setAdapter(new ItemBridgeAdapter(mAdapter = new ArrayObjectAdapter(selector)));
        mBinding.recycler.setHeader(getActivity(), R.id.recycler);
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.clearResult();
        mViewModel.getResult().observe(getViewLifecycleOwner(), this::setAdapter);
    }

    private void setFilters() {
        mFilters = getFilter();
        mExtends = getExtend();
        for (Filter filter : mFilters) if (mExtends.containsKey(filter.getKey())) filter.setSelected(mExtends.get(filter.getKey()));
    }

    private void setClick(ArrayObjectAdapter adapter, String key, Value item) {
        for (int i = 0; i < adapter.size(); i++) ((Value) adapter.get(i)).setSelected(item);
        adapter.notifyArrayItemRangeChanged(0, adapter.size());
        if (item.isSelected()) mExtends.put(key, item.getV());
        else mExtends.remove(key);
        onRefresh();
    }

    private void getVideo() {
        if (mPages != null) mPages.clear();
        mLast = null;
        checkFilter();
        mScroller.reset();
        getVideo(getTypeId(), "1");
    }

    private void getVideo(String typeId, String page) {
        mViewModel.categoryContent(getKey(), typeId, page, true, mExtends);
    }

    private void setAdapter(Result result) {
        if (result == null) return;
        int size = result.getList().size();
        mBinding.progressLayout.showContent(mScroller.first() && mExtends.isEmpty(), size);
        mBinding.swipeLayout.setRefreshing(false);
        mScroller.endLoading(result);
        if (size == 0) {
            mFocus.endPaging();
            restoreFocus();
            return;
        }
        mPages.add(result);
        addVideo(result);
        checkMore();
    }

    private void addVideo(Result result) {
        Style style = result.getStyle(getStyle());
        if (style.isList()) mAdapter.addAll(mAdapter.size(), result.getList());
        else addGrid(result.getList(), style);
    }

    private void checkMore() {
        restoreFocus();
        if (mAdapter.size() < 5) mScroller.checkMore();
    }

    private boolean checkLastSize(List<Vod> items, Style style) {
        if (mLast == null || items.isEmpty()) return false;
        int size = Product.getColumn(style) - mLast.size();
        if (size == 0) return false;
        size = Math.min(size, items.size());
        mLast.addAll(mLast.size(), items.subList(0, size));
        addGrid(items.subList(size, items.size()), style);
        return true;
    }

    private void addGrid(List<Vod> items, Style style) {
        if (mVodPresenter == null || !mVodPresenter.matches(style)) {
            mVodPresenter = new VodPresenter(this, style);
            mLast = null;
        }
        if (checkLastSize(items, style)) return;
        List<ListRow> rows = new ArrayList<>();
        for (List<Vod> part : Lists.partition(items, Product.getColumn(style))) rows.add(createVideoRow(part));
        mAdapter.addAll(mAdapter.size(), rows);
    }

    private ListRow createVideoRow(List<Vod> items) {
        mLast = new ArrayObjectAdapter(mVodPresenter);
        mLast.addAll(0, items);
        return new ListRow(mLast);
    }

    private ListRow getRow(Filter filter) {
        FilterPresenter presenter = new FilterPresenter(filter.getKey());
        ArrayObjectAdapter adapter = new ArrayObjectAdapter(presenter);
        presenter.setOnClickListener((key, item) -> setClick(adapter, key, item));
        adapter.setItems(filter.getValue(), null);
        return new ListRow(adapter);
    }

    private boolean onFilterKey(KeyEvent event) {
        if (!filterVisible || !KeyUtil.isActionDown(event) || !event.hasNoModifiers()) return false;
        int direction = switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN;
            default -> 0;
        };
        if (direction == 0) return false;
        var recycler = mBinding.recycler;
        View focused = recycler.findFocus();
        View row = focused == null ? null : recycler.findContainingItemView(focused);
        if (row == null) return false;
        int position = recycler.getChildAdapterPosition(row);
        if (position < 0 || position >= mFilters.size()) return false;
        HorizontalGridView targetRow = getFilterGrid(position + (direction == View.FOCUS_UP ? -1 : 1));
        if (targetRow == null) return false;
        View target = findClosestFilter(focused, targetRow);
        return target != null && target.requestFocus(direction);
    }

    private HorizontalGridView getFilterGrid(int position) {
        if (position < 0 || position >= mFilters.size()) return null;
        if (!(mBinding.recycler.findViewHolderForAdapterPosition(position) instanceof ItemBridgeAdapter.ViewHolder holder)) return null;
        if (!(holder.getPresenter() instanceof ListRowPresenter presenter)) return null;
        return ((ListRowPresenter.ViewHolder) presenter.getRowViewHolder(holder.getViewHolder())).getGridView();
    }

    private View findClosestFilter(View focused, HorizontalGridView row) {
        int[] location = new int[2];
        focused.getLocationOnScreen(location);
        int center = location[0] + focused.getWidth() / 2;
        int distance = Integer.MAX_VALUE;
        View closest = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View item = row.getChildAt(i);
            if (!item.hasFocusable() || item.getVisibility() != View.VISIBLE) continue;
            item.getLocationOnScreen(location);
            int offset = Math.abs(location[0] + item.getWidth() / 2 - center);
            if (offset < distance) {
                distance = offset;
                closest = item;
            }
        }
        return closest;
    }

    private void showFilter() {
        List<ListRow> rows = new ArrayList<>();
        for (Filter filter : mFilters) rows.add(getRow(filter));
        var recycler = mBinding.recycler;
        recycler.setHideHeaderOnScroll(true);
        recycler.showHeader();
        mAdapter.addAll(0, rows);
        mScrollToTop = OneShotPreDrawListener.add(recycler, () -> recycler.scrollToPosition(0));
    }

    private void cancelScrollToTop() {
        if (mScrollToTop != null) mScrollToTop.removeListener();
        mScrollToTop = null;
    }

    private void hideFilter() {
        cancelScrollToTop();
        mBinding.recycler.setHideHeaderOnScroll(false);
        mAdapter.removeItems(0, mFilters.size());
    }

    boolean hasFilters() {
        return mFilters != null && !mFilters.isEmpty();
    }

    public void toggleFilter(boolean visible) {
        if (!hasFilters() || filterVisible == visible) return;
        this.filterVisible = visible;
        if (visible) showFilter();
        else hideFilter();
    }

    private void checkFilter() {
        int adapterSize = mAdapter.size();
        int filterSize = filterVisible ? mFilters.size() : 0;
        if (adapterSize > filterSize) mAdapter.removeItems(filterSize, mAdapter.size() - filterSize);
        if (adapterSize == 0) mBinding.progressLayout.showProgress();
        else mBinding.swipeLayout.setRefreshing(true);
    }

    public void onRefresh() {
        mFocus.set(null);
        if (mViewModel != null) getVideo();
        else if (mBinding != null) mBinding.swipeLayout.setRefreshing(false);
    }

    public boolean moveToTop() {
        return mBinding != null && mBinding.recycler.moveToTop();
    }

    @Override
    public void onItemClick(Vod item) {
        if (item.isAction()) {
            new ViewModelProvider(requireActivity()).get(SiteViewModel.class).action(getKey(), item.getAction());
        } else if (item.isFolder()) {
            getParent().openFolder(item.getId(), mExtends);
            headerVisible = mBinding.recycler.isHeaderVisible();
        } else {
            if (getSite().isIndex()) CollectActivity.start(requireActivity(), item.getName());
            else VideoActivity.start(requireActivity(), getKey(), item, isFolder() ? item.getName() : null);
        }
    }

    @Override
    public boolean onLongClick(Vod item) {
        if (item.isAction() || item.isFolder()) return false;
        CollectActivity.start(requireActivity(), item.getName());
        return true;
    }

    @Override
    public boolean onLoadMore(String page) {
        getVideo(getTypeId(), page);
        return true;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (mBinding == null) return;
        if (hidden) {
            mBinding.recycler.showHeader();
        } else {
            if (headerVisible) mBinding.recycler.showHeader();
            else mBinding.recycler.hideHeader();
            mBinding.recycler.requestFocus();
        }
    }

    @Override
    public void onPause() {
        mFocus.release();
        if (!isHidden() && requireActivity().getLifecycle().getCurrentState() == Lifecycle.State.RESUMED) moveToTop();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        cancelScrollToTop();
        mFocus.release();
        if (mPageState != null && mPages != null && !mPages.isEmpty() && !isRemoving()) mPageState.save(requireArguments().getString("page"), mPages);
        mBinding.recycler.removeOnScrollListener(mScroller);
        mBinding.swipeLayout.setOnRefreshListener(null);
        mBinding.recycler.setAdapter(null);
        mBinding = null;
        mAdapter = null;
        mLast = null;
        mVodPresenter = null;
        mScroller = null;
        mPages = null;
        mPageState = null;
        mViewModel = null;
        mFilters = null;
        mExtends = null;
        filterVisible = false;
        super.onDestroyView();
    }
}
