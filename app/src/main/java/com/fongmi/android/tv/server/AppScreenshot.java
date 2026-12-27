package com.fongmi.android.tv.server;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;
import androidx.media3.exoplayer.ExoPlayer;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class AppScreenshot {

    private static final Executor COPY_EXECUTOR = Executors.newSingleThreadExecutor(task -> new Thread(task, "AppScreenshot"));

    private final Activity activity;
    private final View decor;
    private final int width;
    private final int height;
    private final CompletableFuture<Bitmap> result;
    private final Runnable onFinished;
    private final Executor copyExecutor;
    private final List<Frame> frames;
    private int nextFrame;

    private AppScreenshot(Activity activity, CompletableFuture<Bitmap> result, Runnable onFinished, Executor copyExecutor) {
        this.activity = activity;
        this.result = result;
        this.onFinished = onFinished;
        this.copyExecutor = copyExecutor;
        decor = activity.getWindow().getDecorView();
        width = decor.getWidth();
        height = decor.getHeight();
        frames = new ArrayList<>();
    }

    public static void capture(CompletableFuture<Bitmap> result, Runnable onFinished) {
        capture(result, onFinished, COPY_EXECUTOR);
    }

    static void capture(CompletableFuture<Bitmap> result, Runnable onFinished, Executor copyExecutor) {
        if (result.isDone()) {
            onFinished.run();
            return;
        }
        try {
            Activity activity = App.activity();
            if (activity == null) throw new IllegalStateException("Open TV before taking a screenshot");
            new AppScreenshot(activity, result, onFinished, copyExecutor).start();
        } catch (RuntimeException e) {
            result.completeExceptionally(e);
            onFinished.run();
        }
    }

    private void start() {
        collectFrames(decor, new Rect());
        copyFrames();
    }

    private void collectFrames(View view, Rect visible) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0) return;
        if (needsFrameCopy(view) && view.getWidth() > 0 && view.getHeight() > 0 && view.getGlobalVisibleRect(visible)) frames.add(new Frame(view));
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectFrames(group.getChildAt(i), visible);
        }
    }

    private boolean needsFrameCopy(View view) {
        return view instanceof SurfaceView || Build.VERSION.SDK_INT < Build.VERSION_CODES.O && view instanceof TextureView;
    }

    private boolean isForegroundWindow() {
        return activity == App.activity() && !activity.isFinishing() && !activity.isDestroyed() && decor.isAttachedToWindow() && decor.hasWindowFocus();
    }

    private void checkWindow() {
        if (!isForegroundWindow()) throw new IllegalStateException("Open TV before taking a screenshot");
        if ((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0) throw new SecurityException("Screenshot window is protected");
        if (width <= 0 || height <= 0 || width != decor.getWidth() || height != decor.getHeight()) throw new IllegalStateException("Screenshot window is not ready");
    }

    private void copyFrames() {
        if (result.isDone()) {
            releaseFrames();
            onFinished.run();
            return;
        }
        try {
            checkWindow();
            if (requestNextSurface()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) copyWindow();
            else complete(drawLegacyWindow());
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    private boolean requestNextSurface() throws IOException {
        while (nextFrame < frames.size()) {
            Frame frame = frames.get(nextFrame++);
            frame.checkView(decor);
            if (frame.view instanceof SurfaceView surface) {
                copySurface(frame, surface);
                return true;
            }
            frame.copyTexture();
        }
        return false;
    }

    private void copySurface(Frame frame, SurfaceView surface) {
        frame.bitmap = newBitmap(surface.getWidth(), surface.getHeight());
        Handler handler = decor.getHandler();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && copyRetainedFrame(frame, surface, handler)) return;
        Surface source = surface.getHolder().getSurface();
        copyExecutor.execute(() -> requestSurfaceCopy(source, frame.bitmap, handler));
    }

    private void requestSurfaceCopy(Surface surface, Bitmap bitmap, Handler handler) {
        if (result.isDone()) {
            App.post(this::copyFrames);
            return;
        }
        try {
            PixelCopy.request(surface, bitmap, this::onSurfaceCopied, handler);
        } catch (RuntimeException e) {
            App.post(() -> fail(e));
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private boolean copyRetainedFrame(Frame frame, SurfaceView surface, Handler handler) {
        if (!(activity instanceof PlaybackActivity playback) || playback.getPlaybackPlayerView().getVideoSurfaceView() != surface) return false;
        PlaybackService service = Server.get().getService();
        if (service == null || !(service.player().getVideoSettingEventSource() instanceof ExoPlayer player)) return false;
        return player.copyRetainedVideoFrame(surface, frame.bitmap, this::onSurfaceCopied, handler);
    }

    private void onSurfaceCopied(int status) {
        if (status == PixelCopy.SUCCESS) copyFrames();
        else fail(copyError("surface", status));
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private void copyWindow() {
        Bitmap bitmap = newBitmap(width, height);
        Window window = activity.getWindow();
        Handler handler = decor.getHandler();
        copyExecutor.execute(() -> requestWindowCopy(window, bitmap, handler));
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private void requestWindowCopy(Window window, Bitmap bitmap, Handler handler) {
        if (result.isDone()) {
            bitmap.recycle();
            App.post(this::copyFrames);
            return;
        }
        try {
            PixelCopy.request(window, bitmap, status -> onWindowCopied(bitmap, status), handler);
        } catch (RuntimeException e) {
            bitmap.recycle();
            App.post(() -> fail(e));
        }
    }

    private void onWindowCopied(Bitmap bitmap, int status) {
        try {
            if (status != PixelCopy.SUCCESS) throw copyError("window", status);
            if (!result.isDone()) drawBehindWindow(bitmap);
        } catch (IOException | RuntimeException e) {
            bitmap.recycle();
            fail(e);
            return;
        }
        complete(bitmap);
    }

    private void drawBehindWindow(Bitmap bitmap) throws IOException {
        checkWindow();
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OVER));
        Rect visible = new Rect();
        for (int i = frames.size() - 1; i >= 0; i--) drawFrame(canvas, paint, visible, frames.get(i));
        canvas.drawColor(Color.BLACK, PorterDuff.Mode.DST_OVER);
    }

    private void drawFrame(Canvas canvas, Paint paint, Rect visible, Frame frame) throws IOException {
        frame.checkView(decor);
        if (!frame.view.getGlobalVisibleRect(visible)) return;
        int save = canvas.save();
        canvas.clipRect(visible);
        transformToView(canvas, frame.view);
        frame.draw(canvas, paint);
        canvas.restoreToCount(save);
    }

    private void transformToView(Canvas canvas, View view) {
        if (view == decor) return;
        View parent = (View) view.getParent();
        transformToView(canvas, parent);
        canvas.translate(view.getLeft() - parent.getScrollX(), view.getTop() - parent.getScrollY());
        canvas.concat(view.getMatrix());
    }

    private Bitmap drawLegacyWindow() throws IOException {
        List<FrameView> views = new ArrayList<>();
        Bitmap bitmap = newBitmap(width, height);
        try {
            for (Frame frame : frames) {
                frame.checkView(decor);
                FrameView view = new FrameView(frame);
                views.add(view);
                view.attach();
            }
            Canvas canvas = new Canvas(bitmap);
            decor.draw(canvas);
            canvas.drawColor(Color.BLACK, PorterDuff.Mode.DST_OVER);
            return bitmap;
        } catch (IOException | RuntimeException e) {
            bitmap.recycle();
            throw e;
        } finally {
            for (FrameView view : views) view.detach();
        }
    }

    private void complete(Bitmap bitmap) {
        releaseFrames();
        if (!result.complete(bitmap)) bitmap.recycle();
        onFinished.run();
    }

    private void fail(Exception error) {
        releaseFrames();
        result.completeExceptionally(error);
        onFinished.run();
    }

    private void releaseFrames() {
        for (Frame frame : frames) if (frame.bitmap != null) frame.bitmap.recycle();
    }

    private static Bitmap newBitmap(int width, int height) {
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    }

    private static IOException copyError(String source, int status) {
        return new IOException("Screenshot " + source + " copy failed (" + status + ")");
    }

    private static final class Frame {

        private final View view;
        private final Rect bounds;
        private Bitmap bitmap;

        private Frame(View view) {
            this.view = view;
            bounds = new Rect(0, 0, view.getWidth(), view.getHeight());
        }

        private void checkView(View decor) throws IOException {
            if (view.getRootView() != decor || !view.isShown() || view.getWidth() != bounds.width() || view.getHeight() != bounds.height()) throw new IOException("Screenshot surface changed");
        }

        private void copyTexture() throws IOException {
            bitmap = ((TextureView) view).getBitmap();
            if (bitmap == null) throw new IOException("Screenshot texture is not ready");
        }

        private void draw(Canvas canvas, Paint paint) {
            canvas.drawBitmap(bitmap, null, bounds, paint);
        }
    }

    private static final class FrameView extends View {

        private final Frame frame;
        private final ViewGroup parent;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

        private FrameView(Frame frame) {
            super(frame.view.getContext());
            this.frame = frame;
            parent = (ViewGroup) frame.view.getParent();
        }

        private void attach() {
            View source = frame.view;
            copyAppearance(source);
            parent.addView(this, parent.indexOfChild(source) + 1);
            layout(source.getLeft(), source.getTop(), source.getRight(), source.getBottom());
        }

        private void copyAppearance(View source) {
            setAlpha(source.getAlpha());
            setPivotX(source.getPivotX());
            setPivotY(source.getPivotY());
            setScaleX(source.getScaleX());
            setScaleY(source.getScaleY());
            setTranslationX(source.getTranslationX());
            setTranslationY(source.getTranslationY());
            setRotation(source.getRotation());
            setZ(source.getZ());
            setClipBounds(source.getClipBounds());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private void detach() {
            if (getParent() == parent) parent.removeView(this);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            frame.draw(canvas, paint);
        }
    }
}
