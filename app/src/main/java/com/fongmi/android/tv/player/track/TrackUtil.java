package com.fongmi.android.tv.player.track;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;

import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.setting.OutputSetting;

import java.util.Collections;
import java.util.Objects;
import java.util.StringJoiner;

public class TrackUtil {

    private static final String FORMAT_KEY_PREFIX = "media3-format-key:1:";

    public static TrackSelectionParameters buildSelectionParameters(TrackSelectionParameters.Builder builder) {
        if (OutputSetting.isPreferAAC()) builder.setPreferredAudioMimeType(MimeTypes.AUDIO_AAC);
        builder.setPreferredTextLanguages(LangUtil.getPreferredTextLanguages());
        return builder.setForceHighestSupportedBitrate(true).build();
    }

    private static String getFormatKey(Format format) {
        StringBuilder key = new StringBuilder();
        appendKeyField(key, format.id);
        appendKeyField(key, format.label);
        appendKeyField(key, format.codecs);
        appendKeyField(key, format.language);
        appendKeyField(key, format.sampleMimeType);
        appendKeyField(key, format.containerMimeType);
        return key.append(format.width)
                .append(':')
                .append(format.height)
                .append(':')
                .append(format.sampleRate)
                .append(':')
                .append(format.channelCount)
                .append(':')
                .append(format.bitrate)
                .toString();
    }

    private static void appendKeyField(StringBuilder key, @Nullable String value) {
        if (value == null) {
            key.append("-1:");
        } else {
            key.append(value.length()).append(':').append(value);
        }
    }

    private static String describeLegacyFormat(Format format) {
        StringJoiner joiner = new StringJoiner(",");
        if (format.id != null) joiner.add(format.id);
        if (format.label != null) joiner.add(format.label);
        if (format.codecs != null) joiner.add(format.codecs);
        if (format.language != null) joiner.add(format.language);
        if (format.sampleMimeType != null) joiner.add(format.sampleMimeType);
        if (format.containerMimeType != null) joiner.add(format.containerMimeType);
        if (format.width != C.LENGTH_UNSET) joiner.add(String.valueOf(format.width));
        if (format.height != C.LENGTH_UNSET) joiner.add(String.valueOf(format.height));
        if (format.sampleRate != Format.NO_VALUE) joiner.add(String.valueOf(format.sampleRate));
        if (format.channelCount != C.LENGTH_UNSET) joiner.add(String.valueOf(format.channelCount));
        if (format.bitrate != Format.NO_VALUE) joiner.add(String.valueOf(format.bitrate));
        return joiner.toString();
    }

    public static Track createTrack(int type, String name, Format format, int ordinal) {
        Track track = new Track(type, name, FORMAT_KEY_PREFIX + getFormatKey(format));
        track.setLabel(format.label);
        track.setLanguage(format.language);
        track.setMimeType(format.sampleMimeType);
        track.setOrdinal(ordinal);
        return track;
    }

    @Nullable
    public static Track fromSelection(Tracks tracks, TrackSelectionOverride selection, int role) {
        int ordinal = TrackSelectionMatcher.getTrackOrdinal(tracks, selection);
        if (ordinal == C.INDEX_UNSET) return null;
        Format format = selection.mediaTrackGroup.getFormat(selection.trackIndices.get(0));
        String name = format.label == null ? "" : format.label;
        Track track = createTrack(selection.getType(), name, format, ordinal);
        track.setRole(role);
        track.setSelected(true);
        return track;
    }

    @Nullable
    public static TrackSelectionOverride findSelection(Player player, Track track) {
        return findSelection(player.getCurrentTracks(), track);
    }

    @Nullable
    private static TrackSelectionOverride findSelection(Tracks tracks, Track track) {
        return TrackSelectionMatcher.find(tracks, track.getType(), track.getOrdinal(), track.getLabel(), track.getLanguage(), track.getMimeType(), format -> matchesFormat(track, format));
    }

    private static boolean matchesFormat(Track track, Format format) {
        String key = track.getFormat();
        if (key == null) return false;
        if (key.startsWith(FORMAT_KEY_PREFIX)) return key.substring(FORMAT_KEY_PREFIX.length()).equals(getFormatKey(format));
        if (track.getLabel() != null && !Objects.equals(track.getLabel(), format.label)) return false;
        if (track.getLanguage() != null && !Objects.equals(track.getLanguage(), format.language)) return false;
        if (track.getMimeType() != null && !Objects.equals(track.getMimeType(), format.sampleMimeType)) return false;
        return key.equals(describeLegacyFormat(format));
    }

    public static void reset(Player player) {
        TrackSelectionParameters parameters = player.getTrackSelectionParameters().buildUpon().clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build();
        player.setTrackSelectionParameters(parameters);
    }

    public static boolean setTrackSelection(Player player, TrackSelectionOverride override) {
        if (override.trackIndices.size() == 1) return TrackSelectionUtil.selectTrack(player, override.mediaTrackGroup, override.trackIndices.get(0));
        if (!player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return false;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setOverrideForType(override).build());
        return true;
    }

    @Nullable
    public static TrackSelectionOverride findRestorationOverride(Tracks tracks, Track track) {
        if (track.isSecondary()) return null;
        int type = track.getType();
        boolean selected = track.isSelected();
        TrackSelectionOverride selection = TrackSelectionRestorer.resolvePrimaryOverride(tracks, type, selected, findSelection(tracks, track));
        return selection == null && type == C.TRACK_TYPE_VIDEO && !selected ? findDisabledVideoOverride(tracks) : selection;
    }

    @Nullable
    private static TrackSelectionOverride findDisabledVideoOverride(Tracks tracks) {
        for (Tracks.Group group : tracks.getGroups()) if (group.getType() == C.TRACK_TYPE_VIDEO) return new TrackSelectionOverride(group.getMediaTrackGroup(), Collections.emptyList());
        return null;
    }

    public static TrackSelectionRestorer.Selection toTrackRestoration(Track track) {
        return new TrackSelectionRestorer.Selection(track.getType(), track.isSecondary(), track.isSelected(), tracks -> track.isSecondary() ? findSelection(tracks, track) : findRestorationOverride(tracks, track));
    }
}
