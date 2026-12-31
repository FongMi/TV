package com.fongmi.android.tv.bean;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

public record KeepEpisode(@SerializedName("season") int season, @SerializedName("number") int number, @SerializedName("part") int part) implements Comparable<KeepEpisode> {

    private static final List<String> PARTS = Arrays.asList(null, "", "上", "中", "下");
    private static final List<Integer> RESOLUTIONS = List.of(144, 240, 360, 480, 540, 576, 720);

    public static boolean hasContent(Vod vod) {
        return !vod.isFolder() && vod.getFlags().stream().flatMap(flag -> flag.getEpisodes().stream()).anyMatch(episode -> !episode.getUrl().isBlank());
    }

    @Nullable
    public static KeepEpisode latest(Vod vod) {
        return snapshot(vod).get();
    }

    public static Supplier<KeepEpisode> snapshot(Vod vod) {
        if (vod.isFolder()) return () -> null;
        String title = vod.getName();
        List<Entry> entries = new ArrayList<>();
        for (Flag flag : vod.getFlags()) {
            String line = flag.getShow();
            for (Episode episode : flag.getEpisodes()) {
                if (episode.hasGeneratedName() || episode.getUrl().isBlank()) continue;
                entries.add(new Entry(line, episode.getName().trim(), episode.getDesc()));
            }
        }
        return () -> latest(title, entries);
    }

    @Nullable
    private static KeepEpisode latest(String title, List<Entry> entries) {
        List<Candidate> episodes = entries.stream().map(entry -> entry.parse(title)).filter(Objects::nonNull).toList();
        return episodes.stream().filter(candidate -> candidate.isEpisode(episodes)).map(Candidate::episode).max(Comparator.naturalOrder()).orElse(null);
    }

    public boolean isValid() {
        return season >= -1 && number > 0 && part >= 0 && part < PARTS.size();
    }

    public String label() {
        return new EpisodeIdentity(season, number, PARTS.get(part), null).shortName();
    }

    @Override
    public int compareTo(KeepEpisode other) {
        int order = Integer.compare(Math.max(1, season), Math.max(1, other.season));
        if (order != 0) return order;
        if (number != other.number) return Integer.compare(number, other.number);
        return Integer.compare(Math.max(1, part), Math.max(1, other.part));
    }

    private record Entry(String line, String name, String desc) {

        @Nullable
        private Candidate parse(String title) {
            if (!desc.isEmpty() && EpisodeIdentity.isExtra(desc)) return null;
            String label = EpisodeIdentity.isNumber(name) ? "E" + name : name;
            EpisodeIdentity id = EpisodeIdentity.from(label, line, title);
            if (id == null) return null;
            if (id.season() >= 100 && id.number() >= 100 && EpisodeIdentity.episodeLabel(name).endsWith(id.season() + "x" + id.number())) return null;
            boolean needsPrevious = RESOLUTIONS.contains(id.number()) && EpisodeIdentity.isNumber(EpisodeIdentity.episodeLabel(name));
            return new Candidate(line, id, needsPrevious);
        }
    }

    private record Candidate(String line, EpisodeIdentity id, boolean needsPrevious) {

        private KeepEpisode episode() {
            return new KeepEpisode(id.season(), id.number(), PARTS.indexOf(id.part()));
        }

        private boolean isEpisode(List<Candidate> episodes) {
            return !needsPrevious || episodes.stream().anyMatch(this::follows);
        }

        private boolean follows(Candidate previous) {
            EpisodeIdentity other = previous.id;
            return line.equals(previous.line) && Math.max(1, id.season()) == Math.max(1, other.season()) && TextUtils.isEmpty(other.part()) && other.number() == id.number() - 1;
        }
    }
}
