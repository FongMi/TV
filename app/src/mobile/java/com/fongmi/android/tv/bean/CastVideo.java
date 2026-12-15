package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.server.Server;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Util;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;

public record CastVideo(String name, String url, long position, Map<String, String> headers) {

    private static final Pattern HTTP = Pattern.compile("https?://[^/\\\\?#\\s]", Pattern.CASE_INSENSITIVE);

    public static CastVideo create(PlayerManager player, long position) {
        return new CastVideo(player.getMediaTitle(), player.getUrl(), position, player.getHeaders());
    }

    public CastVideo {
        headers = new LinkedHashMap<>(headers);
        url = toRemoteUrl(url);
    }

    public boolean supportsDlna() {
        HttpUrl resource = parse(url);
        return resource != null && !isLoopback(resource.host());
    }

    public static String toRemoteUrl(String url) {
        if (url == null) return null;
        if (url.startsWith("file://")) return fileUrl(url.substring(7));
        HttpUrl resource = parse(url);
        if (resource == null || !isLoopback(resource.host())) return url;
        String ip = Util.getIp();
        return ip.isEmpty() ? url : resource.newBuilder().host(ip).build().toString();
    }

    private static String fileUrl(String path) {
        String root = Path.rootPath();
        if (path.startsWith(root + "/")) path = path.substring(root.length());
        return Server.get().getAddress() + "/file/" + (path.startsWith("/") ? path.substring(1) : path);
    }

    @Nullable
    private static HttpUrl parse(String url) {
        return url != null && HTTP.matcher(url).lookingAt() ? HttpUrl.parse(url) : null;
    }

    private static boolean isLoopback(String host) {
        return host.equals("127.0.0.1") || host.equals("localhost") || host.equals("::1");
    }
}
