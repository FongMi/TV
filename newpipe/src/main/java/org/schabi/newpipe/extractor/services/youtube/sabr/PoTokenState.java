package org.schabi.newpipe.extractor.services.youtube.sabr;

import java.io.IOException;
import java.io.InterruptedIOException;

final class PoTokenState {

    private static final int MAX_MINTS = 3;
    private static final int MAX_TOKEN_BYTES = 4096;

    private final String videoId;
    private final SabrSession.PoTokenProvider provider;
    private byte[] token;
    private boolean mintPending;
    private int mints;

    PoTokenState(final String videoId, final SabrSession.PoTokenProvider provider) {
        this.videoId = videoId;
        this.provider = provider;
        this.mintPending = provider != null;
    }

    /** 回傳目前 token；需要鑄造時先鑄，失敗回傳 null。 */
    byte[] token() throws InterruptedIOException {
        checkInterrupted();
        if (mintPending) {
            mint();
        }
        // 回傳複本：呼叫端改動不得污染快取的 token。
        return token == null ? null : token.clone();
    }

    private void mint() throws InterruptedIOException {
        byte[] minted;
        try {
            minted = provider.poToken(videoId);
        } catch (final IOException | RuntimeException e) {
            minted = null;
        }
        checkInterrupted();
        mintPending = false;
        mints++;
        token = minted != null && minted.length > 0 && minted.length <= MAX_TOKEN_BYTES
                ? minted.clone() : null;
    }

    private void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("SABR request cancelled");
        }
    }

    boolean scheduleMint(final int status) {
        if (status < 2 || provider == null || exhausted()) {
            return false;
        }
        token = null;
        mintPending = true;
        return true;
    }

    boolean exhausted() {
        return mints >= MAX_MINTS;
    }
}
