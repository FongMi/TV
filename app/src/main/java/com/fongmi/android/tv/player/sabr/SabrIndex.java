package com.fongmi.android.tv.player.sabr;

import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.exoplayer.source.chunk.ChunkIndexReader;
import androidx.media3.extractor.ChunkIndex;

import com.github.catvod.runtime.NewPipeRuntime.Track;

import java.io.IOException;

final class SabrIndex {

    private final ChunkIndex chunks;

    private SabrIndex(ChunkIndex chunks) {
        this.chunks = chunks;
    }

    static SabrIndex parse(Track track, byte[] header) throws IOException {
        if (track.initEnd() >= header.length) throw ParserException.createForMalformedContainer("Invalid SABR initialization range", null);
        return new SabrIndex(ChunkIndexReader.readAfterInitialization(header, track.indexStart(), track.indexEnd() + 1, track.mimeType()));
    }

    int sequence(long position) throws DataSourceException {
        int index = chunks.getChunkIndexForPosition(position);
        if (index == C.INDEX_UNSET) throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
        return index + 1;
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
        return chunks.getEndPosition();
    }
}
