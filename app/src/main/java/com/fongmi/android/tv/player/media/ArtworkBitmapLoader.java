package com.fongmi.android.tv.player.media;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.media3.common.util.BitmapLoader;
import androidx.media3.datasource.DataSourceBitmapLoader;
import com.fongmi.android.tv.player.media.OkHttpBitmapLoader;
import androidx.media3.session.MediaSession;

import com.bumptech.glide.load.model.GlideUrl;
import com.fongmi.android.tv.utils.ImgUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Task;
import com.github.catvod.utils.UriUtil;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.Objects;

public final class ArtworkBitmapLoader implements BitmapLoader {

    private static final int MAX_ARTWORK_BYTES = 16 * 1024 * 1024;

    private final DataSourceBitmapLoader decoder;
    private final OkHttpBitmapLoader http;
    private final Context context;

    public ArtworkBitmapLoader(Context context) {
        this.context = context.getApplicationContext();
        decoder = new DataSourceBitmapLoader.Builder(context).setMaximumOutputDimension(MediaSession.getBitmapDimensionLimit(context) * 2 - 1).build();
        http = new OkHttpBitmapLoader(decoder, MAX_ARTWORK_BYTES);
    }

    @Override
    public boolean supportsMimeType(@NonNull String mimeType) {
        return decoder.supportsMimeType(mimeType);
    }

    @NonNull
    @Override
    public ListenableFuture<Bitmap> decodeBitmap(@NonNull byte[] data) {
        return decoder.decodeBitmap(data);
    }

    @NonNull
    @Override
    public ListenableFuture<Bitmap> loadBitmap(@NonNull Uri uri) {
        try {
            if (ContentResolver.SCHEME_ANDROID_RESOURCE.equals(uri.getScheme()) && context.getPackageName().equals(uri.getAuthority())) return Task.executor().submit(() -> loadResource(uri));
            Object model = ImgUtil.getUrl(uri.toString());
            if (!(model instanceof GlideUrl url)) return decoder.loadBitmap(uri);
            String scheme = UriUtil.scheme(url.toStringUrl());
            if (!"http".equals(scheme) && !"https".equals(scheme)) return decoder.loadBitmap(uri);
            return http.loadBitmap(OkHttp.newCall(url.toStringUrl(), url.getHeaders()));
        } catch (RuntimeException error) {
            return Futures.immediateFailedFuture(error);
        }
    }

    private Bitmap loadResource(Uri uri) {
        List<String> path = uri.getPathSegments();
        int id = path.size() == 1 ? Integer.parseInt(path.get(0)) : context.getResources().getIdentifier(path.get(1), path.get(0), uri.getAuthority());
        Drawable drawable = Objects.requireNonNull(context.getDrawable(id));
        int width = Math.max(1, drawable.getIntrinsicWidth());
        int height = Math.max(1, drawable.getIntrinsicHeight());
        float scale = Math.min(1, (MediaSession.getBitmapDimensionLimit(context) * 2 - 1f) / Math.max(width, height));
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
        drawable.draw(new Canvas(bitmap));
        return bitmap;
    }
}
