package com.fongmi.android.tv.player.exo;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.IndexedDataSource;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

import com.fongmi.android.tv.player.extractor.SabrSource;
import com.github.catvod.net.OkHttp;

import java.io.IOException;
import java.util.List;
import java.util.Map;

final class SabrDataSource implements DataSource {

    static final DefaultLoadErrorHandlingPolicy LOAD_POLICY = new DefaultLoadErrorHandlingPolicy() {
        @Override
        public long getRetryDelayMsFor(@NonNull LoadErrorInfo info) {
            if (SabrSource.verificationError(info.exception) != null) return C.TIME_UNSET;
            return super.getRetryDelayMsFor(info);
        }
    };

    private final DataSource upstream;
    private final DataSource sabr;
    private DataSource current;

    static Factory wrap(Factory upstream, SabrSource source) {
        SabrLoader loader = new SabrLoader(source, OkHttp.player());
        return () -> new SabrDataSource(upstream.createDataSource(), loader);
    }

    SabrDataSource(DataSource upstream, SabrLoader loader) {
        this.upstream = upstream;
        this.sabr = new IndexedDataSource(loader::openReader, true);
    }

    @Override
    public void addTransferListener(@NonNull TransferListener listener) {
        upstream.addTransferListener(listener);
        sabr.addTransferListener(listener);
    }

    @Override
    public long open(@NonNull DataSpec spec) throws IOException {
        current = "sabr".equals(spec.uri.getScheme()) ? sabr : upstream;
        return current.open(spec);
    }

    @Override
    public int read(@NonNull byte[] buffer, int offset, int length) throws IOException {
        return current.read(buffer, offset, length);
    }

    @Nullable
    @Override
    public Uri getUri() {
        return current == null ? null : current.getUri();
    }

    @NonNull
    @Override
    public Map<String, List<String>> getResponseHeaders() {
        return current == null ? Map.of() : current.getResponseHeaders();
    }

    @Override
    public void close() throws IOException {
        DataSource source = current;
        current = null;
        if (source != null) source.close();
    }
}
