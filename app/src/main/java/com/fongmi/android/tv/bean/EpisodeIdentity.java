package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.utils.SourceUrl;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.Trans;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record EpisodeIdentity(int season, int number, @Nullable String part, @Nullable LocalDate date) {

    private static final String ORDINAL = Util.EPISODE_ORDINAL;
    private static final String QUALITY = "(?:" + Util.EPISODE_MEDIA_TAGS + "|60\\s*(?:fps|帧|幀))";
    private static final String SEASON = "(?:s(?:eason)?\\s*(\\d{1,4})\\s*|第\\s*(" + ORDINAL + ")\\s*季\\s*)";
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern EXACT_SEASON = Pattern.compile(SEASON);
    private static final Pattern FILE_SEASON = Pattern.compile("(?<![a-z])(?:s(?:eason)?\\s*(\\d{1,3})(?!\\d)|第\\s*(" + ORDINAL + ")\\s*季)");
    private static final Pattern EPISODE = Pattern.compile("(?:" + SEASON + "[._ -]*)?(?:(?:e(?:p(?:isode)?)?\\.?\\s*)(\\d{1,4})|第\\s*(\\d{1,4})\\s*[集話话])");
    private static final Pattern SEASON_EPISODE = Pattern.compile("(\\d{1,4})x(\\d{1,4})");
    private static final Pattern REPEATED_EPISODE = Pattern.compile("\\s*[-–—]\\s*第\\s*(\\d{1,4})\\s*[集話话]");
    private static final Pattern EPISODE_INDEX = Pattern.compile("^(\\d{1,4})\\s*[-–—]\\s*(?=第\\s*(\\d{1,4})\\s*[集話话])");
    private static final Pattern PERIOD = Pattern.compile("(?:" + SEASON + "[._ -]*)?第\\s*(" + ORDINAL + ")\\s*期\\s*(?:([上中下])|\\(\\s*([上中下])\\s*\\))?");
    private static final Pattern DATE = Pattern.compile("\\d{4}[-.]?\\d{2}[-.]?\\d{2}|\\d{2}[-.]\\d{2}[-.]\\d{2}");
    private static final Pattern TRAILING_DATE = Pattern.compile("[\\s._\\[(-]((?:19|20)\\d{2}[-.]?\\d{2}[-.]?\\d{2})[\\])]?$");
    private static final String DATE_PREFIX = "(?:🎥\\s*)?(" + DATE.pattern() + ")\\s*期?\\s*[-._]?\\s*";
    private static final Pattern PERIOD_DATE = Pattern.compile(DATE_PREFIX + "(?=第)");
    private static final Pattern SAVED_PERIOD_DATE = Pattern.compile(DATE_PREFIX + "(?:" + QUALITY + "[ ._-]+)?(?=第)");
    private static final Pattern PERIOD_EXTRA = Pattern.compile("衍生|直播|超前营业|(?<![a-z])plus(?![a-z])");
    private static final Pattern PERIOD_DESCRIPTION_CONFLICT = Pattern.compile("第\\s*" + ORDINAL + "\\s*[期集話话季]"
            + "|^[上中下](?:$|[集期部篇半\\s:._-])|^\\([上中下]\\)|^\\[[上中下]\\]|^" + ORDINAL + "\\s*[-~–—至到/]");
    private static final Pattern SEASON_LINE = Pattern.compile("第\\s*[^ ]+\\s*季|\\b(?:season|s\\s*\\d+\\b)|\\d+\\s*季");
    private static final Pattern TRAILING_SEASON = Pattern.compile("(?:[\\s._:·-]+|(?=第))" + SEASON
            + "\\s*(?:id\\s*:?\\s*\\d+|\\(\\s*(?:(?:19|20)\\d{2}|(?:全\\s*)?\\d{1,4}\\s*集)\\s*\\))?$");
    private static final Pattern TITLE_SEPARATOR = Pattern.compile("^[\\s._·–—-]+");
    private static final Pattern FILE_EXTENSION = Pattern.compile("\\.(?:mp4|mkv|mov|avi|rmvb|wmv|m4v|ts|m2ts|webm|flv)$");
    private static final Pattern FILE_COPY = Pattern.compile("(?:\\s*\\([1-9]\\d?\\)|(?<=\\d)v[2-9])(?=" + FILE_EXTENSION.pattern() + ")");
    private static final Pattern NUMBERED_CLIP = Pattern.compile("\\d{1,4}!+" + FILE_EXTENSION.pattern());
    private static final Pattern NUMBER_ONLY = Pattern.compile("\\d{1,3}");
    private static final Pattern LANGUAGE = Pattern.compile("([国粤台日英双]语|[港台日韩]版)版?");
    private static final String RELEASE_EPISODE = "s\\d{1,4}e(\\d{1,4})";
    private static final Pattern NUMERIC_TITLE = Pattern.compile("^\\d-\\d-\\d[ ._:-]+(?:[a-z]+[ ._:-]+)+(?=" + RELEASE_EPISODE + "(?!\\d))");
    private static final Pattern RELEASE_EPISODES = Pattern.compile("(?<![a-z0-9])" + RELEASE_EPISODE + "(?:e\\d{1,4})*+(?![a-z0-9])");
    private static final String RELEASE_TAG = "web[-.]?dl|webrip|bluray|uhdtv|hdtv|h\\.?26[45]|x26[45]|2160p|1080p|720p|4k|hevc|avc"
            + "|(?:aac|ddp?|e?ac3|flac)(?:[257]\\.[01])?|[257]\\.[01]|\\d{1,2}audios|hifi|atmos|dv|dovi|hdr10\\+?|hdr|vivid|sdr|(?:8|10)bit|(?:24|25|30|50|60|120)fps"
            + "|nf|netflix|amzn|dsnp|atvp|hmax|maxplus|gagaoolala";
    private static final Pattern RELEASE_NAME = Pattern.compile("(?:.*[\\s._-])?(" + RELEASE_EPISODE + ")(?:" + REPEATED_EPISODE.pattern() + ")?(?:[. _-]+(?:19|20)\\d{2})?"
            + "(?:[. _-]+(?:" + RELEASE_TAG + "))+(?:-(?!(?:e|ep|part|cd|disc|disk|v)\\d)[a-z0-9]+)?");

    private static final Pattern VERSION = Pattern.compile("國語|国语|粵語|粤语|台語|台语|日語|日语|英語|英语|配音|雙語|双语|未刪減|未删减|加長|加长|上半|下半|版"
            + "|加更|純享|纯享|花絮|彩蛋|直拍|特輯|特辑|超前企劃|超前企划"
            + "|\\b(?:dub(?:bed)?|subbed|uncut|extended|remastered|cut|part|special|unrated|uncensored)\\b");
    private static final Pattern EXTRA = Pattern.compile("純享|纯享|加更|花絮|彩蛋|直拍|特輯|特辑|超前[企搶抢]|幕後|幕后|先導|先导|預告|预告|福利篇|\\b(?:trailer|sample)\\b");
    private static final Pattern MOVIE_TYPE = Pattern.compile("(?:电影|電影|movie|film|(?:动作|動作|喜剧|喜劇|爱情|愛情|科幻|恐怖|剧情|劇情|战争|戰爭|动画|動畫|悬疑|懸疑|犯罪|奇幻)片)");
    private static final Pattern MOVIE_SEGMENT = Pattern.compile("(?:^\\d{1,3}(?:[. _-]|$)|^\\d{6,8}$|[上下][集部篇]|(?:^|[ ._-])[上中下]$|\\([上中下]\\)|[搶抢]先"
            + "|^\\d{1,4}x\\d{1,4}(?=$|[ ._-])|(?:^|[ ._-])(?:part|cd|disc|disk|e(?:p)?|tc|ts|camrip)\\s*\\d*(?=$|[ ._-]|中字)|第\\s*" + ORDINAL + "\\s*[集話话期季部])");
    private static final Pattern MOVIE_TITLE_NUMBER = Pattern.compile("^(.+?\\D)[\\s._·-]*([1-9]\\d?)$");
    private static final Pattern MOVIE_FILE_NUMBER = Pattern.compile("^[\\s._·-]*([1-9]\\d?)(?!\\d)");
    private static final Pattern SPLIT_FILE = Pattern.compile("(?<![a-z])(?:cd|disc|disk|part)\\s*\\d+|\\d[集话期]?\\s*[-~–—至到/]\\s*(?!" + QUALITY + ")(?:ep?|第)?\\d++(?!\\s+\\d)");
    private static final String SEPARATOR = "[\\s._/·-]";
    private static final String QUALITY_LIST = "\\s*" + QUALITY + "(?:" + SEPARATOR + "++" + QUALITY + ")*\\s*";
    private static final String BRACKETED_QUALITY = "(?:\\[" + QUALITY_LIST + "\\]|\\(" + QUALITY_LIST + "\\)|〖" + QUALITY_LIST + "〗)";
    private static final Pattern QUALITY_PREFIX = Pattern.compile("^(?:" + BRACKETED_QUALITY + SEPARATOR + "*+|" + QUALITY + SEPARATOR + "++)+");
    private static final Pattern QUALITY_SUFFIX = Pattern.compile("(?:" + SEPARATOR + "*+" + BRACKETED_QUALITY + "|(?:" + SEPARATOR + "++|(?<=[集話话期上中下]))" + QUALITY + ")+$");
    private static final Pattern FULL_VIDEO_LABEL = Pattern.compile("(?:立即播放|在线播放|線上播放|正片|全片|電影|电影|(?:hd|sd|fhd|uhd|bd|高清|超清|標清|标清|藍光|蓝光|" + QUALITY + ")(?:\\s*(?:中字|中文字幕))?|中字|中文字幕)");
    private static final int NO_SEASON = -1;
    private static final int UNCERTAIN_SEASON = -2;
    private static final int SAME_PERIOD = 1;
    private static final int SAME_STEM = 2;
    private static final int SAME_FILE = 3;
    private static final int EXACT_FILE = 4;

    @Nullable
    public static EpisodeIdentity from(String name, String line, String title) {
        String label = normalize(line);
        return isMainEpisodeLabel(label) ? parse(name, normalize(title), label, true) : null;
    }

    static boolean isNumber(String name) {
        return NUMBER_ONLY.matcher(name).matches();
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

    @Nullable
    public static Match findSaved(List<Flag> flags, History history) {
        return findResume(flags, history.getVodRemarks(), history.getVodFlag(), history.getVodName(), history.getEpisodeUrl());
    }

    @Nullable
    public static Match findResume(List<Flag> flags, String name, String line, String title) {
        return findResume(flags, name, line, title, "");
    }

    @Nullable
    private static Match findResume(List<Flag> flags, String remarks, @Nullable String flag, String vodName, String id) {
        Flag preferred = null;
        for (Flag item : flags) {
            if (!item.getFlag().equals(flag)) continue;
            Episode episode = item.findById(id);
            if (episode != null) return new Match(item, episode);
            preferred = item;
            break;
        }
        if (SourceUrl.isResolved(id)) return null;
        String original = savedLabel(remarks);
        String name = Util.removeSize(original).trim();
        if (name.isEmpty()) return null;
        String line = savedLabel(flag);
        String title = savedLabel(vodName);
        if (preferred != null && flags.get(0) != preferred) {
            flags = new ArrayList<>(flags);
            flags.remove(preferred);
            flags.add(0, preferred);
        }
        Match match = findFile(flags, original, name, seasonOfLine(line, title), title);
        if (match != null && isFileMatch(name, match.episode)) return match;
        EpisodeIdentity identity = savedIdentity(name, line, title);
        if (identity == null) return null;
        return match != null ? match : identity.findNumber(flags, preferred, language(name, line), title);
    }

    private static boolean isFileMatch(String name, Episode episode) {
        if (FILE_EXTENSION.matcher(name).find()) return true;
        return !FULL_VIDEO_LABEL.matcher(name).matches() && FILE_EXTENSION.matcher(savedLabel(episode.getName())).find();
    }

    @Nullable
    private static Match findFile(List<Flag> flags, String original, String name, int season, String title) {
        String stem = fileStem(name);
        String lastWord = stem.substring(stem.lastIndexOf(' ') + 1);
        String period = periodFilename(stem);
        Match result = null;
        int best = 0;
        for (Flag flag : flags) {
            if (season != NO_SEASON && !compatibleSeason(season, seasonOfLine(savedLabel(flag.getShow()), title))) continue;
            Episode selected = null;
            int rank = 0;
            for (Episode episode : flag.getEpisodes()) {
                if (!canResumeByName(episode)) continue;
                String label = savedLabel(episode.getName());
                int score = EXACT_FILE;
                if (!original.equals(label)) {
                    if (rank == EXACT_FILE || best == SAME_FILE) continue;
                    if (!label.contains(lastWord) && (period.isEmpty() || !label.contains("期"))) continue;
                    score = fileRank(label, name, stem, period);
                }
                if (score <= best || score < rank) continue;
                selected = score == rank ? null : episode;
                rank = score;
                if (rank == EXACT_FILE && selected == null) break;
            }
            if (selected == null) continue;
            result = new Match(flag, selected);
            if (rank == EXACT_FILE) return result;
            best = rank;
        }
        return result;
    }

    private static int fileRank(String label, String name, String stem, String period) {
        String file = Util.removeSize(label).trim();
        if (name.equals(file)) return SAME_FILE;
        String current = fileStem(file);
        if (!stem.isEmpty() && stem.equals(current)) return SAME_STEM;
        return !period.isEmpty() && period.equals(periodFilename(current)) ? SAME_PERIOD : 0;
    }

    private static String periodFilename(String stem) {
        if (!stem.contains("期")) return "";
        Matcher period = PERIOD.matcher(stem);
        if (!period.find() || period.start() == 0 && period.end() == stem.length()) return "";
        int number = ordinal(period.group(3));
        if (number <= 0) return "";
        String prefix = stem.substring(0, period.start(3));
        Matcher date = DATE.matcher(prefix);
        if (date.find()) {
            if (parseDate(date.group()) == null) return "";
            prefix = date.replaceFirst(dateDigits(date.group()));
        }
        return prefix + number + stem.substring(period.end(3));
    }

    public static boolean canResumeByName(Episode episode) {
        if (episode.hasGeneratedName() || episode.getUrl().isEmpty() || SourceUrl.isResolved(episode.getUrl())) return false;
        return episode.getDesc().isEmpty() || isMainEpisodeLabel(withoutLanguage(savedLabel(episode.getDesc())));
    }

    private int conflictKey(String name) {
        boolean period = date == null && "".equals(part);
        if (!period && season != NO_SEASON) return NO_SEASON;
        Matcher matcher = (period ? DATE : FILE_SEASON).matcher(name);
        if (!matcher.find()) return NO_SEASON;
        return period ? Integer.parseInt(dateDigits(matcher.group())) : seasonNumber(matcher);
    }

    private boolean matchesNumber(@Nullable EpisodeIdentity candidate) {
        return candidate != null && number == candidate.number && Objects.toString(part, "").equals(Objects.toString(candidate.part, "")) && compatibleDate(candidate);
    }

    private record Candidate(Episode episode, String name) {}

    @Nullable
    private Match findNumber(List<Flag> flags, @Nullable Flag preferred, String language, String title) {
        for (Flag flag : flags) {
            List<Candidate> candidates = new ArrayList<>();
            int first = NO_SEASON;
            int count = 0;
            for (Episode episode : flag.getEpisodes()) {
                int cached = episode.getNumber();
                if (cached > 0 && cached != number) continue;
                if (!canResumeByName(episode)) continue;
                String name = Util.removeSize(savedLabel(episode.getName())).trim();
                if (cached == number) count++;
                if (flag == preferred && cached == number) {
                    int key = conflictKey(name);
                    if (key != NO_SEASON && first != NO_SEASON && first != key) return null;
                    if (key != NO_SEASON) first = key;
                }
                candidates.add(new Candidate(episode, name));
            }
            if (candidates.isEmpty()) continue;
            Episode episode = selectNumber(candidates, savedLabel(flag.getShow()), title, language, count == 1);
            if (episode != null) return new Match(flag, episode);
        }
        return null;
    }

    @Nullable
    private Episode selectNumber(List<Candidate> candidates, String line, String title, String language, boolean unique) {
        List<Candidate> matches = new ArrayList<>();
        boolean knownSeason = false;
        for (Candidate file : candidates) {
            int cached = file.episode.getNumber();
            EpisodeIdentity candidate = savedIdentity(file.name, line, title, cached, unique && cached == number && part != null);
            if (!matchesNumber(candidate)) continue;
            if (season != NO_SEASON && candidate.season != NO_SEASON) {
                if (!knownSeason) matches.clear();
                knownSeason = true;
                if (season != candidate.season) continue;
            } else if (knownSeason) {
                continue;
            }
            matches.add(file);
        }
        if (matches.size() > 1 && !language.isEmpty()) matches.removeIf(file -> !language.equals(language(file.name, line)));
        if (matches.size() == 1) return matches.get(0).episode;
        if (matches.isEmpty() || part != null || date != null) return null;
        return selectOriginal(matches, title);
    }

    @Nullable
    private static Episode selectOriginal(List<Candidate> matches, String title) {
        String base = null;
        Episode original = null;
        for (int i = 0; i < matches.size(); i++) {
            Candidate file = matches.get(i);
            if (matches.size() == 2 && isNumber(fileStem(file.name))) {
                Candidate other = matches.get(1 - i);
                if (isTitledEpisode(other.name, title)) return other.episode;
            }
            String name = FILE_COPY.matcher(file.name).replaceFirst("");
            if (base != null && !base.equals(name)) return null;
            base = name;
            if (!name.equals(file.name)) continue;
            if (original != null) return null;
            original = file.episode;
        }
        return original;
    }

    private static boolean isTitledEpisode(String name, String title) {
        String suffix = stripTitle(name, title);
        return !suffix.equals(name) && EPISODE.matcher(suffix).lookingAt() && !FILE_SEASON.matcher(suffix).find() && !DATE.matcher(suffix).find() && !LANGUAGE.matcher(suffix).find();
    }

    private static boolean compatibleSeason(int season, int current) {
        return season == NO_SEASON || current == NO_SEASON || season == current;
    }

    @Nullable
    static EpisodeIdentity fromHistory(History history) {
        return savedIdentity(Util.removeSize(savedLabel(history.getVodRemarks())).trim(), savedLabel(history.getVodFlag()), savedLabel(history.getVodName()));
    }

    @Nullable
    private static EpisodeIdentity savedIdentity(String name, String line, String title) {
        return savedIdentity(name, line, title, -1, false);
    }

    @Nullable
    private static EpisodeIdentity savedIdentity(String name, String line, String title, int number, boolean uniquePeriod) {
        if (NUMBERED_CLIP.matcher(name).matches()) return null;
        String file = filenameLabel(withoutLanguage(name));
        if (!isMainEpisodeLabel(file) || !isMainEpisodeLabel(withoutLanguage(line))) return null;
        int season = seasonOfLine(line, title);
        if (season == UNCERTAIN_SEASON) return null;
        String label = stripQualityLabels(file);
        if (isNumber(label)) return create(null, label, season, null, null);
        EpisodeIdentity identity = parseFile(file, label, title, season, true);
        if (identity != null) return identity;
        Matcher fileSeason = FILE_SEASON.matcher(label);
        while (fileSeason.find()) {
            int current = seasonNumber(fileSeason);
            if (!compatibleSeason(season, current)) return null;
            season = current;
        }
        Matcher period = PERIOD.matcher(label);
        if (period.find()) return savedPeriod(label, season, period, uniquePeriod);
        return savedEpisode(label, season, number);
    }

    @Nullable
    private static EpisodeIdentity savedPeriod(String label, int season, Matcher period, boolean unique) {
        if (PERIOD_EXTRA.matcher(label).find()) return null;
        if ((period.group(4) != null || period.group(5) != null) && label.startsWith("_", period.end())) label = label.substring(0, period.end()) + ":" + label.substring(period.end() + 1);
        Matcher prefix = SAVED_PERIOD_DATE.matcher(label);
        if (prefix.find()) return parseDatedPeriod(label, season, true, prefix);
        if (!unique || period.end() != label.length()) return null;
        Matcher marker = DATE.matcher(label);
        LocalDate date = null;
        if (marker.find()) {
            date = parseDate(marker.group());
            if (date == null || marker.find()) return null;
            label = marker.replaceFirst(" ");
        }
        return SPLIT_FILE.matcher(label).find() ? null : parsePeriod(period, season, date);
    }

    @Nullable
    private static EpisodeIdentity savedEpisode(String label, int season, int number) {
        Matcher prefix = PERIOD_DATE.matcher(label);
        LocalDate date = null;
        if (prefix.find()) {
            if (!EPISODE.matcher(label.substring(prefix.end())).matches()) return null;
            date = parseDate(prefix.group(1));
            if (date == null) return null;
            label = prefix.replaceFirst(" ");
        } else {
            Matcher tail = TRAILING_DATE.matcher(label);
            if (tail.find()) {
                date = parseDate(tail.group(1));
                if (date == null) return null;
                label = label.substring(0, tail.start()).trim();
            }
        }
        Matcher index = EPISODE_INDEX.matcher(label);
        if (index.find()) {
            if (ordinal(index.group(1)) != ordinal(index.group(2))) return null;
            label = label.substring(index.end());
        }
        if (isSplitFile(label)) return null;
        if (number <= 0) number = Util.getNumber(label);
        return number > 0 ? new EpisodeIdentity(season, number, null, date) : null;
    }

    private static boolean isSplitFile(String label) {
        Matcher split = SPLIT_FILE.matcher(label);
        if (!split.find()) return false;
        Matcher title = NUMERIC_TITLE.matcher(label);
        if (title.find() && !split.find(title.end())) return false;
        Matcher episode = EPISODE.matcher(label);
        if (!episode.find() || split.start() < episode.start()) return true;
        String number = episode.group(3) == null ? episode.group(4) : episode.group(3);
        return !repeatsNumber(label.substring(episode.end()), number);
    }

    private static int seasonNumber(Matcher matcher) {
        return ordinal(matcher.group(1) == null ? matcher.group(2) : matcher.group(1));
    }

    private static String withoutLanguage(String label) {
        return LANGUAGE.matcher(label).replaceAll("").trim();
    }

    private static String language(String name, String line) {
        Matcher matcher = LANGUAGE.matcher(name + " " + line);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String savedLabel(@Nullable String name) {
        return name == null ? "" : Trans.t2s(false, normalize(name)).replace('髮', '发');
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

    static boolean isExtra(String label) {
        return EXTRA.matcher(normalize(label)).find();
    }

    private boolean compatibleDate(EpisodeIdentity episode) {
        return date == null || episode.date == null || date.equals(episode.date);
    }

    private static int seasonOfLine(String line) {
        String label = stripQualityLabels(line);
        Matcher matcher = EXACT_SEASON.matcher(label);
        if (matcher.matches()) return seasonNumber(matcher);
        matcher = TRAILING_SEASON.matcher(label);
        if (matcher.find() && !SEASON_LINE.matcher(label.substring(0, matcher.start())).find()) return seasonNumber(matcher);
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
        return !VERSION.matcher(label).find() && !EXTRA.matcher(label).find();
    }

    private boolean hasReleaseNumber(String label, int season) {
        Matcher numbers = RELEASE_EPISODES.matcher(label);
        while (numbers.find()) if (sameNumber(parseLabel(numbers.group(), season, true))) return true;
        return false;
    }

    private static String normalize(String value) {
        String name = Normalizer.normalize(value, Normalizer.Form.NFKC).replace("\u200e", "").replace("\u200f", "").trim();
        return SPACE.matcher(name).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    static String episodeLabel(String label) {
        return stripQualityLabels(filenameLabel(label));
    }

    private static String filenameLabel(String name) {
        return fileStem(normalize(name));
    }

    private static String fileStem(String name) {
        return FILE_EXTENSION.matcher(name).replaceFirst("").trim();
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

    String shortName() {
        if (part != null) return (season < 0 ? "" : "第" + season + "季") + "第" + number + "期" + part;
        return season < 0 ? "E" + number : String.format(Locale.ROOT, "S%02dE%02d", season, number);
    }

    @Nullable
    private static EpisodeIdentity parse(String name, String title, String line, boolean entireName) {
        int season = seasonOfLine(line, title);
        if (season == UNCERTAIN_SEASON) return null;
        String file = filenameLabel(name);
        if (EXTRA.matcher(file).find()) return null;
        String label = stripQualityLabels(file);
        if (season > 0 && isNumber(label) && seasonOfLine(line) == season) return create(null, label, season, null, null);
        return parseFile(file, label, title, season, entireName);
    }

    @Nullable
    private static EpisodeIdentity parseFile(String file, String label, String title, int season, boolean entireName) {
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

    private static String dateDigits(String date) {
        String digits = date.replace("-", "").replace(".", "");
        return digits.length() == 6 ? "20" + digits : digits;
    }

    @Nullable
    private static EpisodeIdentity parseDatedPeriod(String label, int lineSeason, boolean entireName, Matcher prefix) {
        String suffix = label.substring(prefix.end());
        Matcher period = PERIOD.matcher(suffix);
        if (!matchesPeriod(period, suffix, entireName)) return null;
        LocalDate date = parseDate(prefix.group(1));
        return date == null ? null : parsePeriod(period, lineSeason, date);
    }

    @Nullable
    private static LocalDate parseDate(String value) {
        try {
            String digits = dateDigits(value);
            return LocalDate.of(ordinal(digits.substring(0, 4)), ordinal(digits.substring(4, 6)), ordinal(digits.substring(6)));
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
        return Util.parseOrdinal(value, UNCERTAIN_SEASON);
    }
}
