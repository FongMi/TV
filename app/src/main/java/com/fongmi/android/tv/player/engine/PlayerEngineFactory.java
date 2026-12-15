package com.fongmi.android.tv.player.engine;

import static com.fongmi.android.tv.player.engine.PlayerEngine.Type.EXO;
import static com.fongmi.android.tv.player.engine.PlayerEngine.Type.MPV;

import android.net.Uri;

import androidx.media3.common.MediaSegment;
import androidx.media3.common.Player;

import com.fongmi.android.tv.player.exo.ExoPlayerEngine;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.mpv.MpvPlayerEngine;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.github.catvod.utils.UriUtil;

import java.util.List;

public final class PlayerEngineFactory {

    public static PlayerEngine create(Player.Listener listener) {
        return create(resolve(), listener);
    }

    public static PlayerEngine create(PlaySpec spec, Player.Listener listener) {
        return create(resolve(spec), listener);
    }

    public static PlayerEngine create(PlayerEngine.Type type, Player.Listener listener) {
        return switch (type) {
            case EXO -> new ExoPlayerEngine(listener);
            case MPV -> new MpvPlayerEngine(listener);
        };
    }

    public static boolean matches(PlayerEngine engine, PlaySpec spec) {
        return engine != null && engine.getType() == resolve(spec) && !engine.needsRebuild();
    }

    public static boolean canPreload(PlayerEngine engine, PlaySpec spec) {
        if (spec.getSabr() != null) return false;
        SourceType source = getSourceType(spec.getUri());
        if (source == SourceType.CMG) return false;
        return engine.getType() == (requiresExo(spec, source) ? EXO : resolve()) && engine.canReuseForPreload();
    }

    private static PlayerEngine.Type resolve(PlaySpec spec) {
        return requiresExo(spec) ? EXO : resolve();
    }

    private static PlayerEngine.Type resolve() {
        return isMpvReady() ? MPV : EXO;
    }

    static boolean requiresExo(PlaySpec spec) {
        return spec.getSabr() != null || requiresExo(spec, getSourceType(spec.getUri()));
    }

    private static boolean requiresExo(PlaySpec spec, SourceType source) {
        if (source != SourceType.DEFAULT || spec.getRtspRange() != null) return true;
        return spec.getDrm() != null && !MpvPlayerEngine.supportsDrm(spec);
    }

    private static SourceType getSourceType(Uri uri) {
        List<MediaSegment> segments = ConcatenatingUrl.parse(uri.toString(), UriUtil::uri);
        if (segments.isEmpty()) return classify(uri);
        SourceType type = SourceType.DEFAULT;
        for (MediaSegment segment : segments) {
            SourceType current = classify(segment.uri);
            if (current == SourceType.CMG) return current;
            if (current == SourceType.SMB) type = current;
        }
        return type;
    }

    private static SourceType classify(Uri uri) {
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
