package com.fongmi.android.tv.playback.vod;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.EpisodeIdentity;
import com.fongmi.android.tv.bean.EpisodeIdentity.Match;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.Vod;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

final class VodSourceResume {

    final String episodeName;
    final long position;
    private final long duration;
    private final String title;
    private final String year;
    private final EpisodeIdentity identity;
    private final boolean standalone;
    private final boolean movie;
    private VodPlayRequest request;
    private Vod requestedSource;
    private ManualSource unmatchedSource;
    private String originalSite;
    private String originalVod;
    private boolean switchingSources;
    private boolean manualSource;
    private boolean choosingEpisode;
    private boolean manualEpisodeSelection;

    VodSourceResume(String title, String year, String episodeName, long position, long duration, List<Flag> flags, @Nullable Flag flag, @Nullable Episode episode, boolean movie) {
        this.title = normalize(title);
        this.year = year;
        this.movie = movie;
        this.episodeName = episodeName;
        this.position = position;
        this.duration = duration;
        EpisodeIdentity candidate = flag == null || episode == null ? null : EpisodeIdentity.from(episode.getName(), flag.getShow(), title);
        Match match = candidate == null ? null : candidate.find(flags, title);
        this.identity = match != null && match.flag() == flag && match.episode() == episode ? candidate : null;
        this.standalone = candidate == null && flag != null && episode != null && EpisodeIdentity.isStandalone(flag, episode, title, movie) && hasSingleEpisodeLines(flags, title);
    }

    @Nullable
    Match match(String title, String year, List<Flag> flags, String playId) {
        return match(title, year, flags, playId, movie);
    }

    @Nullable
    Match match(String title, String year, List<Flag> flags, String playId, boolean movie) {
        if (!matchesProgram(title, year)) return null;
        Match match = standalone ? EpisodeIdentity.findStandalone(flags, title, movie) : identity == null ? null : identity.find(flags, title);
        if (match == null || playId.isEmpty() || playId.equals(match.episode().getUrl()) || EpisodeIdentity.matchesLabel(playId, match, title)) return match;
        return null;
    }

    private boolean matchesProgram(String title, String year) {
        return !this.title.isEmpty() && this.title.equals(normalize(title)) && (this.year.isEmpty() || year.isEmpty() || this.year.equals(year));
    }

    private boolean hasSingleEpisodeLines(List<Flag> flags, String title) {
        for (Flag flag : flags) {
            if (flag.getEpisodes().isEmpty()) continue;
            if (flag.getEpisodes().size() != 1 || !EpisodeIdentity.isStandalone(flag, flag.getEpisodes().get(0), title, movie)) return false;
        }
        return true;
    }

    void switchSource(Vod source, String site, String vod) {
        if (!switchingSources && !manualSource) {
            originalSite = site;
            originalVod = vod;
        }
        loadDetail();
        requestedSource = source;
        switchingSources = true;
    }

    void rememberUnmatchedSource(Vod detail, Flag flag) {
        String title = detail.getName().isEmpty() ? requestedSource.getName() : detail.getName();
        if (matchesProgram(title, detail.getYear())) unmatchedSource = new ManualSource(requestedSource, detail, flag);
    }

    @Nullable
    ManualSource getUnmatchedSource() {
        return unmatchedSource;
    }

    void clearUnmatchedSource() {
        unmatchedSource = null;
    }

    void selectManualSource() {
        loadDetail();
        clearUnmatchedSource();
        manualSource = true;
    }

    boolean isManualSource() {
        return manualSource;
    }

    boolean isOriginalSource(Vod item) {
        return switchingSources && item.getSiteKey().equals(originalSite) && item.getId().equals(originalVod);
    }

    boolean isSwitchingSources() {
        return switchingSources;
    }

    void loadDetail() {
        request = null;
        switchingSources = false;
        manualSource = false;
        choosingEpisode = false;
        manualEpisodeSelection = false;
    }

    void chooseEpisode() {
        request = null;
        choosingEpisode = true;
        manualEpisodeSelection = true;
    }

    boolean isChoosingEpisode() {
        return choosingEpisode;
    }

    void bind(VodPlayRequest request) {
        this.request = request;
        choosingEpisode = false;
    }

    boolean matches(VodPlayRequest request) {
        return request != null && this.request == request;
    }

    boolean hasPosition() {
        return position > 0 && position < duration;
    }

    boolean canResume(long newDuration) {
        if (!hasPosition() || position >= newDuration) return false;
        return !manualEpisodeSelection || manualSource && Math.abs(duration - newDuration) <= Math.min(3_000, duration / 200);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    record ManualSource(Vod source, Vod detail, Flag flag) {}

}
