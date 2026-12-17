package com.fongmi.android.tv.playback.vod;

final class VerificationRetryPolicy {

    private String retriedSite;
    private String retriedEpisode;

    boolean tryAcquire(String site, String episode) {
        if (site.equals(retriedSite) && episode.equals(retriedEpisode)) return false;
        retriedSite = site;
        retriedEpisode = episode;
        return true;
    }

    void reset() {
        retriedSite = null;
        retriedEpisode = null;
    }
}
