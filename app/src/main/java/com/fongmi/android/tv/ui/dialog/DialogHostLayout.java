package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.view.View;

import java.util.function.Consumer;

final class DialogHostLayout implements View.OnLayoutChangeListener {

    private final Consumer<View> resize;
    private View host;

    DialogHostLayout(Consumer<View> resize) {
        this.resize = resize;
    }

    void start(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        if (host != decor) {
            stop();
            host = decor;
            host.addOnLayoutChangeListener(this);
        }
        update();
    }

    void stop() {
        if (host != null) host.removeOnLayoutChangeListener(this);
        host = null;
    }

    void update() {
        if (host != null && host.getWidth() > 0 && host.getHeight() > 0) resize.accept(host);
    }

    @Override
    public void onLayoutChange(View view, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) update();
    }
}
