package com.fongmi.android.tv.bean;

import java.util.List;

public final class SubtitleSearchPage {

    private final List<SubtitleSearchItem> items;
    private final int nextOffset;

    private SubtitleSearchPage(List<SubtitleSearchItem> items, int nextOffset) {
        this.items = items;
        this.nextOffset = nextOffset;
    }

    public static SubtitleSearchPage from(List<SubtitleSearchItem> items, int nextOffset) {
        return new SubtitleSearchPage(items, nextOffset);
    }

    public static SubtitleSearchPage empty() {
        return from(List.of(), 0);
    }

    public List<SubtitleSearchItem> getItems() {
        return items;
    }

    public int getNextOffset() {
        return nextOffset;
    }
}
