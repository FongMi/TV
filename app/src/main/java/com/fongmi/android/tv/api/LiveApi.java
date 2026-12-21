package com.fongmi.android.tv.api;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.loader.BaseLoader;
import com.fongmi.android.tv.api.parser.EpgParser;
import com.fongmi.android.tv.api.parser.LiveParser;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.utils.Formatters;
import com.github.catvod.net.OkHttp;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Response;

public class LiveApi {

    private static final String TAG = LiveApi.class.getSimpleName();
    private static final String EPG_DATE = "{date}";
    private static final int XML_HISTORY_DAYS = 3;
    private static final long XML_HISTORY_BUDGET = TimeUnit.MILLISECONDS.toNanos(Constant.TIMEOUT_EPG - 500);

    public static void parse(@NonNull Live item) throws Exception {
        LiveParser.start(item.recent());
        item.getGroups().removeIf(Group::isEmpty);
        if (item.getGroups().isEmpty() || item.getGroups().get(0).isKeep()) return;
        item.getGroups().add(0, Group.create(R.string.keep));
        LiveConfig.get().applyKeepsToGroups(item.getGroups());
    }

    public static boolean parseXml(@NonNull Live item) {
        boolean parsed = false;
        for (String url : item.getEpgXml()) parsed |= startXml(item, url);
        return parsed;
    }

    @NonNull
    public static Epg getEpg(@NonNull Channel item, @NonNull ZoneId zoneId) {
        String source = item.getEpg();
        if (source.startsWith("http")) loadEpg(item, source, zoneId);
        return item.getGuide(zoneId).selected();
    }

    @NonNull
    public static Result getUrl(@NonNull Channel item) throws Exception {
        Result result = resolveUrl(item);
        item.applyAuth(result);
        return result;
    }

    @NonNull
    public static Result getUrl(@NonNull Channel item, @NonNull EpgData data) throws Exception {
        Result result = resolveUrl(item);
        if (Source.isPush(result.getUrl().v())) return result;
        result.setTimeshift(null);
        result.setUrl(item.getCatchup().format(result.getRealUrl(), data));
        BaseLoader.get().requireProxy(result.getRealUrl());
        if (item.isRtsp()) result.setRtspRange(RtspMediaSource.formatClockRange(data.getStartTime(), data.getEndTime()));
        item.applyAuth(result);
        return result;
    }

    private static Result resolveUrl(Channel item) throws Exception {
        Source.get().stop();
        Result result = item.result();
        result.setUrl(Source.get().fetch(result));
        return result;
    }

    private static boolean startXml(Live item, String url) {
        try {
            EpgParser.start(item, url);
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    private static void loadEpg(Channel item, String source, ZoneId zoneId) {
        LocalDate today = LocalDate.now(zoneId);
        if (source.contains(EPG_DATE)) loadDatedEpg(item, source, today, zoneId);
        else loadSharedEpg(item, source, today, zoneId);
    }

    private static void loadDatedEpg(Channel item, String source, LocalDate today, ZoneId zoneId) {
        long historyDeadline = System.nanoTime() + XML_HISTORY_BUDGET;
        for (int offset = -1; offset <= 1; offset++) {
            if (Thread.currentThread().isInterrupted()) return;
            String date = today.plusDays(offset).format(Formatters.DATE);
            if (!hasEpgDay(item, date)) loadEpgDay(item, source, date, zoneId);
        }
        if (item.hasXmlEpgApi(source)) loadXmlHistory(item, source, today, zoneId, historyDeadline);
    }

    private static void loadEpgDay(Channel item, String source, String date, ZoneId zoneId) {
        List<Epg> days = Epg.parseDays(OkHttp.string(source.replace(EPG_DATE, date)), item.getTvgId(), zoneId);
        if (days.isEmpty() || Thread.currentThread().isInterrupted()) return;
        if (!days.get(0).isXml()) {
            item.setData(days.get(0));
            return;
        }
        item.setXmlEpgApi(source);
        for (Epg epg : days) if (epg.equal(date)) item.setData(epg);
    }

    private static void loadSharedEpg(Channel item, String source, LocalDate today, ZoneId zoneId) {
        if (Thread.currentThread().isInterrupted() || hasEpgWindow(item, today)) return;
        List<Epg> days = Epg.parseDays(OkHttp.string(source), item.getTvgId(), zoneId);
        if (days.isEmpty() || Thread.currentThread().isInterrupted()) return;
        if (days.get(0).isXml()) item.setXmlData(days, false);
        else item.setData(days.get(0));
    }

    private static boolean hasEpgWindow(Channel item, LocalDate today) {
        for (int offset = -1; offset <= 1; offset++) if (!hasEpgDay(item, today.plusDays(offset).format(Formatters.DATE))) return false;
        return true;
    }

    private static void loadXmlHistory(Channel item, String source, LocalDate today, ZoneId zoneId, long deadline) {
        for (int offset = -2; offset >= -XML_HISTORY_DAYS; offset--) {
            if (deadline - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) return;
            String date = today.plusDays(offset).format(Formatters.DATE);
            if (hasEpgDay(item, date)) continue;
            String xml = readXmlHistory(source.replace(EPG_DATE, date), deadline);
            if (xml.isEmpty()) continue;
            Epg epg = EpgParser.getEpgDays(xml, item.getTvgId(), zoneId).get(date);
            if (Thread.currentThread().isInterrupted()) return;
            if (epg != null) item.setData(epg);
        }
    }

    private static String readXmlHistory(String url, long deadline) {
        Call call = OkHttp.newCall(url);
        call.timeout().deadlineNanoTime(deadline);
        try (Response response = call.execute()) {
            return response.body().string();
        } catch (IOException e) {
            Log.w(TAG, "XML EPG history request failed", e);
            return "";
        }
    }

    private static boolean hasEpgDay(Channel item, String date) {
        return item.getDataList().stream().anyMatch(epg -> epg.equal(date));
    }
}
