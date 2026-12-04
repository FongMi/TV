package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;
import androidx.media3.common.C;

import java.util.ArrayDeque;

final class AudioCaptionBuffer {

    private static final int MAX_PAGE_LENGTH = 30;
    private static final int MAX_WAITING_PAGES = 2;
    private static final int MAX_DELAYED_PAGES = 16;
    private static final long SETTLE_MS = 320;
    private static final long MAX_DRAFT_MS = 700;
    private static final long MIN_READING_MS = 1_500;
    private static final long MAX_PENDING_LAG_MS = 1_500;
    private static final long MAX_VISIBLE_MS = 3_500;
    private static final long READING_MS_PER_CHARACTER = 85;

    private final ArrayDeque<Page> waiting = new ArrayDeque<>();
    private String segment = "";
    private long segmentId;
    private int consumed;
    private long sourcePositionUs;
    private long draftStartedAtMs;
    private long changedAtMs;
    private AudioTranslationProtocol.Type updateType;
    @Nullable private Page visible;
    @Nullable private Page lastShownDraft;
    private long visibleSinceMs;
    private long visibleOffsetMs;
    private long offsetMs;

    synchronized void setOffsetMs(long offsetMs) {
        this.offsetMs = offsetMs;
    }

    synchronized boolean hasWaitingPages() {
        return !waiting.isEmpty();
    }

    synchronized void update(String text, long positionUs, long nowMs, AudioTranslationProtocol.Type type) {
        updateType = type;
        boolean unchanged = text.equals(segment);
        int previousLength = segment.codePointCount(0, segment.length());
        if (!unchanged && consumed >= previousLength) draftStartedAtMs = nowMs;
        if (type == AudioTranslationProtocol.Type.FINAL) confirmWaitingPages(text, positionUs, previousLength);
        if (unchanged) {
            if (positionUs != C.TIME_UNSET) sourcePositionUs = positionUs;
            return;
        }
        segment = text;
        sourcePositionUs = positionUs;
        changedAtMs = nowMs;
    }

    private void confirmWaitingPages(String text, long positionUs, int previousLength) {
        if (consumed == 0) return;
        int prefixEnd = segment.offsetByCodePoints(0, Math.min(consumed, previousLength));
        if (!text.startsWith(segment.substring(0, prefixEnd))) {
            waiting.removeIf(page -> page.segmentId() == segmentId);
            consumed = 0;
        } else if (positionUs != C.TIME_UNSET) {
            updateWaitingPosition(positionUs);
        }
    }

    synchronized void finishSegment() {
        enqueuePages(true);
        segment = "";
        consumed = 0;
        segmentId++;
    }

    synchronized String getSubtitle(long positionUs, long nowMs, boolean finishing, boolean finished) {
        rescheduleVisiblePage(positionUs, nowMs, finishing);
        boolean settled = shouldShowDraft(nowMs);
        if (updateType != AudioTranslationProtocol.Type.UPDATE) enqueuePages(finished || updateType == AudioTranslationProtocol.Type.FINAL);
        Page draft = settled ? draftPage() : null;
        updateVisibleDraft(draft, positionUs, nowMs, finishing);
        if (visible != null && nowMs - visibleSinceMs < visible.readingTimeMs()) return visible.text();
        if (!finishing) skipStalePage(positionUs, nowMs);
        Page next = waiting.peek();
        if (next != null && isDue(next, positionUs, nowMs, finishing)) show(waiting.remove(), nowMs);
        else if (next == null && draft != null && !draft.hasSameText(lastShownDraft) && isDue(draft, positionUs, nowMs, finishing)) show(draft, nowMs);
        return visible == null ? "" : visible.text();
    }

    private void rescheduleVisiblePage(long positionUs, long nowMs, boolean finishing) {
        if (visible == null) return;
        if (nowMs - visibleSinceMs >= MAX_VISIBLE_MS) {
            visible = null;
        } else if (visibleOffsetMs != offsetMs) {
            visibleOffsetMs = offsetMs;
            if (!isDue(visible, positionUs, nowMs, finishing)) {
                if (visible.draft()) lastShownDraft = null;
                else waiting.addFirst(visible);
                visible = null;
            }
        }
    }

    private void updateVisibleDraft(@Nullable Page draft, long positionUs, long nowMs, boolean finishing) {
        if (visible == null || !visible.draft()) return;
        Page next = waiting.peek();
        if (visible.isSameSlot(next) && isDue(next, positionUs, nowMs, finishing)) {
            Page confirmed = waiting.remove();
            if (confirmed.hasSameText(visible)) visible = confirmed;
            else show(confirmed, nowMs);
        } else if (draft != null && visible.isSameSlot(draft) && !draft.hasSameText(visible) && isDue(draft, positionUs, nowMs, finishing)) {
            visible = draft;
            markDraftShown(draft, nowMs);
        }
    }

    private void show(Page page, long nowMs) {
        visible = page;
        visibleSinceMs = nowMs;
        visibleOffsetMs = offsetMs;
        if (page.draft()) markDraftShown(page, nowMs);
    }

    private void markDraftShown(Page draft, long nowMs) {
        lastShownDraft = draft;
        draftStartedAtMs = nowMs;
    }

    private boolean shouldShowDraft(long nowMs) {
        return nowMs - changedAtMs >= SETTLE_MS || nowMs - draftStartedAtMs >= MAX_DRAFT_MS;
    }

    @Nullable
    private Page draftPage() {
        int length = segment.codePointCount(0, segment.length());
        if (consumed >= length) return null;
        int start = segment.offsetByCodePoints(0, consumed);
        String text = segment.substring(start).strip();
        return hasWords(text) ? new Page(text, sourcePositionUs, changedAtMs, segmentId, consumed, true) : null;
    }

    private void skipStalePage(long positionUs, long nowMs) {
        if (waiting.size() < 2) return;
        Page first = waiting.getFirst();
        if (timeSinceDueMs(first, positionUs, nowMs) < MAX_PENDING_LAG_MS) return;
        if (waiting.stream().skip(1).anyMatch(next -> next.isNewerThan(first) && isDue(next, positionUs, nowMs, false))) waiting.removeFirst();
    }

    private boolean isDue(Page page, long positionUs, long nowMs, boolean finishing) {
        return finishing && offsetMs <= 0 || timeSinceDueMs(page, positionUs, nowMs) >= 0;
    }

    private long timeSinceDueMs(Page page, long positionUs, long nowMs) {
        if (page.positionUs() == C.TIME_UNSET) return nowMs - page.arrivedAtMs() - Math.max(0, offsetMs);
        return Math.floorDiv(positionUs - page.positionUs(), 1_000) - offsetMs;
    }

    private void updateWaitingPosition(long positionUs) {
        int pending = waiting.size();
        for (int i = 0; i < pending; i++) {
            Page page = waiting.removeFirst();
            waiting.addLast(page.segmentId() == segmentId ? page.atPosition(positionUs) : page);
        }
    }

    private void enqueuePages(boolean flushDraft) {
        int length = segment.codePointCount(0, segment.length());
        if (consumed >= length) return;
        int start = segment.offsetByCodePoints(0, consumed);
        while (start < segment.length()) {
            int end = pageEnd(start, length - consumed, flushDraft);
            if (end == start) return;
            String text = segment.substring(start, end).strip();
            if (hasWords(text)) enqueue(new Page(text, sourcePositionUs, changedAtMs, segmentId, consumed, false));
            consumed += segment.codePointCount(start, end);
            draftStartedAtMs = changedAtMs;
            start = end;
        }
    }

    private int pageEnd(int start, int remaining, boolean flushDraft) {
        int limit = segment.offsetByCodePoints(start, Math.min(remaining, MAX_PAGE_LENGTH));
        int breakAt = start;
        int points = 0;
        for (int i = start; i < limit; ) {
            int character = segment.codePointAt(i);
            i += Character.charCount(character);
            points++;
            if ("。！？!?；;".indexOf(character) >= 0) return i;
            if (points >= 8 && ("，、,:：".indexOf(character) >= 0 || Character.isWhitespace(character))) breakAt = i;
        }
        if (remaining >= MAX_PAGE_LENGTH) return breakAt > start ? breakAt : limit;
        return flushDraft ? limit : start;
    }

    private void enqueue(Page page) {
        Page last = waiting.peekLast();
        if (last == null) last = visible;
        if (last != null && !last.draft() && last.hasSameText(page)) return;
        int limit = offsetMs > 0 ? MAX_DELAYED_PAGES : MAX_WAITING_PAGES;
        while (waiting.size() >= limit) waiting.remove();
        waiting.add(page);
    }

    private static boolean hasWords(String text) {
        return text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private record Page(String text, long positionUs, long arrivedAtMs, long segmentId, int start, boolean draft) {

        private Page atPosition(long positionUs) {
            return this.positionUs == positionUs ? this : new Page(text, positionUs, arrivedAtMs, segmentId, start, draft);
        }

        private boolean isSameSlot(@Nullable Page page) {
            return page != null && segmentId == page.segmentId() && start == page.start();
        }

        private boolean hasSameText(@Nullable Page page) {
            return isSameSlot(page) && text.equals(page.text());
        }

        private boolean isNewerThan(Page previous) {
            if (positionUs != C.TIME_UNSET && previous.positionUs != C.TIME_UNSET) return positionUs > previous.positionUs;
            return arrivedAtMs > previous.arrivedAtMs;
        }

        private long readingTimeMs() {
            return Math.max(MIN_READING_MS, text.codePointCount(0, text.length()) * READING_MS_PER_CHARACTER);
        }
    }
}
