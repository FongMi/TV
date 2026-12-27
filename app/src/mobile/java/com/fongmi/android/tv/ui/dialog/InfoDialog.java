package com.fongmi.android.tv.ui.dialog;

import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.FormatNameUtil;
import androidx.media3.common.util.TrackSelectionMatcher;
import androidx.media3.common.util.TrackSelectionUtil;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogInfoBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.utils.Util;

import java.text.NumberFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

public class InfoDialog extends BaseBottomSheetDialog {

    private final Map<String, String> headers = new LinkedHashMap<>();
    private DialogInfoBinding binding;
    private Format videoFormat;
    private Format audioFormat;
    private String title = "";
    private String url = "";

    public static InfoDialog create(PlayerManager player) {
        InfoDialog dialog = new InfoDialog();
        dialog.title = player.getMediaTitle();
        dialog.readFormats(player);
        String videoId = player.getYouTubeVideoId();
        if (TextUtils.isEmpty(videoId)) {
            String url = player.getUrl();
            dialog.url = TextUtils.isEmpty(url) ? "" : url;
            dialog.headers.putAll(player.getHeaders());
        } else {
            dialog.url = new Uri.Builder().scheme("https").authority("youtu.be").appendPath(videoId).build().toString();
        }
        return dialog;
    }

    private void readFormats(PlayerManager manager) {
        ExoPlayer exo = manager.getExoPlayer();
        Player player = manager.getPlayer();
        if (exo != null) {
            videoFormat = exo.getVideoFormat();
            audioFormat = exo.getAudioFormat();
        } else if (player != null && player.isCommandAvailable(Player.COMMAND_GET_TRACKS)) {
            Tracks tracks = player.getCurrentTracks();
            videoFormat = TrackSelectionMatcher.getFormat(TrackSelectionUtil.getFirstSelectedTrack(tracks, C.TRACK_TYPE_VIDEO));
            audioFormat = TrackSelectionMatcher.getFormat(TrackSelectionUtil.getFirstSelectedTrack(tracks, C.TRACK_TYPE_AUDIO));
        }
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogInfoBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected boolean fillsMaxHeight() {
        return false;
    }

    @Override
    protected void initView() {
        binding.title.setText(title.isEmpty() || title.equals(url) ? getString(R.string.info_title) : title);
        ViewCompat.setAccessibilityHeading(binding.title, true);
        ViewCompat.setAccessibilityPaneTitle(binding.getRoot(), getString(R.string.info_title));
        bindFormats();
        bindConnection();
    }

    @Override
    protected void initEvent() {
        binding.url.setOnClickListener(this::onShare);
        binding.url.setOnLongClickListener(v -> onCopy(url));
        binding.header.setOnLongClickListener(v -> onCopy(binding.header.getText().toString()));
    }

    private void bindConnection() {
        String header = buildHeader();
        binding.connection.setVisibility(url.isEmpty() && header.isEmpty() ? View.GONE : View.VISIBLE);
        binding.url.setText(buildUrl());
        binding.url.setVisibility(url.isEmpty() ? View.GONE : View.VISIBLE);
        binding.header.setText(header);
        binding.header.setVisibility(header.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void onShare(View view) {
        ((Listener) requireActivity()).onShare(title, url, headers);
        dismiss();
    }

    private boolean onCopy(String text) {
        Util.copy(text);
        return true;
    }

    private String buildUrl() {
        return url.startsWith("data") ? url.substring(0, Math.min(url.length(), 128)).concat("...") : url;
    }

    private void bindFormats() {
        String video = videoFormat == null ? "" : buildVideoFormat(videoFormat);
        String audio = audioFormat == null ? "" : buildAudioFormat(audioFormat);
        binding.formats.setFormats(video, audio);
    }

    private String buildVideoFormat(Format format) {
        StringJoiner summary = new StringJoiner(" · ");
        if (format.width > 0 && format.height > 0) summary.add(getString(R.string.info_resolution, format.width, format.height));
        String codec = FormatNameUtil.getSampleMimeTypeDisplayName(format);
        if (!codec.isEmpty()) summary.add(codec);
        String details = summary.toString();
        return details.isEmpty() ? buildVideoFallback(format) : details;
    }

    private String buildVideoFallback(Format format) {
        StringJoiner summary = new StringJoiner(" · ");
        if (format.frameRate > 0) {
            NumberFormat number = NumberFormat.getNumberInstance(getResources().getConfiguration().getLocales().get(0));
            number.setMaximumFractionDigits(2);
            summary.add(number.format(format.frameRate) + " fps");
        }
        if (format.bitrate > 0) summary.add(getString(R.string.info_bitrate, format.bitrate / 1_000_000f));
        return summary.toString();
    }

    private String buildAudioFormat(Format format) {
        String codec = FormatNameUtil.getSampleMimeTypeDisplayName(format);
        String language = getAudioLanguage(format);
        StringJoiner summary = new StringJoiner(" · ");
        if (!codec.isEmpty()) summary.add(codec);
        if (format.channelCount > 0) summary.add(getAudioChannels(format.channelCount));
        if (!language.isEmpty()) summary.add(language);
        if (format.bitrate > 0) summary.add(getString(R.string.info_bitrate, format.bitrate / 1_000_000f));
        return summary.toString();
    }

    private String getAudioLanguage(Format format) {
        if (TextUtils.isEmpty(format.language) || C.LANGUAGE_UNDETERMINED.equals(format.language)) return format.label == null ? "" : format.label;
        Locale displayLocale = getResources().getConfiguration().getLocales().get(0);
        return Locale.forLanguageTag(format.language).getDisplayName(displayLocale);
    }

    private String getAudioChannels(int channelCount) {
        return switch (channelCount) {
            case 1 -> getString(R.string.info_mono);
            case 2 -> getString(R.string.info_stereo);
            case 6 -> getString(R.string.info_surround_channels, "5.1");
            case 8 -> getString(R.string.info_surround_channels, "7.1");
            default -> getString(R.string.info_surround);
        };
    }

    private String buildHeader() {
        StringJoiner lines = new StringJoiner("\n");
        for (Map.Entry<String, String> header : headers.entrySet()) lines.add(header.getKey() + " : " + header.getValue());
        return lines.toString();
    }

    public interface Listener {

        void onShare(CharSequence title, String url, Map<String, String> headers);
    }
}
