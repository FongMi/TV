package com.fongmi.android.tv.ui.dialog;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.C;
import androidx.media3.common.ColorInfo;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.ui.DefaultTrackNameProvider;
import androidx.media3.ui.TrackNameProvider;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.bean.Url;
import com.fongmi.android.tv.databinding.DialogTrackBinding;
import com.fongmi.android.tv.playback.vod.VodPlaybackController;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.track.TrackUtil;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.adapter.TrackAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

import java.util.ArrayList;
import java.util.List;

public final class TrackDialog extends BaseListSheetDialog implements Player.Listener {

    private final TrackNameProvider provider;
    private DialogTrackBinding binding;
    private PlayerManager player;
    private Player observedPlayer;
    private Uri pendingSubtitle;
    private int type;

    public TrackDialog() {
        this.provider = new DefaultTrackNameProvider(App.get().getResources());
    }

    public static TrackDialog create() {
        return new TrackDialog();
    }

    public TrackDialog type(int type) {
        Bundle arguments = new Bundle();
        arguments.putInt("type", type);
        setArguments(arguments);
        return this;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        type = requireArguments().getInt("type");
        if (savedInstanceState != null) pendingSubtitle = savedInstanceState.getParcelable("subtitle");
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelable("subtitle", pendingSubtitle);
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof TrackDialog) return;
        showNow(manager, null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogTrackBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected void initView() {
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        PlaybackDialog.observe(this, this::bindPlayer);
    }

    private void bindPlayer(PlayerManager player) {
        stopObservingPlayer();
        this.player = player;
        if (player == null) return;
        setRecyclerView(true);
        int actionVisibility = type == C.TRACK_TYPE_TEXT && player.isVod() ? View.VISIBLE : View.GONE;
        binding.search.setVisibility(actionVisibility);
        binding.choose.setVisibility(actionVisibility);
        binding.title.setText(ResUtil.getStringArray(R.array.select_track)[type - 1]);
        observePlayer();
        applyPendingSubtitle();
    }

    private void observePlayer() {
        if (player.isReleased() || type != C.TRACK_TYPE_VIDEO || player.getYouTubeVideoId() == null) return;
        observedPlayer = player.getPlayer();
        observedPlayer.addListener(this);
    }

    private void stopObservingPlayer() {
        if (observedPlayer != null) observedPlayer.removeListener(this);
        observedPlayer = null;
    }

    @Override
    public void onEvents(Player source, Player.Events events) {
        if (source == observedPlayer && events.contains(Player.EVENT_TRACKS_CHANGED)) refreshTrackRows();
    }

    @Override
    protected void initEvent() {
        binding.setting.setVisibility(View.GONE);
        binding.content.setVisibility(View.GONE);
        binding.translate.setVisibility(View.GONE);
        binding.search.setOnClickListener(this::onSearch);
        binding.choose.setOnClickListener(this::onChoose);
    }

    private void refreshTrackRows() {
        setRecyclerView(binding.recycler.hasFocus() || binding.getRoot().isFocused());
    }

    private void setRecyclerView(boolean focusTracks) {
        TrackAdapter adapter = new TrackAdapter(getTrack());
        binding.recycler.setItemAnimator(null);
        binding.recycler.setAdapter(adapter);
        binding.recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
        if (adapter.getItemCount() == 0) return;
        int selected = adapter.getSelected();
        binding.recycler.getLayoutManager().scrollToPosition(selected);
        if (focusTracks && Util.isLeanback()) {
            binding.getRoot().setFocusableInTouchMode(true);
            binding.getRoot().requestFocus();
            OneShotPreDrawListener.add(binding.recycler, () -> onTrackPreDraw(adapter, selected));
        }
    }

    private void onTrackPreDraw(TrackAdapter adapter, int selected) {
        if (binding == null || binding.recycler.getAdapter() != adapter) return;
        View view = binding.recycler.getLayoutManager().findViewByPosition(selected);
        if (view == null || !view.requestFocus()) binding.recycler.scrollToPosition(selected);
        binding.getRoot().setFocusableInTouchMode(false);
        binding.getRoot().setFocusable(false);
    }

    private void onSearch(View view) {
        FragmentActivity activity = requireActivity();
        dismissNow();
        SubtitleSearchDialog.create().show(activity);
    }

    private void onChoose(View view) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        FileChooser.from(launcher).show(new String[]{MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_SSA, MimeTypes.TEXT_VTT, MimeTypes.APPLICATION_TTML, "audio/*", "text/*", "application/xml", "application/octet-stream", ".xml"});
        player.pause();
    }

    private List<TrackAdapter.TrackItem> getTrack() {
        List<TrackAdapter.TrackItem> items = new ArrayList<>();
        Tracks tracks = player.getCurrentTracks();
        VodPlaybackController vod = getVideoQualityController();
        Result result = vod == null ? null : vod.getYouTubeVideoQualities();
        boolean playingSabr = result != null && player.isSabrPlayback();
        if (result != null && !playingSabr) {
            int videos = tracks.getGroups().stream().filter(group -> group.getType() == C.TRACK_TYPE_VIDEO).mapToInt(group -> group.length).sum();
            if (videos <= 1) items.add(createVideoQualityItem(vod, result, Result.YOUTUBE_DIRECT_QUALITY));
            items.add(createVideoQualityItem(vod, result, Result.YOUTUBE_SABR_QUALITY));
            if (videos <= 1) return items;
        }
        int ordinal = 0;
        for (Tracks.Group trackGroup : tracks.getGroups()) {
            if (trackGroup.getType() != type) continue;
            for (int j = 0; j < trackGroup.length; j++) items.add(createTrackItem(trackGroup, j, ordinal++));
        }
        if (playingSabr) items.add(createVideoQualityItem(vod, result, Result.YOUTUBE_DIRECT_QUALITY));
        return items;
    }

    @Nullable
    private VodPlaybackController getVideoQualityController() {
        return type == C.TRACK_TYPE_VIDEO && requireActivity() instanceof VideoActivity activity ? activity.getVodPlaybackController() : null;
    }

    private TrackAdapter.TrackItem createVideoQualityItem(VodPlaybackController vod, Result result, int position) {
        Url url = result.getUrl();
        return new TrackAdapter.TrackItem(url.n(position), url.getPosition() == position, 0, () -> selectVideoQuality(vod, result, position));
    }

    private void selectVideoQuality(VodPlaybackController vod, Result result, int position) {
        if (PlaybackDialog.isCurrentPlayer(this, player) && vod.selectYouTubeVideoQuality(result, position)) dismiss();
    }

    private TrackAdapter.TrackItem createTrackItem(Tracks.Group trackGroup, int index, int ordinal) {
        Format format = trackGroup.getTrackFormat(index);
        boolean selected = trackGroup.isTrackSelected(index);
        String name = getTrackName(provider, format, type);
        if (type == C.TRACK_TYPE_AUDIO && player.getYouTubeVideoId() != null) name = withAudioRole(name, format.roleFlags);
        Track track = TrackUtil.createTrack(type, name, format, ordinal);
        track.setSelected(selected);
        long attempt = player.getPlaybackAttempt();
        return new TrackAdapter.TrackItem(name, selected, 0, () -> selectTrack(track, attempt));
    }

    static String getTrackName(TrackNameProvider provider, Format format, @C.TrackType int type) {
        if (type == C.TRACK_TYPE_VIDEO && (format.roleFlags & C.ROLE_FLAG_ALTERNATE) != 0) format = format.buildUpon().setRoleFlags(format.roleFlags & ~C.ROLE_FLAG_ALTERNATE).build();
        String name = provider.getTrackName(format);
        if (!MimeTypes.isVideo(format.sampleMimeType) || format.colorInfo != null && !ColorInfo.isTransferHdr(format.colorInfo)) return name;
        String label = format.label;
        if (!"HDR (PQ)".equals(label) && !"HLG".equals(label) && !"HDR".equals(label)) return name;
        return name.contains(label) ? name : name + ", " + label;
    }

    private String withAudioRole(String name, @C.RoleFlags int roleFlags) {
        if ((roleFlags & C.ROLE_FLAG_DESCRIBES_VIDEO) != 0) return name + " · " + getString(R.string.play_audio_role_description);
        if ((roleFlags & C.ROLE_FLAG_DUB) != 0) return name + " · " + getString(R.string.play_audio_role_dub);
        if ((roleFlags & C.ROLE_FLAG_MAIN) != 0) return name + " · " + getString(R.string.play_audio_role_original);
        return name;
    }

    private void selectTrack(Track item, long attempt) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        if (attempt != player.getPlaybackAttempt()) {
            refreshTrackRows();
            return;
        }
        player.setTrack(item.toggle());
        dismiss();
    }

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> FileChooser.getUri(result, this::setSubtitle));

    private void setSubtitle(Uri uri) {
        if (!isAdded()) return;
        pendingSubtitle = uri;
        applyPendingSubtitle();
    }

    private void applyPendingSubtitle() {
        if (pendingSubtitle == null || !PlaybackDialog.isCurrentPlayer(this, player)) return;
        Uri uri = pendingSubtitle;
        pendingSubtitle = null;
        player.setSub(Sub.from(FileUtil.getDisplayName(uri), uri.toString()));
        dismiss();
    }

    @Override
    public void onDestroyView() {
        stopObservingPlayer();
        binding = null;
        player = null;
        super.onDestroyView();
    }
}
