package com.fongmi.android.tv.player.exo;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.exoplayer.source.chunk.BundledChunkExtractor;
import androidx.media3.extractor.ChunkIndex;
import androidx.media3.extractor.DefaultExtractorInput;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.extractor.text.SubtitleParser;

import com.github.catvod.runtime.NewPipeRuntime.Track;

import java.io.ByteArrayInputStream;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

final class SabrIndex {

    private final long[] offsets;
    private final long[] times;

    private SabrIndex(int count) {
        offsets = new long[count + 1];
        times = new long[count];
    }

    static SabrIndex parse(Track track, byte[] header) throws IOException {
        String mimeType = track.mimeType();
        int start = track.indexStart();
        int end = track.indexEnd();
        if (track.initEnd() >= header.length) throw ParserException.createForMalformedContainer("Invalid SABR initialization range", null);
        if (start < 0 || end >= header.length || end < start) throw ParserException.createForMalformedContainer("Invalid SABR index range", null);
        boolean webm = MimeTypes.VIDEO_WEBM.equals(mimeType) || MimeTypes.AUDIO_WEBM.equals(mimeType);
        SabrIndex index = webm ? parseWebm(mimeType, header, end + 1) : parseMp4(header, start, end - start + 1);
        if (index.offsets[0] < header.length) throw ParserException.createForMalformedContainer("SABR media overlaps initialization", null);
        return index;
    }

    private static SabrIndex parseMp4(byte[] data, int start, int indexLength) throws ParserException {
        if (indexLength < 32) throw ParserException.createForMalformedContainer("Invalid SABR sidx range", null);
        ByteBuffer box = ByteBuffer.wrap(data, start, indexLength).slice();
        int size = box.getInt();
        if (size < 32 || size > box.capacity() || box.getInt() != 0x73696478) throw ParserException.createForMalformedContainer("Missing SABR MP4 sidx", null);
        box.limit(size);
        int version = box.getInt() >>> 24;
        box.getInt();
        long scale = Integer.toUnsignedLong(box.getInt());
        if (version > 1 || scale == 0 || version == 1 && size < 40) throw ParserException.createForMalformedContainer("Invalid SABR sidx header", null);
        long time = version == 0 ? Integer.toUnsignedLong(box.getInt()) : box.getLong();
        long first = version == 0 ? Integer.toUnsignedLong(box.getInt()) : box.getLong();
        int count = box.getInt() & 0xffff;
        if (count == 0 || count > box.remaining() / 12 || first < 0 || first > Long.MAX_VALUE - start - size) throw ParserException.createForMalformedContainer("Invalid SABR sidx references", null);
        SabrIndex index = new SabrIndex(count);
        index.offsets[0] = start + size + first;
        for (int i = 0; i < count; i++) {
            int length = box.getInt();
            long duration = Integer.toUnsignedLong(box.getInt());
            box.getInt();
            if (length <= 0 || duration == 0 || time < 0 || time > Long.MAX_VALUE / 1000 || index.offsets[i] > Long.MAX_VALUE - length) throw ParserException.createForMalformedContainer("Invalid SABR segment", null);
            index.times[i] = time * 1000 / scale;
            index.offsets[i + 1] = index.offsets[i] + length;
            time += duration;
        }
        return index;
    }

    private static SabrIndex parseWebm(String mimeType, byte[] data, int length) throws IOException {
        Format format = new Format.Builder().setContainerMimeType(mimeType).build();
        MatroskaExtractor extractor = new MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES);
        BundledChunkExtractor chunks = new BundledChunkExtractor(extractor, MimeTypes.getTrackType(mimeType), format);
        try {
            DefaultExtractorInput reader = new DefaultExtractorInput(new ByteArrayInputStream(data, 0, length)::read, 0, length);
            chunks.init(null, C.TIME_UNSET, C.TIME_UNSET);
            while (reader.getPosition() < length && chunks.getChunkIndex() == null) {
                if (!chunks.read(reader)) break;
            }
            ChunkIndex cues = chunks.getChunkIndex();
            if (cues == null || cues.length == 0 || cues.offsets[0] != length) throw ParserException.createForMalformedContainer("Missing SABR WebM cues", null);
            return fromCues(cues);
        } finally {
            chunks.release();
        }
    }

    private static SabrIndex fromCues(ChunkIndex cues) throws ParserException {
        SabrIndex index = new SabrIndex(cues.length);
        index.offsets[0] = cues.offsets[0];
        for (int i = 0; i < cues.length; i++) {
            long offset = cues.offsets[i];
            int size = cues.sizes[i];
            if (offset != index.offsets[i] || size <= 0 || offset > Long.MAX_VALUE - size || cues.timesUs[i] < 0 || i > 0 && cues.timesUs[i] <= cues.timesUs[i - 1]) throw ParserException.createForMalformedContainer("Invalid SABR WebM cue", null);
            index.times[i] = cues.timesUs[i] / 1000;
            index.offsets[i + 1] = offset + size;
        }
        return index;
    }

    int sequence(long position) throws DataSourceException {
        int index = Arrays.binarySearch(offsets, position);
        int sequence = index < 0 ? -index - 1 : index + 1;
        if (sequence < 1 || sequence > times.length) throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
        return sequence;
    }

    long time(int sequence) {
        return times[sequence - 1];
    }

    long offset(int sequence) {
        return offsets[sequence - 1];
    }

    long size(int sequence) {
        if (sequence < 1 || sequence > times.length) return C.LENGTH_UNSET;
        return offsets[sequence] - offsets[sequence - 1];
    }

    long length() {
        return offsets[times.length];
    }
}
