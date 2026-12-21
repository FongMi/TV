package com.fongmi.android.tv.utils;

import android.util.LongSparseArray;
import android.view.KeyEvent;

public final class PlaybackKeyEvents {

    private final LongSparseArray<Long> downTimes = new LongSparseArray<>();

    public KeyEvent pairRelease(KeyEvent event) {
        if (!KeyUtil.isEnterKey(event) && !KeyUtil.isLeftKey(event) && !KeyUtil.isRightKey(event)) return event;
        long key = ((long) event.getDeviceId() << Integer.SIZE) | event.getKeyCode();
        Long downTime = downTimes.get(key);
        if (KeyUtil.isActionDown(event)) {
            if (event.getRepeatCount() == 0) downTimes.put(key, event.getDownTime());
            else if (downTime != null && event.getDownTime() > downTime) downTimes.remove(key);
            return event;
        }
        if (!KeyUtil.isActionUp(event) || downTime == null || event.getDownTime() < downTime) return event;
        downTimes.remove(key);
        if (event.getDownTime() == downTime) return event;
        return new KeyEvent(downTime, event.getEventTime(), event.getAction(), event.getKeyCode(), event.getRepeatCount(), event.getMetaState(), event.getDeviceId(), event.getScanCode(), event.getFlags(), event.getSource());
    }

    public void reset() {
        downTimes.clear();
    }
}
