package com.fongmi.android.tv.player.exo;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.IndexedDataSource;
import androidx.media3.datasource.IndexedDataSource.Chunk;
import androidx.media3.datasource.SchemeDataSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

import com.fongmi.android.tv.player.extractor.SabrSource;
import com.github.catvod.runtime.NewPipeRuntime;
import com.github.catvod.runtime.NewPipeRuntime.Segment;
import com.github.catvod.runtime.NewPipeRuntime.Session;
import com.github.catvod.runtime.NewPipeRuntime.VerificationException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Call;

final class SabrLoader {

    static final DefaultLoadErrorHandlingPolicy LOAD_POLICY = new DefaultLoadErrorHandlingPolicy() {
        @Override
        public long getRetryDelayMsFor(@NonNull LoadErrorInfo info) {
            if (SabrSource.verificationError(info.exception) != null) return C.TIME_UNSET;
            return super.getRetryDelayMsFor(info);
        }
    };

    private static final int CACHE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LOAD_ATTEMPTS = 6;

    private final Map<Key, byte[]> segments = new LinkedHashMap<>();
    private final SabrSource source;
    private final Call.Factory calls;
    private final Track audio;
    private final Track video;
    private volatile DataSourceException verificationError;
    private Session session;
    private int cachedBytes;
    private long resumeAt;

    SabrLoader(SabrSource source, Call.Factory calls) {
        this.source = source;
        this.calls = calls;
        this.audio = new Track(source.audio().track());
        this.video = new Track(source.video().track());
    }

    private void checkVerification() throws DataSourceException {
        if (verificationError != null) throw verificationError;
    }

    DataSource.Factory wrap(DataSource.Factory upstream) {
        return SchemeDataSource.factory("sabr", () -> new IndexedDataSource(this::openReader, true), upstream);
    }

    private IndexedDataSource.Reader openReader(Uri uri) throws IOException {
        Track track = open(uri);
        return new IndexedDataSource.Reader() {
            @Override
            public long getLength() {
                return track.length();
            }

            @Override
            public Chunk getChunk(long position) throws IOException {
                return chunk(track, position);
            }

            @Override
            public void checkReadable() throws IOException {
                checkVerification();
            }
        };
    }

    private synchronized Track open(Uri uri) throws IOException {
        Track track = track(uri);
        checkVerification();
        if (track.header == null) load(track, 0);
        return track;
    }

    private Track track(Uri uri) throws IOException {
        if (source.trackUrl(audio.format.id()).equals(uri.toString())) return audio;
        if (source.trackUrl(video.format.id()).equals(uri.toString())) return video;
        throw new IOException("Unknown SABR track");
    }

    private synchronized Chunk chunk(Track track, long position) throws IOException {
        checkVerification();
        if (position < track.header.data.length) return new Chunk(0, track.header.data);
        int sequence = track.header.index.sequence(position);
        Key key = new Key(track.format.id(), sequence);
        if (!segments.containsKey(key)) load(track, sequence);
        byte[] data = segments.remove(key);
        if (track.header.index.size(sequence) != data.length) {
            cachedBytes -= data.length;
            throw ParserException.createForMalformedContainer("SABR segment size differs from index", null);
        }
        segments.put(key, data);
        return new Chunk(track.header.index.offset(sequence), data);
    }

    private void load(Track track, int sequence) throws IOException {
        Key target = new Key(track.format.id(), sequence);
        long position = sequence == 0 ? 0 : track.header.index.time(sequence);
        try {
            for (int i = 0; i < MAX_LOAD_ATTEMPTS; i++) {
                awaitPlayback();
                boolean canContinue = session().load(position, audio.header != null || video.header != null, this::store);
                if (isCached(target)) return;
                if (!canContinue) break;
            }
            if (session().isVerificationPending()) throw new VerificationException(false, null);
        } catch (VerificationException e) {
            if (isCached(target)) return;
            verificationError = new DataSourceException(e, e.isRequired() ? PlaybackException.ERROR_CODE_IO_NO_PERMISSION : PlaybackException.ERROR_CODE_TIMEOUT);
            throw verificationError;
        }
        throw new IOException("Missing SABR segment " + track.format.id() + "/" + sequence);
    }

    private void awaitPlayback() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        long delay = resumeAt - SystemClock.elapsedRealtime();
        if (delay <= 0) return;
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }

    private Session session() throws IOException {
        if (session != null) return session;
        try {
            session = source.factory().open(calls, source.audio(), source.video(), new PoTokenWebViewMinter(calls));
            return session;
        } catch (IllegalArgumentException e) {
            throw ParserException.createForMalformedContainer("Invalid SABR configuration", e);
        }
    }

    private boolean isCached(Key key) {
        if (key.sequence != 0) return segments.containsKey(key);
        return (key.itag == audio.format.id() ? audio : video).header != null;
    }

    private boolean store(List<Segment> items, int delayMs) throws IOException {
        long resume = SystemClock.elapsedRealtime() + delayMs;
        Map<Key, byte[]> batch = new LinkedHashMap<>();
        boolean progress = false;
        int received = 0;
        for (Segment segment : items) {
            byte[] bytes = segment.data();
            received += bytes.length;
            Key key = new Key(segment.id(), segment.sequence());
            if (!isCached(key)) progress = true;
            byte[] previous = batch.put(key, bytes);
            if (previous != null && !Arrays.equals(previous, bytes)) throw ParserException.createForMalformedContainer("Conflicting SABR segments", null);
        }
        prepareTracks(batch);
        cache(batch, Math.max(CACHE_BYTES, received));
        resumeAt = resume;
        return progress;
    }

    private void prepareTracks(Map<Key, byte[]> batch) throws IOException {
        Header audioHeader = audio.prepare(batch.remove(new Key(audio.format.id(), 0)));
        Header videoHeader = video.prepare(batch.remove(new Key(video.format.id(), 0)));
        for (Map.Entry<Key, byte[]> entry : batch.entrySet()) {
            Key key = entry.getKey();
            Header header = key.itag == audio.format.id() ? audioHeader : videoHeader;
            if (header != null) validateSegment(header, key, entry.getValue());
        }
        audio.header = audioHeader;
        video.header = videoHeader;
    }

    private void validateSegment(Header header, Key key, byte[] data) throws ParserException {
        long size = header.index.size(key.sequence);
        if (size != data.length) throw ParserException.createForMalformedContainer("SABR segment size differs from index", null);
        byte[] cached = segments.get(key);
        if (cached != null && cached.length == size && !Arrays.equals(cached, data)) throw ParserException.createForMalformedContainer("Conflicting SABR segments", null);
    }

    private void cache(Map<Key, byte[]> batch, int limit) {
        for (Map.Entry<Key, byte[]> entry : batch.entrySet()) {
            byte[] previous = segments.remove(entry.getKey());
            segments.put(entry.getKey(), entry.getValue());
            cachedBytes += entry.getValue().length - (previous == null ? 0 : previous.length);
        }
        while (cachedBytes > limit) cachedBytes -= segments.remove(segments.keySet().iterator().next()).length;
    }

    static final class Track {

        private final NewPipeRuntime.Track format;
        private Header header;

        private Track(NewPipeRuntime.Track format) {
            this.format = format;
        }

        @Nullable
        private Header prepare(@Nullable byte[] bytes) throws IOException {
            if (bytes == null) return header;
            if (header == null) return new Header(bytes, SabrIndex.parse(format, bytes));
            if (!Arrays.equals(header.data, bytes)) throw ParserException.createForMalformedContainer("SABR track initialization changed", null);
            return header;
        }

        long length() {
            return header.index.length();
        }
    }

    private record Header(byte[] data, SabrIndex index) {}

    private record Key(int itag, int sequence) {}
}
