package com.fongmi.android.tv.api.config;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.KeepUpdater;
import com.fongmi.android.tv.api.loader.BaseLoader;
import com.fongmi.android.tv.api.node.NodeRuntime;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Depot;
import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.bean.Rule;
import com.fongmi.android.tv.bean.Service;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.bean.Doh;
import com.github.catvod.bean.Header;
import com.github.catvod.bean.Proxy;
import com.github.catvod.net.OkHttp;
import com.github.catvod.runtime.NodeRuntimeApi;
import com.github.catvod.utils.Decoder;
import com.github.catvod.utils.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Function;
import java.util.stream.Collectors;

public class VodConfig extends BaseConfig {

    private static final String TAG = VodConfig.class.getSimpleName();

    private Site home;
    private String wall;
    private Parse parse;
    private List<Doh> doh;
    private List<Rule> rules;
    private List<Site> sites;
    private List<String> ads;
    private List<String> flags;
    private List<Parse> parses;
    private List<Header> headers = List.of();
    private List<Proxy> proxy = List.of();
    private boolean released;
    private Thread siteLoader;

    public static VodConfig get() {
        return Loader.INSTANCE;
    }

    public static int getCid() {
        return get().getConfig().getId();
    }

    public static String getUrl() {
        return get().getConfig().getUrl();
    }

    public static String getDesc() {
        return get().getConfig().getDesc();
    }

    public static int getHomeIndex() {
        return get().getSites().indexOf(get().getHome());
    }

    public static boolean hasParse() {
        return !get().getParses().isEmpty();
    }

    public static void load(Config config, Callback callback) {
        get().clear().config(config).load(callback);
    }

    public VodConfig init() {
        return config(Config.vod());
    }

    public void loadInitialConfig() {
        if (getSelectedConfig() == null && !getConfig().isEmpty()) init().load(new Callback());
    }

    public VodConfig config(Config config) {
        this.config = config;
        return this;
    }

    @Nullable
    public Config getSelectedConfig() {
        return config;
    }

    public Service getService() {
        Config selected = getSelectedConfig();
        return selected == null ? Service.EMPTY : selected.getService();
    }

    public VodConfig clear() {
        return clear(false);
    }

    public void destroy() {
        clear(true);
    }

    private VodConfig clear(boolean exiting) {
        KeepUpdater.cancel();
        ads = null;
        doh = null;
        home = null;
        wall = null;
        parse = null;
        sites = null;
        flags = null;
        rules = null;
        parses = null;
        if (exiting) BaseLoader.get().destroy();
        else BaseLoader.get().clear();
        RuleConfig.get().invalidate();
        return this;
    }

    @Override
    protected String getTag() {
        return TAG;
    }

    @Override
    protected Config defaultConfig() {
        return Config.vod();
    }

    @Override
    protected void cancelLoad() {
        NodeRuntime.get().cancelLoad();
    }

    @Override
    protected void postEvent() {
        super.postEvent();
        ConfigEvent.vod();
    }

    @Override
    protected synchronized void load(Config config) throws Exception {
        load(config, false);
    }

    public VodConfig loadSites(VodConfig vod) throws Exception {
        synchronized (this) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (isLoaded()) return this;
            if (!Server.get().startLocal(vod)) throw new CancellationException();
        }
        vod.loadLocalSites();
        return vod;
    }

    private void loadLocalSites() throws Exception {
        beginSiteLoad();
        try {
            load(config, true);
        } finally {
            endSiteLoad();
        }
    }

    private synchronized void beginSiteLoad() {
        if (released || Thread.currentThread().isInterrupted()) throw new CancellationException();
        siteLoader = Thread.currentThread();
    }

    private synchronized void endSiteLoad() {
        siteLoader = null;
    }

    public synchronized void releaseSites() {
        released = true;
        try {
            cancelSiteLoad();
        } finally {
            OkHttp.responseInterceptor().removeAll(headers);
            OkHttp.selector().removeAll(proxy);
            OkHttp.dns().setLocal(List.of());
        }
    }

    private void cancelSiteLoad() {
        if (siteLoader == null) return;
        siteLoader.interrupt();
        if (NodeRuntime.isConfig(config.getUrl())) cancelLoad();
    }

    @Override
    protected synchronized void setHeaders(List<Header> headers) {
        if (released) throw new CancellationException();
        if (this != get()) this.headers = headers;
        super.setHeaders(headers);
    }

    @Override
    protected synchronized void setProxy(List<Proxy> proxy) {
        if (released) throw new CancellationException();
        if (this != get()) this.proxy = proxy;
        super.setProxy(proxy);
    }

    @Override
    protected synchronized void setHosts(List<String> hosts) {
        if (released) throw new CancellationException();
        if (this == get()) super.setHosts(hosts);
        else OkHttp.dns().setLocal(hosts);
    }

    private void load(Config config, boolean sitesOnly) throws Exception {
        boolean node = NodeRuntime.isConfig(config.getUrl());
        NodeRuntime runtime = NodeRuntime.get();
        if (!node) runtime.clear();
        NodeRuntimeApi.LoadedConfig loaded = null;
        try {
            if (node) loaded = runtime.loadConfig(config.getUrl());
            String json = node ? loaded.json() : Decoder.getJson(UrlUtil.convert(config.getUrl()), TAG);
            JsonObject object = Json.parse(json).getAsJsonObject();
            if (!sitesOnly) runtime.prune(loaded, Config.getAll(VOD).stream().map(Config::getUrl).toList(), config.getUrl());
            checkJson(config, object, loaded, sitesOnly);
        } catch (Throwable e) {
            if (node) runtime.fail(loaded);
            throw e;
        }
    }

    @Override
    protected boolean isLoaded() {
        return !getSites().isEmpty();
    }

    private void checkJson(Config config, JsonObject object, NodeRuntimeApi.LoadedConfig loaded, boolean sitesOnly) throws Exception {
        if (object.has("msg")) throw new Exception(object.get("msg").getAsString());
        if (object.has("urls")) {
            if (sitesOnly) throw new CancellationException();
            parseDepot(config, object, loaded);
            return;
        }
        if (sitesOnly) parseSites(config, object);
        else parseConfig(config, object);
        if (loaded != null) NodeRuntime.get().accept(loaded);
    }

    private void parseSites(Config config, JsonObject object) {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        initList(object);
        initSite(config, object);
    }

    private void parseDepot(Config config, JsonObject object, NodeRuntimeApi.LoadedConfig loaded) throws Exception {
        List<Depot> items = Depot.arrayFrom(object.getAsJsonArray("urls").toString());
        if (items.isEmpty()) throw new Exception("Depot urls is empty");
        if (loaded != null) NodeRuntime.get().accept(loaded);
        List<Config> configs = new ArrayList<>();
        for (Depot item : items) configs.add(Config.find(item, VOD));
        load(this.config = configs.get(0));
        Config.delete(config.getUrl());
    }

    private void parseConfig(Config config, JsonObject object) {
        initList(object);
        initLive(config, object);
        initWall(config, object);
        initSite(config, object);
        initParse(config, object);
        config.setLogo(Json.safeString(object, "logo"));
        config.setNotice(Json.safeString(object, "notice"));
        config.setDanmaku(Json.safeString(object, "danmaku"));
        config.setService(Service.objectFrom(object.get("service")));
    }

    private JsonArray loadArray(JsonObject object, String key) {
        JsonArray items = fetchArray(object, key);
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        return items;
    }

    private void initList(JsonObject object) {
        setHeaders(Header.arrayFrom(loadArray(object, "headers")));
        setProxy(Proxy.arrayFrom(loadArray(object, "proxy")));
        setRules(Rule.arrayFrom(loadArray(object, "rules")));
        setDoh(Doh.arrayFrom(loadArray(object, "doh")));
        setFlags(Json.safeListString(object, "flags"));
        setHosts(Json.safeListString(object, "hosts"));
        setAds(Json.safeListString(object, "ads"));
    }

    private void initLive(Config config, JsonObject object) {
        if (Json.isEmpty(object, "lives")) return;
        Config temp = Config.find(config, LIVE).save();
        boolean sync = LiveConfig.get().needSync(config.getUrl());
        if (sync) LiveConfig.get().config(temp.update()).parse(object);
    }

    private void initWall(Config config, JsonObject object) {
        if (Json.isEmpty(object, "wallpaper")) return;
        this.wall = Json.safeString(object, "wallpaper");
        Config temp = Config.find(wall, config.getName(), WALL).save();
        boolean sync = WallConfig.get().needSync(wall);
        if (sync) WallConfig.get().config(temp.update());
    }

    private void initSite(Config config, JsonObject object) {
        String spider = Json.safeString(object, "spider");
        BaseLoader.get().parseJar(spider, true);
        setSites(Json.safeListElement(object, "sites").stream().map(e -> Site.objectFrom(e, spider)).distinct().collect(Collectors.toCollection(ArrayList::new)));
        Map<String, Site> items = Site.findAll().stream().collect(Collectors.toMap(Site::getKey, Function.identity()));
        getSites().forEach(site -> site.sync(items.get(site.getKey())));
        setHome(config, getSites().isEmpty() ? new Site() : getSites().stream().filter(item -> item.getKey().equals(config.getHome())).findFirst().orElse(getSites().get(0)), false);
    }

    private void initParse(Config config, JsonObject object) {
        setParses(Json.safeListElement(object, "parses").stream().map(Parse::objectFrom).distinct().collect(Collectors.toCollection(ArrayList::new)));
        setParse(config, getParses().isEmpty() ? new Parse() : getParses().stream().filter(item -> item.getName().equals(config.getParse())).findFirst().orElse(getParses().get(0)), false);
    }

    public List<Site> getSites() {
        return sites == null ? Collections.emptyList() : sites;
    }

    private void setSites(List<Site> sites) {
        this.sites = sites;
    }

    public List<Parse> getParses() {
        return parses == null ? Collections.emptyList() : parses;
    }

    private void setParses(List<Parse> parses) {
        if (!parses.isEmpty()) parses.add(0, Parse.god());
        this.parses = parses;
    }

    public List<Doh> getDoh() {
        List<Doh> items = Doh.get(App.get());
        if (doh == null) return items;
        items.removeAll(doh);
        items.addAll(doh);
        return items;
    }

    private void setDoh(List<Doh> doh) {
        this.doh = doh;
    }

    public List<Rule> getRules() {
        return rules == null ? Collections.emptyList() : rules;
    }

    private void setRules(List<Rule> rules) {
        this.rules = rules;
        RuleConfig.get().invalidate();
    }

    public List<Parse> getParses(int type) {
        return getParses().stream().filter(item -> item.getType() == type).toList();
    }

    public List<Parse> getParses(int type, String flag) {
        List<Parse> items = getParses(type);
        List<Parse> filter = items.stream().filter(item -> item.getExt().getFlag().contains(flag)).toList();
        return filter.isEmpty() ? items : filter;
    }

    public List<String> getFlags() {
        return flags == null ? Collections.emptyList() : flags;
    }

    private void setFlags(List<String> flags) {
        this.flags = flags;
    }

    public List<String> getAds() {
        return ads == null ? Collections.emptyList() : ads;
    }

    private void setAds(List<String> ads) {
        this.ads = ads;
        RuleConfig.get().invalidate();
    }

    public Parse getParse() {
        return parse == null ? new Parse() : parse;
    }

    public void setParse(Parse parse) {
        setParse(getConfig(), parse, true);
    }

    public Site getHome() {
        return home == null ? new Site() : home;
    }

    public void setHome(Site site) {
        setHome(getConfig(), site, true);
        RefreshEvent.home();
    }

    public String getWall() {
        return TextUtils.isEmpty(wall) ? "" : wall;
    }

    public Parse getParse(String name) {
        return getParses().stream().filter(item -> item.getName().equals(name)).findFirst().orElse(new Parse());
    }

    public Site getSite(String key) {
        return getSites().stream().filter(item -> item.getKey().equals(key)).findFirst().orElse(new Site());
    }

    private void setParse(Config config, Parse parse, boolean save) {
        this.parse = parse;
        this.parse.setSelected(true);
        config.setParse(parse.getName());
        getParses().forEach(item -> item.setSelected(parse));
        if (save) config.save();
    }

    private void setHome(Config config, Site site, boolean save) {
        home = site;
        home.setSelected(true);
        config.setHome(home.getKey());
        if (save) config.save();
        getSites().forEach(item -> item.setSelected(home));
    }

    private static class Loader {
        static volatile VodConfig INSTANCE = new VodConfig();
    }
}
