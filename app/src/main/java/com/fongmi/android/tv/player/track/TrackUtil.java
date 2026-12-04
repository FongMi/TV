package com.fongmi.android.tv.player.track;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.TrackSelectionMatcher;
import androidx.media3.common.util.TrackSelectionRestorer;

import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.setting.OutputSetting;

import java.util.List;
import java.util.StringJoiner;

public class TrackUtil {

    public static TrackSelectionParameters buildSelectionParameters(TrackSelectionParameters.Builder builder) {
        if (OutputSetting.isPreferAAC()) builder.setPreferredAudioMimeType(MimeTypes.AUDIO_AAC);
        builder.setPreferredTextLanguages(LangUtil.getPreferredTextLanguages());
        return builder.setForceHighestSupportedBitrate(true).build();
    }

    public static String describeFormat(Format format) {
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

    public static int count(Tracks tracks, int type) {
        return tracks.getGroups().stream().filter(trackGroup -> trackGroup.getType() == type).mapToInt(trackGroup -> trackGroup.length).sum();
    }

    public static Track createTrack(int type, String name, Format format, int ordinal) {
        Track track = new Track(type, name, describeFormat(format));
        track.setLabel(format.label);
        track.setLanguage(format.language);
        track.setMimeType(format.sampleMimeType);
        track.setOrdinal(ordinal);
        return track;
    }

    @Nullable
    public static Track fromSelection(Tracks tracks, TrackSelectionOverride selection, int role) {
        if (selection.trackIndices.size() != 1) return null;
        int selectionIndex = selection.trackIndices.get(0);
        int ordinal = 0;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != selection.getType()) continue;
            for (int i = 0; i < group.length; i++) {
                if (group.getMediaTrackGroup().equals(selection.mediaTrackGroup) && i == selectionIndex) return createSelectedTrack(group, i, ordinal, role);
                ordinal++;
            }
        }
        return null;
    }

    private static Track createSelectedTrack(Tracks.Group group, int index, int ordinal, int role) {
        Format format = group.getTrackFormat(index);
        String name = format.label == null ? "" : format.label;
        Track track = createTrack(group.getType(), name, format, ordinal);
        track.setRole(role);
        track.setSelected(true);
        return track;
    }

    public static void reset(Player player) {
        TrackSelectionParameters parameters = player.getTrackSelectionParameters().buildUpon().clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build();
        player.setTrackSelectionParameters(parameters);
    }

    @Nullable
    public static TrackSelectionOverride findSelection(Player player, Track track) {
        return findSelection(player.getCurrentTracks(), track);
    }

    @Nullable
    private static TrackSelectionOverride findSelection(Tracks tracks, Track track) {
        String signature = track.getFormat();
        return TrackSelectionMatcher.find(tracks, track.getType(), track.getOrdinal(), track.getLabel(), track.getLanguage(), track.getMimeType(), format -> signature != null && signature.equals(describeFormat(format)));
    }

    public static void setTrackSelection(Player player, TrackSelectionOverride override) {
        TrackSelectionParameters.Builder builder = player.getTrackSelectionParameters().buildUpon().setOverrideForType(override);
        if (override.getType() == C.TRACK_TYPE_TEXT && !override.trackIndices.isEmpty()) builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
        player.setTrackSelectionParameters(builder.build());
    }

    @Nullable
    public static TrackSelectionOverride findRestorationOverride(Tracks tracks, Track track) {
        if (track.isSecondary()) return null;
        TrackSelectionOverride selection = findSelection(tracks, track);
        if (selection != null) return track.isSelected() ? selection : new TrackSelectionOverride(selection.mediaTrackGroup, List.of());
        if (track.isSelected() || track.getType() != C.TRACK_TYPE_TEXT) return null;
        for (Tracks.Group group : tracks.getGroups()) if (group.getType() == C.TRACK_TYPE_TEXT) return new TrackSelectionOverride(group.getMediaTrackGroup(), List.of());
        return null;
    }

    public static TrackSelectionRestorer.Selection toTrackRestoration(Track track) {
        return new TrackSelectionRestorer.Selection(track.getType(), track.isSecondary(), track.isSelected(), tracks -> track.isSecondary() ? findSelection(tracks, track) : findRestorationOverride(tracks, track));
    }
}
