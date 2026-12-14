package com.fongmi.android.tv.player.media;

import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.cache.CacheKeyFactory;

import com.github.catvod.utils.Auth;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

public final class PlaybackCacheKey {

    private static final Map<Auth.Context, String> authScopes = new WeakHashMap<>();

    public static CacheKeyFactory create(Map<String, String> headers, Auth.Context auth) {
        Map<String, String> defaults = headers == null ? Map.of() : new HashMap<>(headers);
        String authScope = getAuthScope(auth);
        String prefix = buildPrefix(defaults, authScope);
        return dataSpec -> buildKey(dataSpec, defaults, authScope, prefix);
    }

    private static String buildKey(DataSpec dataSpec, Map<String, String> defaults, String authScope, String prefix) {
        String key = CacheKeyFactory.DEFAULT.buildCacheKey(dataSpec);
        if (dataSpec.httpRequestHeaders.isEmpty()) return prefix + key;
        Map<String, String> effectiveHeaders = new HashMap<>(defaults);
        effectiveHeaders.putAll(dataSpec.httpRequestHeaders);
        return buildPrefix(effectiveHeaders, authScope) + key;
    }

    private static synchronized String getAuthScope(Auth.Context auth) {
        if (auth == null || auth == Auth.Context.NONE) return "";
        return authScopes.computeIfAbsent(auth, key -> UUID.randomUUID().toString());
    }

    private static String buildPrefix(Map<String, String> headers, String authScope) {
        Hasher hash = Hashing.sha256().newHasher();
        putString(hash, authScope);
        new TreeMap<>(headers).forEach((name, value) -> {
            putString(hash, name);
            putString(hash, value);
        });
        return "tv:" + hash.hash() + ":";
    }

    private static void putString(Hasher hash, String value) {
        hash.putInt(value.length()).putUnencodedChars(value);
    }
}
