package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.utils.SourceUrl;
import com.fongmi.android.tv.utils.Util;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record EpisodeIdentity(int season, int number, @Nullable String part, @Nullable LocalDate date) {

    private static final String ORDINAL = "(?:\\d{1,4}|[一二三四五六七八九十]{1,3})";
    private static final String SEASON = "(?:s(?:eason)?\\s*(\\d{1,4})\\s*|第\\s*(" + ORDINAL + ")\\s*季\\s*)";
    private static final Pattern EXACT_SEASON = Pattern.compile(SEASON);
    private static final Pattern EPISODE = Pattern.compile("(?:" + SEASON + "[._ -]*)?(?:(?:e(?:p(?:isode)?)?\\.?\\s*)(\\d{1,4})|第\\s*(\\d{1,4})\\s*[集話话])");
    private static final Pattern SEASON_EPISODE = Pattern.compile("(\\d{1,4})x(\\d{1,4})");
    private static final Pattern REPEATED_EPISODE = Pattern.compile("\\s*[-–—]\\s*第\\s*(\\d{1,4})\\s*[集話话]");
    private static final Pattern PERIOD = Pattern.compile("(?:" + SEASON + "[._ -]*)?第\\s*(" + ORDINAL + ")\\s*期\\s*(?:([上中下])|\\(\\s*([上中下])\\s*\\))?");
    private static final Pattern PERIOD_DATE = Pattern.compile("^(?:🎥\\s*)?((?:\\d{4}[-.]?\\d{2}[-.]?\\d{2}|\\d{2}[-.]\\d{2}[-.]\\d{2}))\\s*期?\\s*[-._]?\\s*(?=第)");
    private static final Pattern PERIOD_DESCRIPTION_CONFLICT = Pattern.compile("第\\s*" + ORDINAL + "\\s*[期集話话季]"
            + "|^[上中下](?:$|[集期部篇半\\s:._-])|^\\([上中下]\\)|^\\[[上中下]\\]|^" + ORDINAL + "\\s*[-~–—至到/]");
    private static final Pattern SEASON_LINE = Pattern.compile("第\\s*[^ ]+\\s*季|\\b(?:season|s\\s*\\d+\\b)|\\d+\\s*季");
    private static final Pattern TRAILING_SEASON = Pattern.compile("(?:[\\s._:·-]+|(?=第))" + SEASON
            + "\\s*(?:id\\s*:?\\s*\\d+|\\(\\s*(?:(?:19|20)\\d{2}|(?:全\\s*)?\\d{1,4}\\s*集)\\s*\\))?$");
    private static final Pattern TITLE_SEPARATOR = Pattern.compile("^[\\s._·–—-]+");
    private static final Pattern FILE_EXTENSION = Pattern.compile("\\.(?:mp4|mkv|mov|avi|rmvb|wmv|m4v|ts|m2ts|webm|flv)$");
    private static final Pattern NUMBER_ONLY = Pattern.compile("\\d{1,3}");
    private static final String RELEASE_EPISODE = "s\\d{1,4}e(\\d{1,4})";
    private static final Pattern RELEASE_EPISODES = Pattern.compile("(?<![a-z0-9])" + RELEASE_EPISODE + "(?:e\\d{1,4})*+(?![a-z0-9])");
    private static final String RELEASE_TAG = "web[-.]?dl|webrip|bluray|uhdtv|hdtv|h\\.?26[45]|x26[45]|2160p|1080p|720p|4k|hevc|avc"
            + "|(?:aac|ddp?|e?ac3|flac)(?:[257]\\.[01])?|[257]\\.[01]|\\d{1,2}audios|hifi|atmos|dv|dovi|hdr10\\+?|hdr|vivid|sdr|(?:8|10)bit|(?:24|25|30|50|60|120)fps"
            + "|nf|netflix|amzn|dsnp|atvp|hmax|maxplus|gagaoolala";
    private static final Pattern RELEASE_NAME = Pattern.compile("(?:.*[\\s._-])?(" + RELEASE_EPISODE + ")(?:" + REPEATED_EPISODE.pattern() + ")?(?:[. _-]+(?:19|20)\\d{2})?"
            + "(?:[. _-]+(?:" + RELEASE_TAG + "))+(?:-(?!(?:e|ep|part|cd|disc|disk|v)\\d)[a-z0-9]+)?");
    private static final String CHINESE_DIGITS = "零一二三四五六七八九";

    private static final Pattern VERSION = Pattern.compile("國語|国语|粵語|粤语|台語|台语|日語|日语|英語|英语|配音|雙語|双语|未刪減|未删减|加長|加长|上半|下半|版"
            + "|加更|純享|纯享|花絮|彩蛋|直拍|特輯|特辑|超前企劃|超前企划"
            + "|\\b(?:dub(?:bed)?|subbed|uncut|extended|remastered|cut|part|special|unrated|uncensored)\\b");
    private static final Pattern EXTRA = Pattern.compile("純享|纯享|加更|花絮|彩蛋|直拍|特輯|特辑|超前[企搶抢]|幕後|幕后|先導|先导|預告|预告|福利篇|\\b(?:trailer|sample)\\b");
    private static final Pattern MOVIE_TYPE = Pattern.compile("(?:电影|電影|movie|film|(?:动作|動作|喜剧|喜劇|爱情|愛情|科幻|恐怖|剧情|劇情|战争|戰爭|动画|動畫|悬疑|懸疑|犯罪|奇幻)片)");
    private static final Pattern MOVIE_SEGMENT = Pattern.compile("(?:^\\d{1,3}(?:[. _-]|$)|^\\d{6,8}$|[上下][集部篇]|(?:^|[ ._-])[上中下]$|\\([上中下]\\)|[搶抢]先"
            + "|^\\d{1,4}x\\d{1,4}(?=$|[ ._-])|(?:^|[ ._-])(?:part|cd|disc|disk|e(?:p)?|tc|ts|camrip)\\s*\\d*(?=$|[ ._-]|中字)|第\\s*" + ORDINAL + "\\s*[集話话期季部])");
    private static final Pattern MOVIE_TITLE_NUMBER = Pattern.compile("^(.+?\\D)[\\s._·-]*([1-9]\\d?)$");
    private static final Pattern MOVIE_FILE_NUMBER = Pattern.compile("^[\\s._·-]*([1-9]\\d?)(?!\\d)");
    private static final String QUALITY = "(?:" + Util.EPISODE_MEDIA_TAGS + "|60\\s*(?:fps|帧|幀))";
    private static final String SEPARATOR = "[\\s._/·-]";
    private static final String QUALITY_LIST = "\\s*" + QUALITY + "(?:" + SEPARATOR + "++" + QUALITY + ")*\\s*";
    private static final String BRACKETED_QUALITY = "(?:\\[" + QUALITY_LIST + "\\]|\\(" + QUALITY_LIST + "\\)|〖" + QUALITY_LIST + "〗)";
    private static final Pattern QUALITY_PREFIX = Pattern.compile("^(?:" + BRACKETED_QUALITY + SEPARATOR + "*+|" + QUALITY + SEPARATOR + "++)+");
    private static final Pattern QUALITY_SUFFIX = Pattern.compile("(?:" + SEPARATOR + "*+" + BRACKETED_QUALITY + "|(?:" + SEPARATOR + "++|(?<=[集話话期上中下]))" + QUALITY + ")+$");
    private static final Pattern FULL_VIDEO_LABEL = Pattern.compile("(?:立即播放|在线播放|線上播放|正片|全片|電影|电影|(?:hd|sd|fhd|uhd|bd|高清|超清|標清|标清|藍光|蓝光|" + QUALITY + ")(?:\\s*(?:中字|中文字幕))?|中字|中文字幕)");
    private static final int NO_SEASON = -1;
    private static final int UNCERTAIN_SEASON = -2;

    @Nullable
    public static EpisodeIdentity from(String name, String line, String title) {
        String label = normalize(line);
        String normalizedTitle = normalize(title);
        return VERSION.matcher(label).find() || isExtra(label) ? null : parse(name, normalizedTitle, label, true);
    }

    @Nullable
    public static Match find(List<Flag> flags, String name, String line, String title) {
        EpisodeIdentity identity = from(name, line, title);
        return identity == null ? null : identity.find(flags, title);
    }

    @Nullable
    public static Match findNamed(List<Flag> flags, String name, String title) {
        if (name.isEmpty()) return null;
        Match match = null;
        for (Flag flag : flags) {
            for (Episode episode : flag.getEpisodes()) {
                if (episode.getUrl().isEmpty() || !episode.getName().equalsIgnoreCase(name)) continue;
                if (match != null) return null;
                match = new Match(flag, episode);
            }
        }
        return match == null ? find(flags, name, "", title) : match;
    }

    public static boolean matchesLabel(String label, Match match, String title) {
        String name = match.episode().getName();
        if (episodeLabel(label).equals(episodeLabel(name))) return true;
        String line = match.flag().getShow();
        EpisodeIdentity requested = from(label, line, title);
        EpisodeIdentity selected = from(name, line, title);
        return requested != null && requested.sameNumber(selected) && requested.compatibleDate(selected);
    }

    public static boolean isMovieType(String type) {
        return MOVIE_TYPE.matcher(normalize(type)).matches();
    }

    public static boolean isStandalone(Flag flag, Episode episode, String title, boolean movie) {
        String line = normalize(flag.getShow());
        if (episode.getUrl().isEmpty() || SourceUrl.isResolved(episode.getUrl()) || seasonOfLine(line) != NO_SEASON || !isWholeMovieLabel(line) || !isWholeMovieLabel(normalize(episode.getDesc()))) return false;
        String label = episodeLabel(episode.getName());
        String normalizedTitle = normalize(title);
        return !label.isEmpty() && isWholeMovieLabel(label) && (label.equals(normalizedTitle) || FULL_VIDEO_LABEL.matcher(label).matches() || movie && isMovieFilename(episode.getName(), label, normalizedTitle));
    }

    private static boolean isWholeMovieLabel(String label) {
        return !VERSION.matcher(label).find() && !EXTRA.matcher(label).find() && !MOVIE_SEGMENT.matcher(label).find() && !RELEASE_EPISODES.matcher(label).find();
    }

    private static boolean isMovieFilename(String name, String label, String title) {
        if (!FILE_EXTENSION.matcher(normalize(name)).find()) return false;
        Matcher numberedTitle = MOVIE_TITLE_NUMBER.matcher(title);
        if (numberedTitle.matches()) {
            String base = numberedTitle.group(1);
            if (!label.startsWith(base)) return true;
            Matcher number = MOVIE_FILE_NUMBER.matcher(label.substring(base.length()));
            return number.find() && number.group(1).equals(numberedTitle.group(2));
        }
        return !label.startsWith(title) || !MOVIE_FILE_NUMBER.matcher(label.substring(title.length())).find();
    }

    @Nullable
    public static Match findStandalone(List<Flag> flags, String title, boolean movie) {
        Match match = null;
        for (Flag flag : flags) {
            if (flag.getEpisodes().isEmpty()) continue;
            if (match != null || flag.getEpisodes().size() != 1) return null;
            Episode episode = flag.getEpisodes().get(0);
            if (!isStandalone(flag, episode, title, movie)) return null;
            match = new Match(flag, episode);
        }
        return match;
    }

    @Nullable
    public Match find(List<Flag> flags, String title) {
        String normalizedTitle = normalize(title);
        Match match = null;
        for (Flag flag : flags) {
            if (flag.getEpisodes().isEmpty()) continue;
            String line = normalize(flag.getShow());
            if (part != null && isExtra(line)) continue;
            int season = seasonOfLine(line, normalizedTitle);
            if (season() == NO_SEASON && season != NO_SEASON) return null;
            for (Episode episode : flag.getEpisodes()) {
                if (part != null && isExtra(episode)) continue;
                EpisodeIdentity candidate = parse(episode.getName(), normalizedTitle, line, false);
                if (candidate == null) {
                    if (hasReleaseNumber(episodeLabel(episode.getName()), season)) return null;
                    continue;
                }
                if (season() == NO_SEASON && candidate.season() != NO_SEASON) return null;
                if (!sameNumber(candidate)) continue;
                if (match != null || !compatibleDate(candidate) || !isExactEpisode(line, episode, normalizedTitle)) return null;
                match = new Match(flag, episode);
            }
        }
        return match;
    }

    private boolean sameNumber(@Nullable EpisodeIdentity episode) {
        return episode != null && season == episode.season && number == episode.number && Objects.equals(part, episode.part);
    }

    private static boolean isExtra(Episode episode) {
        return isExtra(episode.getName()) || isExtra(episode.getDesc());
    }

    private static boolean isExtra(String label) {
        return EXTRA.matcher(normalize(label)).find();
    }

    private boolean compatibleDate(EpisodeIdentity episode) {
        return date == null || episode.date == null || date.equals(episode.date);
    }

    private static int seasonOfLine(String line) {
        String label = stripQualityLabels(line);
        Matcher matcher = EXACT_SEASON.matcher(label);
        if (matcher.matches()) return ordinal(matcher.group(1) == null ? matcher.group(2) : matcher.group(1));
        matcher = TRAILING_SEASON.matcher(label);
        if (matcher.find() && !SEASON_LINE.matcher(label.substring(0, matcher.start())).find()) return ordinal(matcher.group(1) == null ? matcher.group(2) : matcher.group(1));
        return SEASON_LINE.matcher(line).find() ? UNCERTAIN_SEASON : NO_SEASON;
    }

    private static int seasonOfLine(String line, String title) {
        int season = seasonOfLine(line);
        int titleSeason = seasonOfLine(title);
        if (titleSeason <= NO_SEASON) return season;
        if (season == NO_SEASON) return titleSeason;
        return season == titleSeason ? season : UNCERTAIN_SEASON;
    }

    private boolean isExactEpisode(String line, Episode episode, String title) {
        String url = episode.getUrl();
        String description = normalize(episode.getDesc());
        return !url.isEmpty() && !SourceUrl.isResolved(url) && isMainEpisodeLabel(line) && isMainEpisodeLabel(description) && sameNumber(parse(episode.getName(), title, line, true));
    }

    private static boolean isMainEpisodeLabel(String label) {
        return !VERSION.matcher(label).find() && !isExtra(label);
    }

    private boolean hasReleaseNumber(String label, int season) {
        Matcher numbers = RELEASE_EPISODES.matcher(label);
        while (numbers.find()) if (sameNumber(parseLabel(numbers.group(), season, true))) return true;
        return false;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replace("\u200e", "").replace("\u200f", "").trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String episodeLabel(String label) {
        return stripQualityLabels(filenameLabel(label));
    }

    private static String filenameLabel(String name) {
        return FILE_EXTENSION.matcher(normalize(name)).replaceFirst("").trim();
    }

    private static String stripQualityLabels(String label) {
        String withoutPrefix = QUALITY_PREFIX.matcher(label).replaceFirst("");
        return QUALITY_SUFFIX.matcher(withoutPrefix).replaceFirst("").trim();
    }

    public record Match(Flag flag, Episode episode) {}

    public static String compactName(String name) {
        String file = filenameLabel(name);
        String label = stripQualityLabels(file);
        if (VERSION.matcher(label).find() || isExtra(label)) return name;
        EpisodeIdentity identity = parseLabel(label, NO_SEASON, true);
        if (identity != null && !label.equals(normalize(name))) return identity.shortName();
        EpisodeIdentity release = parseRelease(file, NO_SEASON);
        return release == null ? name : release.shortName();
    }

    private String shortName() {
        if (part != null) return (season < 0 ? "" : "第" + season + "季") + "第" + number + "期" + part;
        return season < 0 ? "E" + number : String.format(Locale.ROOT, "S%02dE%02d", season, number);
    }

    @Nullable
    private static EpisodeIdentity parse(String name, String title, String line, boolean entireName) {
        int season = seasonOfLine(line, title);
        if (season == UNCERTAIN_SEASON) return null;
        String file = filenameLabel(name);
        if (isExtra(file)) return null;
        String label = stripQualityLabels(file);
        if (season > 0 && NUMBER_ONLY.matcher(label).matches() && seasonOfLine(line) == season) return create(null, label, season, null, null);
        EpisodeIdentity episode = parseLabel(label, season, entireName);
        if (episode != null) return episode;
        String suffix = stripTitle(label, title);
        episode = suffix.equals(label) ? null : parseLabel(suffix, season, entireName);
        return episode == null ? parseRelease(file, season) : episode;
    }

    @Nullable
    private static EpisodeIdentity parseRelease(String label, int season) {
        Matcher release = RELEASE_NAME.matcher(label);
        if (!release.matches() || VERSION.matcher(label).find()) return null;
        String repeated = release.group(3);
        if (repeated != null && ordinal(release.group(2)) != ordinal(repeated)) return null;
        Matcher numbers = RELEASE_EPISODES.matcher(label);
        return numbers.find() && !numbers.find() ? parseLabel(release.group(1), season, true) : null;
    }

    @Nullable
    private static EpisodeIdentity parseLabel(String label, int lineSeason, boolean entireName) {
        Matcher periodDate = PERIOD_DATE.matcher(label);
        if (periodDate.lookingAt()) return parseDatedPeriod(label, lineSeason, entireName, periodDate);
        Matcher period = PERIOD.matcher(label);
        if (matchesPeriod(period, label, entireName)) return parsePeriod(period, lineSeason, null);
        Matcher seasonEpisode = SEASON_EPISODE.matcher(label);
        if (matches(seasonEpisode, entireName)) return create(seasonEpisode.group(1), seasonEpisode.group(2), lineSeason, null, null);
        Matcher episode = EPISODE.matcher(label);
        if (!episode.lookingAt() || episode.end() < label.length() && Character.isDigit(label.charAt(episode.end()))) return null;
        String season = episode.group(1) == null ? episode.group(2) : episode.group(1);
        String number = episode.group(3) == null ? episode.group(4) : episode.group(3);
        if (entireName && episode.end() != label.length() && (season == null || !repeatsNumber(label.substring(episode.end()), number))) return null;
        return create(season, number, lineSeason, null, null);
    }

    private static String stripTitle(String label, String title) {
        if (title.isEmpty() || !label.startsWith(title)) return label;
        String suffix = label.substring(title.length());
        Matcher separator = TITLE_SEPARATOR.matcher(suffix);
        return separator.lookingAt() ? suffix.substring(separator.end()) : label;
    }

    private static boolean matches(Matcher matcher, boolean entireName) {
        return entireName ? matcher.matches() : matcher.lookingAt();
    }

    private static boolean matchesPeriod(Matcher period, String label, boolean entireName) {
        if (!period.lookingAt()) return false;
        if (!entireName) return true;
        String suffix = label.substring(period.end()).trim();
        if (suffix.isEmpty()) return true;
        if (!suffix.startsWith(":")) return false;
        String description = suffix.substring(1).trim();
        return !description.isEmpty() && isMainEpisodeLabel(description) && !PERIOD_DESCRIPTION_CONFLICT.matcher(description).find() && !RELEASE_EPISODES.matcher(description).find();
    }

    private static boolean repeatsNumber(String suffix, String number) {
        Matcher repeated = REPEATED_EPISODE.matcher(suffix);
        return repeated.matches() && ordinal(number) == ordinal(repeated.group(1));
    }

    @Nullable
    private static EpisodeIdentity parseDatedPeriod(String label, int lineSeason, boolean entireName, Matcher prefix) {
        String suffix = label.substring(prefix.end());
        Matcher period = PERIOD.matcher(suffix);
        if (!matchesPeriod(period, suffix, entireName)) return null;
        try {
            String digits = prefix.group(1).replace("-", "").replace(".", "");
            int yearEnd = digits.length() - 4;
            int year = ordinal(digits.substring(0, yearEnd)) + (yearEnd == 2 ? 2000 : 0);
            LocalDate date = LocalDate.of(year, ordinal(digits.substring(yearEnd, yearEnd + 2)), ordinal(digits.substring(yearEnd + 2)));
            return parsePeriod(period, lineSeason, date);
        } catch (DateTimeException e) {
            return null;
        }
    }

    @Nullable
    private static EpisodeIdentity parsePeriod(Matcher matcher, int lineSeason, @Nullable LocalDate date) {
        String season = matcher.group(1) == null ? matcher.group(2) : matcher.group(1);
        String part = matcher.group(4) == null ? matcher.group(5) : matcher.group(4);
        return create(season, matcher.group(3), lineSeason, part == null ? "" : part, date);
    }

    @Nullable
    private static EpisodeIdentity create(@Nullable String season, String number, int lineSeason, @Nullable String part, @Nullable LocalDate date) {
        int episodeSeason = season == null ? lineSeason : ordinal(season);
        if (episodeSeason == UNCERTAIN_SEASON || lineSeason != NO_SEASON && episodeSeason != lineSeason) return null;
        int ordinal = ordinal(number);
        return ordinal <= 0 ? null : new EpisodeIdentity(episodeSeason, ordinal, part, date);
    }

    private static int ordinal(String value) {
        if (Character.isDigit(value.charAt(0))) return Integer.parseInt(value);
        if (value.length() == 1 && value.charAt(0) != '十') return CHINESE_DIGITS.indexOf(value.charAt(0));
        int ten = value.indexOf('十');
        if (ten < 0 || ten > 1 || value.length() - ten > 2 || ten != value.lastIndexOf('十')) return UNCERTAIN_SEASON;
        int tens = ten == 0 ? 1 : CHINESE_DIGITS.indexOf(value.charAt(0));
        int units = ten == value.length() - 1 ? 0 : CHINESE_DIGITS.indexOf(value.charAt(ten + 1));
        return 10 * tens + units;
    }
}
