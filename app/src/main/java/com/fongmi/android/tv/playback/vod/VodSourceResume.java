package com.fongmi.android.tv.playback.vod;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.EpisodeIdentity;
import com.fongmi.android.tv.bean.EpisodeIdentity.Match;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Vod;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

final class VodSourceResume {

    final String episodeName;
    final long position;
    private final List<History.Progress> progress;
    private final String title;
    private final String year;
    private final String line;
    private final boolean standalone;
    private final boolean movie;
    private VodPlayRequest request;
    private Match manualSelection;
    private Vod requestedSource;
    private ManualSource unmatchedSource;
    private String originalSite;
    private String originalVod;
    private boolean switchingSources;
    private boolean manualSource;
    private boolean choosingEpisode;
    private boolean waitingForDuration;

    VodSourceResume(Vod item, History.Resume saved) {
        this(item.getName(), item.getYear(), saved.episode().getName(), saved.progress(), item.getFlags(), saved.flag(), saved.episode(), EpisodeIdentity.isMovieType(item.getTypeName()));
    }

    VodSourceResume(String title, String year, String episodeName, long position, long duration, List<Flag> flags, @Nullable Flag flag, @Nullable Episode episode, boolean movie) {
        this(title, year, episodeName, List.of(new History.Progress(position, duration)), flags, flag, episode, movie);
    }

    private VodSourceResume(String title, String year, String episodeName, List<History.Progress> progress, List<Flag> flags, @Nullable Flag flag, @Nullable Episode episode, boolean movie) {
        this.title = normalize(title);
        this.year = year;
        this.movie = movie;
        this.episodeName = episode == null ? episodeName : episode.getName();
        this.progress = progress;
        this.position = progress.get(0).position();
        this.line = flag != null && episode != null && EpisodeIdentity.canResumeByName(episode) ? flag.getShow() : null;
        this.standalone = line != null && EpisodeIdentity.isStandalone(flag, episode, title, movie) && hasSingleEpisodeLines(flags, title);
    }

    @Nullable
    Match match(String title, String year, List<Flag> flags, String playId) {
        return match(title, year, flags, playId, movie);
    }

    @Nullable
    Match match(String title, String year, List<Flag> flags, String playId, boolean movie) {
        if (line == null || !matchesProgram(title, year)) return null;
        Match match = standalone ? EpisodeIdentity.findStandalone(flags, title, movie) : EpisodeIdentity.findResume(flags, episodeName, line, title);
        if (match == null || playId.isEmpty() || playId.equals(match.episode().getUrl()) || EpisodeIdentity.matchesLabel(playId, match, title)) return match;
        return null;
    }

    private boolean matchesProgram(String title, String year) {
        return !this.title.isEmpty() && this.title.equals(normalize(title)) && (this.year.isEmpty() || year.isEmpty() || this.year.equals(year));
    }

    static List<Flag> selectedEpisode(Flag flag, Episode episode) {
        Flag selected = new Flag(flag.getShow());
        selected.getEpisodes().add(episode);
        return List.of(selected);
    }

    private boolean matchesSelection(Match selection) {
        return match(title, year, selectedEpisode(selection.flag(), selection.episode()), "") != null;
    }

    private boolean canResumeManualSelection(Match selection) {
        if (!manualSource || line == null) return false;
        return EpisodeIdentity.from(episodeName, line, title) == null || EpisodeIdentity.from(selection.episode().getName(), selection.flag().getShow(), title) == null;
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
        waitingForDuration = false;
    }

    void chooseEpisode() {
        request = null;
        choosingEpisode = true;
    }

    boolean isChoosingEpisode() {
        return choosingEpisode;
    }

    void bind(VodPlayRequest request, Flag flag, Episode episode) {
        this.request = request;
        manualSelection = choosingEpisode || manualSource ? new Match(flag, episode) : null;
        choosingEpisode = false;
        waitingForDuration = false;
    }

    boolean matches(VodPlayRequest request) {
        return request != null && this.request == request;
    }

    boolean hasPosition() {
        return position > 0 && position < progress.get(0).duration();
    }

    void waitForDuration() {
        waitingForDuration = true;
    }

    boolean isWaitingForDuration(VodPlayRequest request) {
        return waitingForDuration && matches(request);
    }

    long positionFor(long duration) {
        if (!hasPosition()) return 0;
        if (manualSelection != null && !matchesSelection(manualSelection) && !canResumeManualSelection(manualSelection)) return 0;
        for (History.Progress item : progress) if (History.hasSimilarDuration(item.duration(), duration)) return item.position() < duration ? item.position() : 0;
        return 0;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    record ManualSource(Vod source, Vod detail, Flag flag) {}

}
