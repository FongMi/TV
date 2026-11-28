package com.fongmi.android.tv.api;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record SubtitleQuery(String title, String season, String episode) {

    private static final Pattern EPISODE = Pattern.compile("(?i)^(.+?)[ ._-]+S([0-9]{1,2})[ ._-]*E([0-9]{1,3})(?:\\b|_)");
    private static final Pattern EPISODE_INPUT = Pattern.compile("(?i)(?:(?:S\\s*([0-9]{1,2})[ ._-]*E|第\\s*([0-9]{1,2})\\s*季\\s*第?)|(?:EP?|第)?)\\s*([0-9]{1,3})\\s*[集話话]?");

    static SubtitleQuery from(String keyword) {
        Matcher match = EPISODE.matcher(keyword);
        if (!match.find()) return new SubtitleQuery(keyword, "", "");
        return new SubtitleQuery(match.group(1), number(match.group(2)), number(match.group(3)));
    }

    public static SubtitleQuery from(String keyword, String input) {
        SubtitleQuery query = from(keyword);
        if (input.isBlank()) return query;
        Matcher episode = matchEpisode(input);
        if (!episode.matches()) throw new IllegalArgumentException();
        String season = episode.group(1) == null ? episode.group(2) : episode.group(1);
        if (season == null) season = query.isEpisode() ? query.season() : "1";
        return new SubtitleQuery(query.title(), number(season), number(episode.group(3)));
    }

    public static String episodeInput(String label) {
        return matchEpisode(label).matches() ? label : "";
    }

    private static Matcher matchEpisode(String input) {
        return EPISODE_INPUT.matcher(Normalizer.normalize(input, Normalizer.Form.NFKC).trim());
    }

    boolean isEpisode() {
        return !season.isEmpty();
    }

    boolean matchesEpisode(String release) {
        Matcher match = EPISODE.matcher(release);
        return match.find() && season.equals(number(match.group(2))) && episode.equals(number(match.group(3)));
    }

    private static String number(String value) {
        return String.valueOf(Integer.parseInt(value));
    }
}
