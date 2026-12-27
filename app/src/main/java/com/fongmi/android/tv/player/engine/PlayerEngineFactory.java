package com.fongmi.android.tv.player.engine;

import static com.fongmi.android.tv.player.engine.PlayerEngine.Type.EXO;
import static com.fongmi.android.tv.player.engine.PlayerEngine.Type.MPV;

import android.net.Uri;

import androidx.media3.common.MediaSegment;
import androidx.media3.common.Player;

import com.fongmi.android.tv.player.exo.ExoPlayerEngine;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.mpv.MpvPlayerEngine;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.github.catvod.utils.UriUtil;

import java.util.List;

public final class PlayerEngineFactory {

    public static PlayerEngine create(Player.Listener listener) {
        return create(preferredType(), listener);
    }

    public static PlayerEngine create(PlaySpec spec, Player.Listener listener, boolean deinterlacingEnabled) {
        return create(resolve(spec), listener, deinterlacingEnabled);
    }

    public static PlayerEngine create(PlayerEngine.Type type, Player.Listener listener) {
        return create(type, listener, false);
    }

    public static PlayerEngine create(PlayerEngine.Type type, Player.Listener listener, boolean deinterlacingEnabled) {
        return switch (type) {
            case EXO -> new ExoPlayerEngine(listener, deinterlacingEnabled);
            case MPV -> new MpvPlayerEngine(listener);
        };
    }

    public static boolean matches(PlayerEngine engine, PlaySpec spec) {
        return engine != null && engine.getType() == resolve(spec) && !engine.needsRebuild();
    }

    public static boolean canPreload(PlayerEngine engine, PlaySpec spec) {
        if (spec.getSabr() != null) return false;
        SourceType source = getSourceType(spec);
        if (source == SourceType.CMG) return false;
        return engine.getType() == (requiresExo(spec, source) ? EXO : preferredType()) && engine.canReuseForPreload();
    }

    private static PlayerEngine.Type resolve(PlaySpec spec) {
        return requiresExo(spec) ? EXO : preferredType();
    }

    public static PlayerEngine.Type preferredType() {
        return isMpvReady() ? MPV : EXO;
    }

    static boolean requiresExo(PlaySpec spec) {
        return requiresExo(spec, getSourceType(spec));
    }

    private static boolean requiresExo(PlaySpec spec, SourceType source) {
        if (source != SourceType.DEFAULT || spec.getRtspRange() != null || spec.hasCustomM3uRequests()) return true;
        return (spec.getDrm() != null || spec.getHlsSampleAesConfig() != null) && !MpvPlayerEngine.supportsDrm(spec);
    }

    private static SourceType getSourceType(PlaySpec spec) {
        Uri uri = spec.getUri();
        List<MediaSegment> segments = spec.getSegments(uri);
        if (segments.isEmpty()) return getSourceType(uri);
        SourceType result = SourceType.DEFAULT;
        for (MediaSegment segment : segments) {
            SourceType type = getSourceType(segment.uri);
            if (type == SourceType.CMG) return type;
            if (type == SourceType.SMB) result = type;
        }
        return result;
    }

    private static SourceType getSourceType(Uri uri) {
        if (MediaItemFactory.getCmgConfiguration(uri) != null) return SourceType.CMG;
        return "smb".equals(UriUtil.scheme(uri)) ? SourceType.SMB : SourceType.DEFAULT;
    }

    private enum SourceType {
        DEFAULT, SMB, CMG
    }

    private static boolean isMpvReady() {
        return PlayerSetting.isMpv() && MpvPlayerEngine.isAvailable();
    }
}
