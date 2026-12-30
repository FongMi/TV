package com.fongmi.android.tv.model;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.fongmi.android.tv.bean.Collect;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CollectViewModel extends SiteViewModel {

    private final MutableLiveData<List<Collect>> pages = new MutableLiveData<>(Collections.emptyList());
    private Collect pendingPage;

    public LiveData<List<Collect>> getPages() {
        return pages;
    }

    protected void clearPages() {
        pages.setValue(Collections.emptyList());
    }

    public void search(List<Site> sites, String keyword) {
        if (sites.isEmpty() || !pages.getValue().isEmpty()) return;
        pages.setValue(Collections.singletonList(Collect.all()));
        searchContent(sites, keyword, this::onResult);
    }

    private void onResult(Result result) {
        if (result == null || result.getList().isEmpty()) return;
        List<Collect> items = new ArrayList<>(pages.getValue());
        items.get(0).getList().addAll(result.getList());
        items.add(Collect.create(result));
        pages.setValue(items);
    }

    public boolean loadMore(Collect item, String keyword, String page) {
        if (item == null || item == pendingPage || "all".equals(item.getSite().getKey())) return false;
        pendingPage = item;
        searchContent(item.getSite(), keyword, false, page);
        return true;
    }

    @Nullable
    public Collect addPage(Result result) {
        if (result == null || pendingPage == null) return null;
        Collect item = pendingPage;
        pendingPage = null;
        clearResult();
        item.addPage(result);
        return item;
    }
}
