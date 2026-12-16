package com.fongmi.android.tv.player.media;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.media3.common.util.BitmapLoader;
import androidx.media3.datasource.DataSourceBitmapLoader;
import androidx.media3.datasource.okhttp.OkHttpBitmapLoader;
import androidx.media3.session.MediaSession;

import com.bumptech.glide.load.model.GlideUrl;
import com.fongmi.android.tv.utils.ImgUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.UriUtil;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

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
            if (ContentResolver.SCHEME_ANDROID_RESOURCE.equals(uri.getScheme()) && context.getPackageName().equals(uri.getAuthority())) return decoder.loadResourceBitmap(context, uri);
            Object model = ImgUtil.getUrl(uri.toString());
            if (!(model instanceof GlideUrl url)) return decoder.loadBitmap(uri);
            String scheme = UriUtil.scheme(url.toStringUrl());
            if (!"http".equals(scheme) && !"https".equals(scheme)) return decoder.loadBitmap(uri);
            return http.loadBitmap(OkHttp.newCall(url.toStringUrl(), url.getHeaders()));
        } catch (RuntimeException error) {
            return Futures.immediateFailedFuture(error);
        }
    }
}
