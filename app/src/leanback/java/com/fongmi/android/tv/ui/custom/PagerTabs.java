package com.fongmi.android.tv.ui.custom;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import java.util.function.IntFunction;

public final class PagerTabs extends OnChildViewHolderSelectedListener {

    private final HorizontalGridView tabs;
    private final ViewPager2 pager;
    private final Runnable select = this::selectPage;
    private View selected;

    private final ViewPager2.OnPageChangeCallback callback = new ViewPager2.OnPageChangeCallback() {
        @Override
        public void onPageSelected(int position) {
            tabs.removeCallbacks(select);
            if (tabs.getSelectedPosition() == position) return;
            tabs.setSelectedPosition(position);
            tabs.requestFocus();
        }
    };

    public PagerTabs(HorizontalGridView tabs, ViewPager2 pager) {
        this.tabs = tabs;
        this.pager = pager;
        tabs.addOnChildViewHolderSelectedListener(this);
        pager.registerOnPageChangeCallback(callback);
        tabs.requestFocus();
    }

    public void setPages(FragmentActivity activity, IntFunction<Fragment> factory) {
        RecyclerView.Adapter<?> adapter = tabs.getAdapter();
        pager.setAdapter(new FragmentStateAdapter(activity) {
            @Override
            public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
                super.onAttachedToRecyclerView(recyclerView);
                recyclerView.setFocusable(false);
            }

            @NonNull
            @Override
            public Fragment createFragment(int position) {
                return factory.apply(position);
            }

            @Override
            public int getItemCount() {
                return adapter.getItemCount();
            }
        });
    }

    @Override
    public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
        clearSelection();
        if (child == null) return;
        selected = child.itemView;
        selected.setSelected(true);
        if (position != pager.getCurrentItem()) tabs.postDelayed(select, 100);
    }

    public void selectPage() {
        tabs.removeCallbacks(select);
        int position = tabs.getSelectedPosition();
        if (pager.getAdapter() != null && position >= 0 && position < pager.getAdapter().getItemCount()) pager.setCurrentItem(position, false);
    }

    private void clearSelection() {
        tabs.removeCallbacks(select);
        if (selected != null) selected.setSelected(false);
        selected = null;
    }

    public void reset(FragmentManager manager, Class<? extends Fragment> type) {
        clearSelection();
        pager.setAdapter(null);
        FragmentTransaction transaction = manager.beginTransaction().setReorderingAllowed(true);
        for (Fragment fragment : manager.getFragments()) if (type.isInstance(fragment)) transaction.remove(fragment);
        if (!transaction.isEmpty()) transaction.commitNow();
        tabs.setSelectedPosition(0);
        tabs.requestFocus();
    }

    public void release() {
        tabs.removeOnChildViewHolderSelectedListener(this);
        pager.unregisterOnPageChangeCallback(callback);
        clearSelection();
        pager.setAdapter(null);
        tabs.setAdapter(null);
    }
}
