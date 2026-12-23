package com.fongmi.android.tv.ui.dialog;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.MediaMetadata;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.SubtitleApi;
import com.fongmi.android.tv.api.SubtitleApi.SearchResult;
import com.fongmi.android.tv.api.SubtitleQuery;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.databinding.DialogSubtitleSearchBinding;
import com.fongmi.android.tv.databinding.ViewPlaybackSearchBinding;
import com.fongmi.android.tv.playback.vod.VodPlaybackMedia;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.SubtitleServiceSetting;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.ui.adapter.SubtitleAdapter;
import com.fongmi.android.tv.ui.custom.CustomScroller;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class SubtitleSearchDialog extends BaseBottomSheetDialog implements SubtitleAdapter.OnClickListener {

    private final SubtitleApi api = new SubtitleApi();
    private final ArrayDeque<State> states;
    private final SubtitleAdapter adapter;
    private final CustomScroller scroller;
    private final Set<Service> failedSources = EnumSet.noneOf(Service.class);

    private DialogSubtitleSearchBinding binding;
    private PlayerManager player;
    private boolean keywordInitialized;
    private String keyword;
    private String episode;
    private SubtitleQuery query;
    private String playbackId;
    private Map<Service, Integer> offsets = Map.of();
    private Service selectedSource;
    private List<Option> sources = List.of();

    public SubtitleSearchDialog() {
        this.states = new ArrayDeque<>();
        this.adapter = new SubtitleAdapter(this);
        this.scroller = new CustomScroller(ignored -> loadMoreFromResults());
    }

    public static SubtitleSearchDialog create() {
        return new SubtitleSearchDialog();
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof SubtitleSearchDialog) return;
        show(manager, null);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        keywordInitialized = savedInstanceState != null && savedInstanceState.getBoolean("keywordInitialized");
        if (savedInstanceState != null) {
            playbackId = savedInstanceState.getString("playbackId");
            selectedSource = SubtitleSourcesDialog.getSource(savedInstanceState);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("keywordInitialized", keywordInitialized);
        outState.putString("playbackId", playbackId);
        SubtitleSourcesDialog.putSource(outState, selectedSource);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        Window window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        return dialog;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSubtitleSearchBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected void initView() {
        if (requireDialog() instanceof SideSheetDialog) binding.recycler.setMaxHeight(0);
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(false);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(1, 16));
        binding.recycler.addOnScrollListener(scroller);
        resolveSearchSources();
        PlaybackDialog.observe(this, this::bindPlayer);
    }

    private void bindPlayer(PlayerManager player) {
        boolean replaced = this.player != null && this.player != player;
        this.player = player;
        if (replaced) {
            clearSearch();
            keywordInitialized = false;
        }
        if (player == null) return;
        if (keywordInitialized) {
            checkSearchPlayback();
            return;
        }
        bindSearchInputs();
        keywordInitialized = true;
    }

    @Override
    protected void initEvent() {
        ViewPlaybackSearchBinding searchBar = binding.searchBar;
        searchBar.searchButton.setOnClickListener(view -> search());
        searchBar.searchSource.setOnClickListener(this::onSource);
        getChildFragmentManager().setFragmentResultListener(SubtitleServicesDialog.RESULT, getViewLifecycleOwner(), (key, result) -> onServicesChanged());
        getChildFragmentManager().setFragmentResultListener(SubtitleSourcesDialog.RESULT, getViewLifecycleOwner(), (key, result) -> onSourceSelected(result));
        requireDialog().setOnKeyListener(this::onDialogKey);
        searchBar.keyword.setOnEditorActionListener((textView, actionId, event) -> onSearchAction(actionId));
        searchBar.episode.setOnEditorActionListener((textView, actionId, event) -> onSearchAction(actionId));
    }

    private boolean onDialogKey(DialogInterface dialog, int keyCode, KeyEvent event) {
        return KeyUtil.isActionDown(event) && KeyUtil.isBackKey(event) && goBack();
    }

    @Override
    protected void onBackInvoked() {
        goBack();
    }

    @Override
    public void onItemClick(SubtitleSearchItem item) {
        if (!checkSearchPlayback()) return;
        if (!item.hasUrl() && item.getService() == Service.ASSRT) detail(item);
        else if (!item.hasUrl() || item.isRemote()) downloadSub(item);
        else applySub(item.toSub());
    }

    private boolean onSearchAction(int actionId) {
        if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
        search();
        return true;
    }

    private void bindSearchInputs() {
        playbackId = player.getPlaybackId();
        MediaMetadata metadata = player.getMetadata();
        setKeyword(metadata == null ? null : metadata.title);
        setEpisode(SubtitleQuery.episodeInput(VodPlaybackMedia.episodeLabel(metadata)));
    }

    private String getKeyword() {
        return binding.searchBar.keyword.getText().toString().trim();
    }

    private void setKeyword(CharSequence text) {
        if (text == null) text = "";
        binding.searchBar.keyword.setText(text);
        binding.searchBar.keyword.setSelection(binding.searchBar.keyword.length());
    }

    private void setEpisode(String text) {
        binding.searchBar.episode.setText(text);
        binding.searchBar.episode.setSelection(binding.searchBar.episode.length());
    }

    private void openServices() {
        Util.hideKeyboard(binding.searchBar.keyword);
        SubtitleServicesDialog.show(getChildFragmentManager());
    }

    private void onSource(View view) {
        Util.hideKeyboard(binding.searchBar.keyword);
        SubtitleSourcesDialog.show(getChildFragmentManager(), selectedSource);
    }

    private void onSourceSelected(Bundle result) {
        Service source = SubtitleSourcesDialog.getSource(result);
        if (selectedSource == source) return;
        selectedSource = source;
        if (getKeyword().isEmpty()) {
            resolveSearchSources();
            clearSearch();
        } else {
            search();
        }
    }

    private void bindSearchSource() {
        adapter.setShowSource(selectedSource == null);
        bindEpisodeField(selectedSource == null || selectedSource.supportsEpisodes());
    }

    private void bindEpisodeField(boolean show) {
        ViewPlaybackSearchBinding searchBar = binding.searchBar;
        int visibility = show ? VISIBLE : GONE;
        if (!show && searchBar.episode.hasFocus()) searchBar.searchButton.requestFocus();
        searchBar.episode.setVisibility(visibility);
        if (Util.isLeanback()) searchBar.keyword.setActivated(!show);
        else searchBar.getRoot().findViewById(R.id.episodeDivider).setVisibility(visibility);
        searchBar.keyword.setNextFocusRightId(show ? R.id.episode : R.id.searchButton);
        searchBar.searchButton.setNextFocusLeftId(show ? R.id.episode : R.id.keyword);
    }

    private void onServicesChanged() {
        if (!checkSearchPlayback()) return;
        List<Option> ready = resolveSearchSources();
        if (ready.equals(sources)) return;
        if (ready.isEmpty() || getKeyword().isEmpty()) clearSearch();
        else search(ready);
    }

    private void showProgress() {
        binding.recycler.setVisibility(GONE);
        binding.progress.setVisibility(VISIBLE);
    }

    private void showResults(boolean empty) {
        binding.progress.setVisibility(GONE);
        binding.recycler.setVisibility(empty ? GONE : VISIBLE);
        if (!empty) binding.recycler.requestFocus();
        updateBackCallback();
    }

    private void search() {
        List<Option> ready = resolveSearchSources();
        if (!checkSearchPlayback() || getKeyword().isEmpty()) return;
        if (ready.isEmpty()) openServices();
        else search(ready);
    }

    private List<Option> resolveSearchSources() {
        List<Option> ready = SubtitleServiceSetting.getReadyOptions();
        Option selected = ready.stream().filter(option -> option.service() == selectedSource).findFirst().orElse(null);
        if (selected == null) selectedSource = null;
        bindSearchSource();
        return selected == null ? ready : List.of(selected);
    }

    private void search(List<Option> ready) {
        String keyword = getKeyword();
        String episode = binding.searchBar.episode.getText().toString().trim();
        boolean supportsEpisode = ready.stream().anyMatch(option -> option.service().supportsEpisodes());
        SubtitleQuery query;
        try {
            query = SubtitleQuery.from(keyword, supportsEpisode ? episode : "");
        } catch (IllegalArgumentException e) {
            if (!sources.equals(ready)) clearSearch();
            binding.searchBar.episode.requestFocus();
            binding.searchBar.episode.setError(getString(R.string.subtitle_search_episode_invalid));
            return;
        }
        binding.searchBar.episode.setError(null);
        sources = ready;
        Util.hideKeyboard(binding.searchBar.keyword);
        resetResults();
        showProgress();
        this.keyword = keyword;
        this.episode = episode;
        this.query = query;
        requestSearch();
    }

    private void detail(SubtitleSearchItem item) {
        Option source = sources.stream().filter(option -> option.service() == Service.ASSRT).findFirst().orElseThrow();
        showFileProgress();
        api.detail(source, item.getId(), this::showItems, this::onError);
    }

    private void applySub(Sub sub) {
        player.setSub(sub);
        dismiss();
    }

    private void downloadSub(SubtitleSearchItem item) {
        showFileProgress();
        Option source = sources.stream().filter(option -> option.service() == item.getService()).findFirst().orElse(null);
        api.loadSubtitle(source, item, this::showDownloaded, this::onError);
    }

    private void showFileProgress() {
        showProgress();
        updateBackCallback();
        scroller.endLoading(hasMore());
    }

    private boolean loadMoreFromResults() {
        if (binding == null || binding.recycler.getVisibility() != VISIBLE || !hasMore()) return false;
        if (!binding.recycler.hasWindowFocus()) return false;
        if (!hasSearchPlayback() || !isCurrentPlayback()) return false;
        requestSearch();
        return true;
    }

    private boolean hasMore() {
        return !scroller.isDisable();
    }

    private void requestSearch() {
        updateBackCallback();
        api.search(sources, query, offsets, this::onSearch);
    }

    private void onSearch(SearchResult result) {
        if (!checkSearchPlayback()) return;
        int previousCount = adapter.getItemCount();
        appendSearchPage(result.items());
        offsets = result.offsets();
        failedSources.addAll(result.failedSources());
        bindSearchStatus();
        int itemCount = adapter.getItemCount();
        boolean hasNextPage = !offsets.isEmpty();
        if (itemCount == previousCount && hasNextPage) {
            requestSearch();
            return;
        }
        scroller.endLoading(hasNextPage);
        if (itemCount > 0) showSearchResults();
        else if (failedSources.isEmpty()) onEmpty();
        else showResults(true);
    }

    private void bindSearchStatus() {
        List<String> labels = failedSources.stream().map(service -> getString(service.label)).toList();
        binding.searchStatus.setVisibility(labels.isEmpty() ? GONE : VISIBLE);
        if (!labels.isEmpty()) binding.searchStatus.setText(getString(R.string.subtitle_search_failed_sources, String.join(", ", labels)));
    }

    private void appendSearchPage(List<SubtitleSearchItem> items) {
        if (items.isEmpty()) return;
        if (offsets.isEmpty()) {
            adapter.addAll(items);
            return;
        }
        Map<Service, Set<String>> urls = new EnumMap<>(Service.class);
        for (SubtitleSearchItem item : adapter.getItems()) if (item.hasUrl()) addSearchUrl(urls, item);
        List<SubtitleSearchItem> page = new ArrayList<>();
        for (SubtitleSearchItem item : items) if (!item.hasUrl() || addSearchUrl(urls, item)) page.add(item);
        adapter.addAll(page);
    }

    private boolean addSearchUrl(Map<Service, Set<String>> urls, SubtitleSearchItem item) {
        return urls.computeIfAbsent(item.getService(), service -> new HashSet<>()).add(item.getUrl());
    }

    private void showSearchResults() {
        if (binding.recycler.getVisibility() != VISIBLE) showResults(false);
        if (!hasMore()) return;
        RecyclerView recycler = binding.recycler;
        OneShotPreDrawListener.add(recycler, () -> checkMore(recycler));
    }

    private void checkMore(RecyclerView recycler) {
        if (binding != null && binding.recycler == recycler && !recycler.canScrollVertically(1)) scroller.checkMore(recycler);
    }

    private void showDownloaded(List<SubtitleSearchItem> items) {
        if (!checkSearchPlayback()) return;
        if (items.isEmpty()) onEmpty();
        else if (items.size() == 1) applySub(items.get(0).toSub());
        else replaceItems(items);
    }

    private void showItems(List<SubtitleSearchItem> items) {
        if (!checkSearchPlayback()) return;
        replaceItems(items);
    }

    private void replaceItems(List<SubtitleSearchItem> items) {
        saveState();
        binding.searchStatus.setVisibility(GONE);
        adapter.setItems(items);
        scroller.endLoading(false);
        showResults(false);
    }

    private void onEmpty() {
        showResults(adapter.getItemCount() == 0);
        Notify.show(R.string.error_empty);
    }

    private void onError(Exception e) {
        if (!checkSearchPlayback()) return;
        showResults(adapter.getItemCount() == 0);
        Notify.show(TextUtils.isEmpty(e.getMessage()) ? ResUtil.getString(R.string.error_empty) : e.getMessage());
    }

    private void saveState() {
        states.push(new State(adapter.getItems(), hasMore()));
    }

    private boolean goBack() {
        if (binding == null) return false;
        if ((!states.isEmpty() || canCancelRequest()) && !checkSearchPlayback()) return true;
        if (canCancelRequest()) {
            api.cancel();
            showResults(false);
            return true;
        }
        if (states.isEmpty()) return false;
        restore(states.pop());
        return true;
    }

    private void restore(State state) {
        scroller.reset();
        api.cancel();
        adapter.setItems(state.items());
        scroller.endLoading(state.hasMore());
        setKeyword(keyword);
        setEpisode(episode);
        if (states.isEmpty()) bindSearchStatus();
        showResults(adapter.getItemCount() == 0);
    }

    private void updateBackCallback() {
        setBackCallbackEnabled(!states.isEmpty() || canCancelRequest());
    }

    private boolean canCancelRequest() {
        return binding.progress.getVisibility() == VISIBLE && adapter.getItemCount() > 0;
    }

    private boolean checkSearchPlayback() {
        if (!hasSearchPlayback()) return false;
        if (isCurrentPlayback()) return true;
        clearSearch();
        bindSearchInputs();
        bindSearchSource();
        return false;
    }

    private boolean hasSearchPlayback() {
        return PlaybackDialog.isCurrentPlayer(this, player) && !player.isEmpty();
    }

    private boolean isCurrentPlayback() {
        return Objects.equals(playbackId, player.getPlaybackId());
    }

    private void clearSearch() {
        resetSearch();
        showResults(true);
    }

    private void resetSearch() {
        api.cancel();
        resetResults();
        scroller.endLoading(false);
        sources = List.of();
        keyword = null;
        episode = null;
        query = null;
    }

    private void resetResults() {
        states.clear();
        adapter.clear();
        scroller.reset();
        offsets = Map.of();
        failedSources.clear();
        bindSearchStatus();
    }

    @Override
    public void onDestroyView() {
        binding.recycler.removeOnScrollListener(scroller);
        binding.recycler.setAdapter(null);
        resetSearch();
        binding = null;
        player = null;
        super.onDestroyView();
    }

    private record State(List<SubtitleSearchItem> items, boolean hasMore) {
    }
}
