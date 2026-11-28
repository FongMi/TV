package com.fongmi.android.tv.ui.custom;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServicesBinding;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;

import java.util.List;
import java.util.function.Consumer;

public final class TranslationServiceTabs {

    private final ViewTranslationServicesBinding binding;
    private final List<RecyclerView> lists;
    private final Consumer<Boolean> onChanged;
    private int selectedPage = -1;

    public TranslationServiceTabs(ViewTranslationServicesBinding binding, TranslationServiceAdapter<?> subtitles, TranslationServiceAdapter<?> audio, Consumer<Boolean> onChanged) {
        this.binding = binding;
        this.onChanged = onChanged;
        lists = List.of(newList(R.id.services, subtitles), newList(R.id.audioServiceList, audio));
        binding.pager.setAdapter(new Pages());
        binding.pager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override
            public void onPageScrolled(int position, float offset, int offsetPixels) {
                moveIndicator(position, offset);
            }

            @Override
            public void onPageSelected(int position) {
                selectPage(position);
            }
        });
        binding.serviceTabs.addOnButtonCheckedListener((group, id, checked) -> onTabChecked(id, checked));
        binding.tabIndicator.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (left != oldLeft || right != oldRight) moveIndicator(binding.pager.getCurrentItem(), 0);
        });
    }

    private RecyclerView newList(@IdRes int id, TranslationServiceAdapter<?> adapter) {
        RecyclerView list = (RecyclerView) LayoutInflater.from(binding.pager.getContext()).inflate(R.layout.view_translation_service_list, binding.pager, false);
        list.setId(id);
        list.setLayoutManager(new LinearLayoutManager(list.getContext()));
        list.setAdapter(adapter);
        return list;
    }

    public RecyclerView currentList() {
        return lists.get(binding.pager.getCurrentItem());
    }

    public boolean isAudio() {
        return binding.pager.getCurrentItem() == 1;
    }

    public void show(boolean audioTab) {
        binding.pager.setCurrentItem(audioTab ? 1 : 0, false);
        selectPage(binding.pager.getCurrentItem());
    }

    private void onTabChecked(int id, boolean checked) {
        if (!checked) return;
        int page = id == R.id.audioServices ? 1 : 0;
        if (binding.pager.getCurrentItem() != page) binding.pager.setCurrentItem(page);
    }

    private void selectPage(int position) {
        if (selectedPage == position) return;
        selectedPage = position;
        binding.serviceTabs.check(position == 0 ? R.id.subtitleServices : R.id.audioServices);
        onChanged.accept(position == 1);
        currentAdapter().reloadOrder();
    }

    private void moveIndicator(int position, float offset) {
        View indicator = binding.tabIndicator;
        if (indicator.getWidth() == 0 || binding.subtitleServices.getWidth() == 0 || binding.audioServices.getWidth() == 0) return;
        float subtitleCenter = tabCenter(binding.subtitleServices);
        float audioCenter = tabCenter(binding.audioServices);
        float center = subtitleCenter + (audioCenter - subtitleCenter) * (position + offset);
        indicator.setTranslationX(center - indicator.getLeft() - indicator.getWidth() / 2f);
        indicator.setVisibility(View.VISIBLE);
    }

    private float tabCenter(View tab) {
        return binding.serviceTabs.getLeft() + tab.getLeft() + tab.getWidth() / 2f;
    }

    public void refreshStatus() {
        currentAdapter().refreshStatus();
    }

    private TranslationServiceAdapter<?> currentAdapter() {
        return (TranslationServiceAdapter<?>) currentList().getAdapter();
    }

    public void release() {
        binding.pager.clearOnPageChangeListeners();
        binding.serviceTabs.clearOnButtonCheckedListeners();
        binding.pager.setAdapter(null);
        for (RecyclerView list : lists) list.setAdapter(null);
    }

    private final class Pages extends PagerAdapter {

        @Override
        public int getCount() {
            return lists.size();
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            RecyclerView list = lists.get(position);
            container.addView(list);
            return list;
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object page) {
            container.removeView((View) page);
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object page) {
            return view == page;
        }
    }
}
