package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.DialogEpisodeGridBinding;
import com.fongmi.android.tv.ui.adapter.EpisodeAdapter;
import com.fongmi.android.tv.ui.fragment.EpisodeFragment;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.ArrayList;
import java.util.List;

public class EpisodeGridDialog extends PlaybackSheetDialog {

    private static final String TAG = "episode-grid";

    private final List<String> titles;
    private DialogEpisodeGridBinding binding;
    private TabLayoutMediator tabs;
    private List<Episode> episodes;
    private List<String> labels;
    private boolean reverse;
    private int spanCount;
    private int itemCount;

    public EpisodeGridDialog() {
        this.titles = new ArrayList<>();
        this.spanCount = 5;
    }

    public static EpisodeGridDialog create() {
        return new EpisodeGridDialog();
    }

    public EpisodeGridDialog reverse(boolean reverse) {
        this.reverse = reverse;
        return this;
    }

    public EpisodeGridDialog episodes(EpisodeAdapter adapter) {
        episodes = new ArrayList<>(adapter.getItems());
        labels = new ArrayList<>(episodes.size());
        for (int i = 0; i < episodes.size(); i++) labels.add(adapter.getLabel(i));
        return this;
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) showNow(manager, TAG);
    }

    @Override
    protected boolean hasDialogContent() {
        return episodes != null;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogEpisodeGridBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setSpanCount();
        setTitles();
        setPager();
    }

    @Override
    protected void initEvent() {
        getChildFragmentManager().setFragmentResultListener("result", getViewLifecycleOwner(), (requestKey, bundle) -> {
            ((EpisodeAdapter.OnClickListener) requireActivity()).onItemClick(bundle.getParcelable("episode"));
            dismiss();
        });
    }

    private void setSpanCount() {
        int avg = (int) Math.ceil(labels.stream().mapToInt(String::length).average().orElse(0));
        if (avg >= 12) spanCount = 1;
        else if (avg >= 8) spanCount = 2;
        else if (avg >= 4) spanCount = 3;
        else if (avg >= 2) spanCount = 4;
        itemCount = spanCount * (ResUtil.isLand(requireActivity()) ? 5 : 10);
    }

    private void setTitles() {
        titles.clear();
        int size = episodes.size();
        for (int start = 0; start < size; start += itemCount) {
            int end = Math.min(start + itemCount, size);
            titles.add(reverse ? (size - start) + " - " + (size - end + 1) : (start + 1) + " - " + end);
        }
    }

    private void setPager() {
        binding.pager.setAdapter(new PageAdapter());
        tabs = new TabLayoutMediator(binding.tabs, binding.pager, (tab, position) -> tab.setText(titles.get(position)));
        tabs.attach();
        setCurrentPage();
    }

    private void setCurrentPage() {
        for (int i = 0; i < episodes.size(); i++) {
            if (episodes.get(i).isSelected()) {
                binding.pager.setCurrentItem(i / itemCount);
                break;
            }
        }
    }

    @Override
    public void onDestroyView() {
        if (tabs != null) tabs.detach();
        if (binding != null) binding.pager.setAdapter(null);
        tabs = null;
        binding = null;
        super.onDestroyView();
    }

    class PageAdapter extends FragmentStateAdapter {

        public PageAdapter() {
            super(getChildFragmentManager(), getViewLifecycleOwner().getLifecycle());
        }

        @NonNull
        @Override
        public Fragment createFragment(int position) {
            int start = position * itemCount;
            int end = Math.min(start + itemCount, episodes.size());
            return EpisodeFragment.newInstance(spanCount, episodes.subList(start, end), labels.subList(start, end));
        }

        @Override
        public int getItemCount() {
            return titles.size();
        }
    }
}
