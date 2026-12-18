package com.fongmi.android.tv.service;

import android.app.Activity;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.view.WindowManager;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.server.ScreenshotSession;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.crawler.SpiderDebug;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class ScreenshotService extends Service {

    private static final String EXTRA_CODE = "code";
    private static final String EXTRA_CONSENT = "consent";
    private static final String STOP = "stop";
    private static final int ID = 9531;
    private static final int RGBA_PIXEL_BYTES = 4;

    private HandlerThread thread;
    private Handler handler;
    private ScreenshotSession session;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image image;
    private boolean visible = true;

    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            session.stop();
        }

        @Override
        public void onCapturedContentResize(int width, int height) {
            resize(width, height);
        }

        @Override
        public void onCapturedContentVisibilityChanged(boolean isVisible) {
            visible = isVisible;
            if (!visible) closeImage();
        }
    };

    public static void start(Context context, String code, Intent consent) {
        ContextCompat.startForegroundService(context, new Intent(context, ScreenshotService.class).putExtra(EXTRA_CODE, code).putExtra(EXTRA_CONSENT, consent));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("Screenshot");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            if (session != null) session.stop();
            stopSelf();
        } else if (session == null) {
            startSession(intent);
        }
        return START_NOT_STICKY;
    }

    private void startSession(Intent intent) {
        session = ScreenshotSession.find(intent.getStringExtra(EXTRA_CODE));
        if (session == null || !session.attach(this)) {
            stopSelf();
            return;
        }
        try {
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0;
            ServiceCompat.startForeground(this, ID, notification(), type);
            Intent consent = intent.getParcelableExtra(EXTRA_CONSENT);
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, consent);
            projection.registerCallback(callback, handler);
            Point size = captureSize();
            handler.post(() -> startCapture(size));
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private Notification notification() {
        PendingIntent stop = PendingIntent.getService(this, ID, new Intent(this, ScreenshotService.class).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, Notify.DEFAULT).setSmallIcon(R.drawable.ic_notification).setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.screenshot_sharing)).setOngoing(true).setOnlyAlertOnce(true).addAction(0, getString(R.string.play_stop), stop).build();
    }

    private Point captureSize() {
        WindowManager manager = getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect bounds = manager.getMaximumWindowMetrics().getBounds();
            return new Point(bounds.width(), bounds.height());
        }
        Point size = new Point();
        manager.getDefaultDisplay().getRealSize(size);
        return size;
    }

    private void startCapture(Point size) {
        try {
            if (!session.isOpen()) return;
            createReader(size.x, size.y);
            display = projection.createVirtualDisplay("TV Screenshot", size.x, size.y, getResources().getConfiguration().densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
            if (!session.activate()) stopCapture();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void createReader(int width, int height) {
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(this::onImage, handler);
    }

    private void onImage(ImageReader source) {
        if (reader != source) return;
        try {
            Image next = source.acquireLatestImage();
            if (next == null) return;
            closeImage();
            if (visible) image = next;
            else next.close();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void resize(int width, int height) {
        if (display == null || reader == null || reader.getWidth() == width && reader.getHeight() == height) return;
        try {
            display.setSurface(null);
            closeReader();
            createReader(width, height);
            display.resize(width, height, getResources().getConfiguration().densityDpi);
            display.setSurface(reader.getSurface());
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return;
        Point size = captureSize();
        handler.post(() -> resize(size.x, size.y));
    }

    public byte[] capture() throws InterruptedException, ExecutionException, TimeoutException {
        FutureTask<byte[]> task = new FutureTask<>(this::encodeImage);
        if (!handler.post(task)) throw new IllegalStateException("Screenshot service stopped");
        try {
            return task.get(2, TimeUnit.SECONDS);
        } finally {
            task.cancel(false);
            handler.removeCallbacks(task);
        }
    }

    private byte[] encodeImage() throws IOException {
        if (reader != null) onImage(reader);
        if (!session.isOpen() || image == null) return null;
        Bitmap bitmap = copyImage(image);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("PNG encoding failed");
            return output.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }

    static Bitmap copyImage(Image image) {
        Rect crop = image.getCropRect();
        ByteBuffer pixels = imagePixels(image.getPlanes()[0], crop);
        Bitmap bitmap = Bitmap.createBitmap(crop.width(), crop.height(), Bitmap.Config.ARGB_8888);
        try {
            bitmap.copyPixelsFromBuffer(pixels);
            return bitmap;
        } catch (RuntimeException e) {
            bitmap.recycle();
            throw e;
        }
    }

    private static ByteBuffer imagePixels(Image.Plane plane, Rect crop) {
        if (plane.getPixelStride() != RGBA_PIXEL_BYTES) throw new IllegalArgumentException("RGBA pixels required");
        ByteBuffer source = plane.getBuffer().duplicate();
        int rowStride = plane.getRowStride();
        int rowBytes = crop.width() * RGBA_PIXEL_BYTES;
        int start = source.position() + crop.top * rowStride + crop.left * RGBA_PIXEL_BYTES;
        source.position(start);
        if (rowStride == rowBytes) return source;
        ByteBuffer pixels = ByteBuffer.allocate(rowBytes * crop.height());
        for (int row = 0; row < crop.height(); row++) {
            ByteBuffer line = source.duplicate();
            line.position(start + row * rowStride);
            line.limit(line.position() + rowBytes);
            pixels.put(line);
        }
        pixels.rewind();
        return pixels;
    }

    private void fail(RuntimeException error) {
        SpiderDebug.log(error);
        session.fail(error);
    }

    public void stopCapture() {
        App.post(this::stopSelf);
    }

    private void closeImage() {
        if (image != null) image.close();
        image = null;
    }

    private void closeReader() {
        closeImage();
        if (reader != null) reader.close();
        reader = null;
    }

    private void releaseCapture() {
        try {
            if (display != null) display.release();
        } finally {
            display = null;
            try {
                closeReader();
            } finally {
                closeProjection();
            }
        }
    }

    private void closeProjection() {
        if (projection == null) return;
        projection.unregisterCallback(callback);
        projection.stop();
        projection = null;
    }

    private void finishCapture() {
        try {
            releaseCapture();
        } finally {
            if (session != null) session.detach(this);
        }
    }

    @Override
    public void onDestroy() {
        if (session != null) session.stop();
        handler.post(this::finishCapture);
        thread.quitSafely();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
