package com.fongmi.android.tv.player.exo;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

import com.fongmi.android.tv.player.extractor.SabrSource;
import com.github.catvod.net.OkHttp;

import java.io.EOFException;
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
    private final TrackSource sabr;
    private DataSource current;

    static Factory wrap(Factory upstream, SabrSource source) {
        SabrLoader loader = new SabrLoader(source, OkHttp.player());
        return () -> new SabrDataSource(upstream.createDataSource(), loader);
    }

    SabrDataSource(DataSource upstream, SabrLoader loader) {
        this.upstream = upstream;
        this.sabr = new TrackSource(loader);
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

    private static final class TrackSource extends BaseDataSource {

        private final SabrLoader loader;
        private Uri uri;
        private SabrLoader.Track track;
        private SabrLoader.Chunk chunk;
        private long position;
        private long remaining;

        private TrackSource(SabrLoader loader) {
            super(true);
            this.loader = loader;
        }

        @Override
        public long open(@NonNull DataSpec spec) throws IOException {
            transferInitializing(spec);
            track = loader.open(spec.uri);
            position = spec.position;
            remaining = track.length() - position;
            if (remaining < 0) throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
            if (spec.length != C.LENGTH_UNSET) remaining = Math.min(remaining, spec.length);
            uri = spec.uri;
            transferStarted(spec);
            return spec.length == C.LENGTH_UNSET ? remaining : spec.length;
        }

        @Override
        public int read(@NonNull byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (remaining == 0) return C.RESULT_END_OF_INPUT;
            if (chunk == null || position >= chunk.offset() + chunk.data().length) chunk = loader.chunk(track, position);
            else loader.checkVerification();
            int start = (int) (position - chunk.offset());
            if (start < 0 || start >= chunk.data().length) throw new EOFException("Invalid SABR segment offset");
            int count = (int) Math.min(remaining, Math.min(length, chunk.data().length - start));
            System.arraycopy(chunk.data(), start, buffer, offset, count);
            position += count;
            remaining -= count;
            bytesTransferred(count);
            return count;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return uri;
        }

        @Override
        public void close() {
            track = null;
            chunk = null;
            if (uri == null) return;
            uri = null;
            transferEnded();
        }
    }
}
