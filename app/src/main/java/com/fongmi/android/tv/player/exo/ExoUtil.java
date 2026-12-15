package com.fongmi.android.tv.player.exo;

import android.os.Bundle;

import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.LoadControl;

import com.fongmi.android.tv.setting.PlayerSetting;
import com.github.catvod.utils.Auth;

import java.util.HashMap;
import java.util.Map;

final class ExoUtil {

    static LoadControl buildLoadControl() {
        int buffer = PlayerSetting.getBuffer();
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMs(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS * buffer, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS * buffer, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
                .build();
    }

    static Map<String, String> extractHeaders(MediaItem item) {
        Bundle extras = item.requestMetadata.extras;
        if (extras == null) return Map.of();
        Map<String, String> headers = new HashMap<>();
        for (String key : extras.keySet()) {
            String value = extras.getString(key);
            if (value != null) headers.put(key, value);
        }
        return headers;
    }

    static Auth.Context extractAuth(MediaItem item) {
        if (item.localConfiguration == null) return null;
        return item.localConfiguration.tag instanceof Auth.Context auth ? auth : null;
    }
}
