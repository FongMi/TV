package com.fongmi.android.tv.player.exo;

import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.exoplayer.source.chunk.ChunkIndexReader;
import androidx.media3.extractor.ChunkIndex;

import com.github.catvod.runtime.NewPipeRuntime.Track;

import java.io.IOException;
import java.util.Arrays;

final class SabrIndex {

    private final ChunkIndex chunks;

    private SabrIndex(ChunkIndex chunks) {
        this.chunks = chunks;
    }

    static SabrIndex parse(Track track, byte[] header) throws IOException {
        if (track.initEnd() >= header.length) throw ParserException.createForMalformedContainer("Invalid SABR initialization range", null);
        ChunkIndex chunks = ChunkIndexReader.read(header, track.indexStart(), track.indexEnd() + 1, track.mimeType());
        if (chunks.offsets[0] < header.length) throw ParserException.createForMalformedContainer("SABR media overlaps initialization", null);
        return new SabrIndex(chunks);
    }

    int sequence(long position) throws DataSourceException {
        if (position < chunks.offsets[0] || position >= length()) throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
        int index = Arrays.binarySearch(chunks.offsets, position);
        return index < 0 ? -index - 1 : index + 1;
    }

    long time(int sequence) {
        return Util.usToMs(chunks.timesUs[sequence - 1]);
    }

    long offset(int sequence) {
        return chunks.offsets[sequence - 1];
    }

    long size(int sequence) {
        return sequence < 1 || sequence > chunks.length ? C.LENGTH_UNSET : chunks.sizes[sequence - 1];
    }

    long length() {
        return chunks.offsets[chunks.length - 1] + chunks.sizes[chunks.length - 1];
    }
}
