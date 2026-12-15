package com.fongmi.android.tv.player.media;

import androidx.media3.datasource.cache.CacheKeyFactory;
import androidx.media3.datasource.cache.RequestCacheKeyFactory;

import com.github.catvod.utils.Auth;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

public final class PlaybackCacheKey {

    private static final Map<Auth.Context, String> authScopes = new WeakHashMap<>();

    public static CacheKeyFactory create(Map<String, String> headers, Auth.Context auth) {
        return new RequestCacheKeyFactory("tv", getAuthScope(auth), headers == null ? Map.of() : headers);
    }

    private static synchronized String getAuthScope(Auth.Context auth) {
        if (auth == null || auth == Auth.Context.NONE) return "";
        return authScopes.computeIfAbsent(auth, key -> UUID.randomUUID().toString());
    }
}
