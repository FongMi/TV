package com.fongmi.android.tv.player.subtitle;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.text.DefaultSubtitleContentLoader;
import androidx.media3.mpvplayer.MpvSubtitleContentLoader;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.exo.ExoUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.UriUtil;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Set;
import java.util.function.UnaryOperator;

import okhttp3.Call;

public final class SubtitleFileContent implements MpvSubtitleContentLoader {

    private static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
    private static final Set<String> SUPPORTED_SCHEMES = Set.of("file", "content", "http", "https");

    @Override
    public SubtitleContent load(MediaItem item, Uri uri, Format format) throws IOException {
        return load(item, uri, format, UnaryOperator.identity());
    }

    SubtitleContent load(MediaItem item, Uri uri, Format format, UnaryOperator<Call.Factory> wrapCalls) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        if (!supports(uri)) return SubtitleContent.UNSUPPORTED;
        return new DefaultSubtitleContentLoader(getDataSourceFactory(item, wrapCalls)).load(item, uri, format);
    }

    byte[] read(MediaItem item, Uri uri, TranslationCancellation cancellation) throws IOException {
        if (!supports(uri)) throw new IOException("Unsupported subtitle URI");
        DataSource file = getDataSourceFactory(item, calls -> request -> cancellation.track(calls.newCall(request))).createDataSource();
        try (Closeable ignored = file::close) {
            cancellation.check();
            long length = file.open(new DataSpec.Builder().setUri(uri).build());
            if (length > MAX_FILE_BYTES) throw new IOException("Subtitle file is too large");
            return readSubtitle(file, length, cancellation);
        }
    }

    private static byte[] readSubtitle(DataSource file, long length, TranslationCancellation cancellation) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = file.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
            cancellation.check();
            if (output.size() + count > MAX_FILE_BYTES) throw new IOException("Subtitle file is too large");
            output.write(buffer, 0, count);
        }
        if (length != C.LENGTH_UNSET && output.size() != length) throw new IOException("Subtitle file ended before its declared length");
        return output.toByteArray();
    }

    static boolean supports(Uri uri) {
        return SUPPORTED_SCHEMES.contains(UriUtil.scheme(uri));
    }

    private static DataSource.Factory getDataSourceFactory(MediaItem item, UnaryOperator<Call.Factory> wrapCalls) {
        Call.Factory calls = wrapCalls.apply(OkHttp.player(ExoUtil.extractAuth(item)));
        return new DefaultDataSource.Factory(App.get(), new OkHttpDataSource.Factory(calls).setDefaultRequestProperties(ExoUtil.extractHeaders(item)));
    }
}
