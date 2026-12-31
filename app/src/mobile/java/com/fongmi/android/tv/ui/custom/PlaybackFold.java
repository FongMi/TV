package com.fongmi.android.tv.ui.custom;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;
import androidx.media3.common.VideoSize;
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter;
import androidx.window.layout.DisplayFeature;
import androidx.window.layout.FoldingFeature;
import androidx.window.layout.WindowInfoTracker;
import androidx.window.layout.WindowLayoutInfo;

import com.fongmi.android.tv.utils.ResUtil;

public final class PlaybackFold {

    private static final float DEFAULT_VIDEO_RATIO = 16f / 9;

    private final Activity activity;
    private final View root;
    private final Runnable onLayout;
    private final WindowInfoTrackerCallbackAdapter tracker;
    private final Consumer<WindowLayoutInfo> listener = this::onWindowLayout;
    private final Rect pictureInsets = new Rect();
    private final Rect controlInsets = new Rect();
    private final int[] location = new int[2];
    private FoldingFeature fold;
    private boolean layoutKnown;
    private float videoRatio = DEFAULT_VIDEO_RATIO;

    public PlaybackFold(Activity activity, View root, Runnable onLayout) {
        this.activity = activity;
        this.root = root;
        this.onLayout = onLayout;
        tracker = new WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(activity));
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) view.post(this::update);
        });
    }

    public static boolean isWide(Configuration config) {
        return config.screenWidthDp >= 600 && config.screenHeightDp >= 480;
    }

    public void start() {
        tracker.addWindowLayoutInfoListener(activity, ContextCompat.getMainExecutor(activity), listener);
    }

    public void stop() {
        tracker.removeWindowLayoutInfoListener(listener);
        layoutKnown = false;
    }

    public void setVideoSize(VideoSize size) {
        float ratio = size.width > 0 && size.height > 0 ? size.width * size.pixelWidthHeightRatio / size.height : DEFAULT_VIDEO_RATIO;
        if (videoRatio == ratio) return;
        videoRatio = ratio;
        if (isBook()) update();
    }

    private void onWindowLayout(WindowLayoutInfo info) {
        layoutKnown = true;
        fold = null;
        for (DisplayFeature feature : info.getDisplayFeatures()) {
            if (feature instanceof FoldingFeature candidate && candidate.isSeparating()) {
                fold = candidate;
                break;
            }
        }
        update();
    }

    public void update() {
        pictureInsets.setEmpty();
        controlInsets.setEmpty();
        if (hasFold()) split();
        onLayout.run();
    }

    public boolean hasFold() {
        return fold != null && !activity.isInPictureInPictureMode();
    }

    public boolean isLayoutKnown() {
        return layoutKnown;
    }

    public void layoutPanes(View picture, View controls) {
        place(picture, pictureInsets);
        place(controls, controlInsets);
    }

    public void layoutOverlay(PlaybackControlsLayout controls, boolean fullscreen) {
        if (fullscreen && isBook()) controls.setHinge(true, root.getWidth() - pictureInsets.right, controlInsets.left);
        else if (fullscreen && isSplit()) controls.setHinge(false, root.getHeight() - pictureInsets.bottom, controlInsets.top);
        else controls.setHinge(false, 0, 0);
    }

    private void split() {
        root.getLocationInWindow(location);
        Rect bounds = new Rect(fold.getBounds());
        bounds.offset(-location[0], -location[1]);
        int width = root.getWidth();
        int height = root.getHeight();
        int minPane = ResUtil.dp2px(activity, 240);
        if (fold.getOrientation() == FoldingFeature.Orientation.HORIZONTAL) {
            if (bounds.left > 0 || bounds.right < width || bounds.top < minPane || height - bounds.bottom < minPane) return;
            pictureInsets.bottom = height - bounds.top;
            controlInsets.top = bounds.bottom;
        } else {
            if (bounds.top > 0 || bounds.bottom < height || bounds.left < minPane || width - bounds.right < minPane) return;
            int previewHeight = Math.max(1, Math.round(bounds.left / videoRatio));
            pictureInsets.right = width - bounds.left;
            pictureInsets.bottom = Math.max(0, height - previewHeight);
            controlInsets.left = bounds.right;
        }
    }

    public boolean isSplit() {
        return controlInsets.left > 0 || controlInsets.top > 0;
    }

    public int getControlsWidth() {
        return root.getWidth() - controlInsets.left;
    }

    public boolean isBook() {
        return controlInsets.left > 0;
    }

    private void place(View view, Rect insets) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (params.leftMargin == insets.left && params.topMargin == insets.top && params.rightMargin == insets.right && params.bottomMargin == insets.bottom) return;
        params.gravity = Gravity.TOP | Gravity.START;
        params.setMargins(insets.left, insets.top, insets.right, insets.bottom);
        view.setLayoutParams(params);
    }
}
