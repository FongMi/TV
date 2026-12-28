package com.fongmi.android.tv.ui.activity;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.C;
import androidx.media3.common.DiscMenuState;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.ui.PlayerSeekView;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.request.transition.Transition;
import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.DanmakuApi;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityVideoBinding;
import com.fongmi.android.tv.databinding.AdapterEpisodeBinding;
import com.fongmi.android.tv.databinding.ViewControlVodActionBinding;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.impl.CustomTarget;
import com.fongmi.android.tv.model.VideoViewModel;
import com.fongmi.android.tv.playback.ExternalPlayback;
import com.fongmi.android.tv.playback.PlaybackAction;
import com.fongmi.android.tv.playback.PlaybackIntent;
import com.fongmi.android.tv.playback.PlaybackReset;
import com.fongmi.android.tv.playback.PlaybackResult;
import com.fongmi.android.tv.playback.vod.VodDetailResult;
import com.fongmi.android.tv.playback.vod.VodPlayRequest;
import com.fongmi.android.tv.playback.vod.VodPlaybackController;
import com.fongmi.android.tv.playback.vod.VodPlaybackHost;
import com.fongmi.android.tv.playback.vod.VodPlaybackMedia;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.adapter.ArrayAdapter;
import com.fongmi.android.tv.ui.adapter.ArrayAdapter.Action;
import com.fongmi.android.tv.ui.adapter.EpisodeAdapter;
import com.fongmi.android.tv.ui.adapter.FlagAdapter;
import com.fongmi.android.tv.ui.adapter.PartAdapter;
import com.fongmi.android.tv.ui.adapter.QualityAdapter;
import com.fongmi.android.tv.ui.adapter.QuickAdapter;
import com.fongmi.android.tv.ui.custom.VodInput;
import com.fongmi.android.tv.ui.custom.CustomMovement;
import com.fongmi.android.tv.ui.dialog.ChapterDialog;
import com.fongmi.android.tv.ui.dialog.ContentDialog;
import com.fongmi.android.tv.ui.dialog.DanmakuDialog;
import com.fongmi.android.tv.ui.dialog.DecoderSettingDialog;
import com.fongmi.android.tv.ui.dialog.EditionDialog;
import com.fongmi.android.tv.ui.dialog.EpisodeListDialog;
import com.fongmi.android.tv.ui.dialog.ParseDialog;
import com.fongmi.android.tv.ui.dialog.PlayerEngineDialog;
import com.fongmi.android.tv.ui.dialog.SpeedSettingDialog;
import com.fongmi.android.tv.ui.dialog.TimerDialog;
import com.fongmi.android.tv.ui.dialog.TrackDialog;
import com.fongmi.android.tv.utils.Clock;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.ImgUtil;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PartUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Sniffer;
import com.fongmi.android.tv.utils.Traffic;
import com.fongmi.android.tv.utils.Util;
import com.github.bassaer.library.MDColor;
import com.github.catvod.utils.UriUtil;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

public class VideoActivity extends PlaybackActivity implements VodPlaybackHost, VodInput.Listener, ParseDialog.Listener, ArrayAdapter.OnClickListener, FlagAdapter.OnClickListener, EpisodeListDialog.Listener, QualityAdapter.OnClickListener, QuickAdapter.OnClickListener, Clock.Callback {

    private static final int EPISODE_GRID_MAX_ROWS = 4;
    private static final int EPISODE_LIST_CACHE_LIMIT = 16;
    private static final int EPISODE_RANGE_SIZE = 20;
    private static final int[] FOCUS_ORDER = {
            R.id.flag,
            R.id.quality,
            R.id.episode,
            R.id.array,
            R.id.episodeGrid,
            R.id.part,
            R.id.quick
    };

    private final LruCache<Map<String, Integer>, EpisodeListMetrics> mEpisodeListCache = new LruCache<>(EPISODE_LIST_CACHE_LIMIT);
    private final Runnable mEpisodeRefreshRunnable = this::runPendingEpisodeRefresh;
    private AdapterEpisodeBinding mEpisodeMeasureBinding;
    private EpisodeListMetrics mEpisodeMetrics;
    private Flag mFocusFlag;
    private Episode mFocusEpisode;
    private String mEpisodeMeasureEnvKey;
    private int mEpisodeAvailableWidth;
    private boolean mEpisodePendingConfigRefresh;

    private static final class EpisodeListMetrics {
        final Set<String> titles;
        final int averageWidth;
        int rowHeight;

        EpisodeListMetrics(Set<String> titles, int averageWidth) {
            this.titles = titles;
            this.averageWidth = averageWidth;
        }
    }

    private ActivityVideoBinding mBinding;
    private VideoViewModel mViewModel;
    private VodPlaybackController mVod;
    private FlagAdapter mFlagAdapter;
    private EpisodeAdapter mEpisodeAdapter;
    private QualityAdapter mQualityAdapter;
    private ArrayAdapter mArrayAdapter;
    private PartAdapter mPartAdapter;
    private QuickAdapter mQuickAdapter;
    private ViewGroup.LayoutParams mFrameParams;
    private VodInput mInput;
    private Clock mClock;
    private View mFocus1;
    private View mFocus2;
    private Runnable mR1;
    private Runnable mR3;
    private Runnable mR4;
    private History mHistory;
    private boolean fullscreen;
    private boolean webFullscreen;
    private boolean externalPlaybackCompleted;
    private boolean useParse;

    public static void push(FragmentActivity activity, String text) {
        if (TextUtils.isEmpty(text)) return;
        Uri uri = UriUtil.uri(text);
        if (FileChooser.isFileSource(uri)) file(activity, uri);
        else start(activity, Sniffer.getUrl(text));
    }

    public static void file(FragmentActivity activity, Uri fileUri) {
        if (fileUri == null || activity.isFinishing() || activity.isDestroyed()) return;
        start(activity, SiteApi.LOCAL, fileUri.toString(), FileUtil.getDisplayName(fileUri));
    }

    public static void cast(Activity activity, History history) {
        history = history.copy();
        history.setVodPic(ImgUtil.cache(history.getVodPic()));
        Intent intent = createIntent(activity, history.getSiteKey(), history.getVodId(), history.getVodName(), history.getVodPic());
        intent.putExtra("history", history.toString());
        intent.putExtra("cast", true);
        activity.startActivity(intent);
    }

    public static void collect(Activity activity, String key, String id, String name, String pic) {
        start(activity, key, id, name, pic, null, true, false);
    }

    public static void collect(Activity activity, String key, Vod item) {
        Intent intent = createIntent(activity, key, item);
        intent.putExtra("collect", true);
        activity.startActivity(intent);
    }

    public static void start(Activity activity, String key, Vod item, String mark) {
        Intent intent = createIntent(activity, key, item);
        intent.putExtra("mark", item.getPlayId().isEmpty() ? mark : null);
        activity.startActivity(intent);
    }

    public static void start(Activity activity, String url) {
        start(activity, SiteApi.PUSH, url, url);
    }

    public static void start(Activity activity, String key, String id, String name) {
        start(activity, key, id, name, null);
    }

    public static void start(Activity activity, String key, String id, String name, String pic) {
        start(activity, key, id, name, pic, null);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark) {
        start(activity, key, id, name, pic, mark, false, false);
    }

    public static void start(Activity activity, String key, String id, String name, String pic, String mark, boolean collect, boolean cast) {
        Intent intent = createIntent(activity, key, id, name, pic);
        intent.putExtra("collect", collect);
        intent.putExtra("cast", cast);
        intent.putExtra("mark", mark);
        activity.startActivity(intent);
    }

    private static Intent createIntent(Activity activity, String key, Vod item) {
        Intent intent = createIntent(activity, key, item.getId(), item.getName(), item.getPic());
        intent.putExtra("playId", item.getPlayId());
        return intent;
    }

    private static Intent createIntent(Activity activity, String key, String id, String name, String pic) {
        Intent intent = new Intent(activity, VideoActivity.class);
        intent.putExtra("name", name);
        intent.putExtra("key", key);
        intent.putExtra("id", id);
        putPic(intent, pic);
        return intent;
    }

    private static void putPic(Intent intent, String pic) {
        intent.removeExtra("pic");
        pic = ImgUtil.cache(pic);
        if (!TextUtils.isEmpty(pic)) intent.putExtra("pic", pic);
    }

    private boolean isCast() {
        return getIntent().getBooleanExtra("cast", false);
    }

    private String getName() {
        return Objects.toString(getIntent().getStringExtra("name"), "");
    }

    private String getPic() {
        return Objects.toString(getIntent().getStringExtra("pic"), "");
    }

    private String getMark() {
        return Objects.toString(getIntent().getStringExtra("mark"), "");
    }

    private String getKey() {
        return Objects.toString(getIntent().getStringExtra("key"), "");
    }

    private String getId() {
        return Objects.toString(getIntent().getStringExtra("id"), "");
    }

    private boolean isSameVideo(Intent intent) {
        String key = Objects.toString(intent.getStringExtra("key"), "");
        String id = Objects.toString(intent.getStringExtra("id"), "");
        return TextUtils.equals(key, getKey()) && TextUtils.equals(id, getId());
    }

    @Override
    public String getHistoryKey() {
        return getKey().concat(AppDatabase.SYMBOL).concat(getId()).concat(AppDatabase.SYMBOL) + VodConfig.getCid();
    }

    @Override
    public History takeCastHistory() {
        Intent intent = getIntent();
        History history = History.objectFrom(intent.getStringExtra("history"));
        intent.removeExtra("history");
        return history;
    }

    private Site getSite() {
        return VodConfig.get().getSite(getKey());
    }

    private int getScale() {
        return mHistory != null && mHistory.getScale() != -1 ? Math.clamp(mHistory.getScale(), PlayerSetting.MIN_SCALE, PlayerSetting.MAX_SCALE) : PlayerSetting.getScale();
    }

    private void setScale(int scale) {
        mVod.setScale(scale);
        mBinding.player.setResizeMode(PlayerSetting.getScaleMode(scale));
        mBinding.control.action.scale.setText(ResUtil.getStringArray(R.array.select_scale)[scale]);
    }

    @Override
    public boolean isFromCollect() {
        return getIntent().getBooleanExtra("collect", false);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityVideoBinding.inflate(getLayoutInflater());
    }

    @Override
    protected PlaybackService.NavigationCallback getNavigationCallback() {
        return mNavigationCallback;
    }

    @Override
    protected PlayerView getPlayerView() {
        return mBinding.player;
    }

    @Override
    protected PlayerSeekView getSeekView() {
        return mBinding.control.seek;
    }

    @Override
    protected void onServiceConnected() {
        mVod.onPlaybackServiceReady();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (TextUtils.isEmpty(intent.getStringExtra("id")) || (isSameVideo(intent) && !intent.hasExtra("history") && TextUtils.isEmpty(intent.getStringExtra("playId")))) return;
        clearFullscreenEpisodeFocus();
        mInput.cancelSeek();
        externalPlaybackCompleted = false;
        saveHistory(true);
        mVod.reset();
        setPlaybackIntent(intent);
        renderFallbackName(getName());
        updateNavigationKey();
        checkId();
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        super.initView(savedInstanceState);
        mFrameParams = mBinding.video.getLayoutParams();
        mClock = Clock.create(mBinding.widget.clock);
        mInput = VodInput.create(this, this);
        mR1 = this::hideControl;
        mR3 = this::setTraffic;
        mR4 = this::showEmpty;
        setRecyclerView();
        setVideoView();
        setViewModel();
        renderFallbackName(getName());
        checkCast();
        checkId();
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    protected void initEvent() {
        mBinding.keep.setOnClickListener(view -> onKeep());
        mBinding.video.setOnClickListener(view -> onVideo());
        mBinding.change.setOnClickListener(view -> onChange());
        mBinding.content.setOnClickListener(view -> onContent());
        mBinding.control.action.text.setOnClickListener(this::onTrack);
        mBinding.control.action.audio.setOnClickListener(this::onTrack);
        mBinding.control.action.video.setOnClickListener(this::onTrack);
        mBinding.control.action.ending.setUpListener(this::onEndingAdd);
        mBinding.control.action.ending.setDownListener(this::onEndingSub);
        mBinding.control.action.opening.setUpListener(this::onOpeningAdd);
        mBinding.control.action.opening.setDownListener(this::onOpeningSub);
        mBinding.control.action.next.setOnClickListener(view -> checkNext());
        mBinding.control.action.prev.setOnClickListener(view -> checkPrev());
        mBinding.control.action.episodes.setOnClickListener(view -> onEpisodes());
        mBinding.control.action.scale.setOnClickListener(view -> onScale());
        mBinding.control.action.speed.setOnClickListener(view -> onSpeed());
        mBinding.control.action.speed.setUpListener(this::onSpeedAdd);
        mBinding.control.action.speed.setDownListener(this::onSpeedSub);
        mBinding.control.action.switchSource.setOnClickListener(view -> onChange());
        mBinding.control.action.reset.setOnClickListener(view -> onReset());
        mBinding.control.action.replay.setOnClickListener(view -> onReplay());
        mBinding.control.action.parse.setOnClickListener(view -> onParse());
        mBinding.control.action.player.setOnClickListener(view -> onPlayer());
        mBinding.control.action.decoder.setOnClickListener(view -> onDecoder());
        mBinding.control.action.ending.setOnClickListener(view -> onEnding());
        mBinding.control.action.repeat.setOnClickListener(view -> onRepeat());
        mBinding.control.action.danmaku.setOnClickListener(view -> onDanmaku());
        mBinding.control.action.edition.setOnClickListener(view -> onEdition());
        mBinding.control.action.chapter.setOnClickListener(view -> onChapter());
        mBinding.control.action.discMenu.setOnClickListener(this::onDiscMenu);
        mBinding.control.action.discMenu.setOnLongClickListener(this::onDiscMenuLong);
        mBinding.control.action.opening.setOnClickListener(view -> onOpening());
        mBinding.control.action.sleepTimer.setOnClickListener(view -> onTimer());
        mBinding.control.action.speed.setOnLongClickListener(view -> onSpeedLong());
        mBinding.control.action.ending.setOnLongClickListener(view -> onEndingReset());
        mBinding.control.action.opening.setOnLongClickListener(view -> onOpeningReset());
        mBinding.video.setOnTouchListener((view, event) -> mInput.onTouchEvent(event));
        mBinding.flag.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                if (mFlagAdapter.getItemCount() > 0) onItemClick(mFlagAdapter.get(position));
            }
        });
        OnChildViewHolderSelectedListener episodeFocusListener = new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                if (child != null && mBinding.video != mFocus1) mFocus1 = child.itemView;
            }
        };
        mBinding.episode.addOnChildViewHolderSelectedListener(episodeFocusListener);
        mBinding.episodeGrid.addOnChildViewHolderSelectedListener(episodeFocusListener);
        View.OnLayoutChangeListener widthListener = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) onEpisodeWidthChanged();
        };
        mBinding.scroll.addOnLayoutChangeListener(widthListener);
        mBinding.episodeGrid.addOnLayoutChangeListener(widthListener);
    }

    private void setRecyclerView() {
        mBinding.flag.setAdapter(mFlagAdapter = new FlagAdapter(this));
        mBinding.episode.setAdapter(mEpisodeAdapter = new EpisodeAdapter(this));
        mBinding.episodeGrid.setWindowAlignmentOffsetPercent(15f);
        mBinding.episode.setOnUnhandledKeyListener(event -> onEpisodeKey(mBinding.episode, event));
        mBinding.episodeGrid.setOnUnhandledKeyListener(event -> onEpisodeKey(mBinding.episodeGrid, event));
        mBinding.quality.setAdapter(mQualityAdapter = new QualityAdapter(this));
        mBinding.array.setAdapter(mArrayAdapter = new ArrayAdapter(this));
        mBinding.part.setAdapter(mPartAdapter = new PartAdapter(item -> mVod.search(item)));
        mBinding.quick.setAdapter(mQuickAdapter = new QuickAdapter(this));
    }

    private void setVideoView() {
        setSeekNextFocusDown(mBinding.control.action.shortcuts);
        setActionFocusBoundary(mBinding.control.action.getRoot());
        PlayerEngineDialog.setText(mBinding.control.action.player);
        mBinding.control.action.danmaku.setVisibility(DanmakuSetting.isLoad() ? View.VISIBLE : View.GONE);
    }

    private void setPlaybackMode() {
        if (isWebPlaybackActive()) return;
        PlaybackAction.setPlaybackMode(player(), mBinding.control.action.player);
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(VideoViewModel.class);
        mVod = mViewModel.createPlaybackController(this);
        observeWhenServiceReady(mViewModel.getDetail(), this::onDetailObserved);
        observeWhenServiceReady(mViewModel.getPreload(), this::onPreloadObserved);
        observeWhenServiceReady(mViewModel.getPlayback(), this::onPlaybackObserved);
    }

    private void onDetailObserved(VodDetailResult result) {
        if (result == null || !result.matches(getVodKey(), getVodId())) return;
        ExternalPlayback.applyTitle(result.result(), getIntent());
        mVod.onDetailResult(result);
    }

    private void onPlaybackObserved(PlaybackResult<VodPlayRequest> result) {
        mVod.onPlaybackResult(result);
    }

    private void onPreloadObserved(PlaybackResult<VodPlayRequest> result) {
        mVod.onPreloadResult(result);
    }

    @Override
    public String getVodKey() {
        return getKey();
    }

    @Override
    public String getVodId() {
        return getId();
    }

    @Override
    public void setVodId(String id) {
        String oldKey = getHistoryKey();
        boolean owned = isPlaybackCurrent();
        getIntent().putExtra("id", id);
        if (owned) player().updateKey(oldKey, getHistoryKey());
    }

    @Override
    public String getVodName() {
        return getName();
    }

    @Override
    public String getVodPic() {
        return getPic();
    }

    @Override
    public String getVodMark() {
        return getMark();
    }

    @Override
    public void clearVodMark() {
        getIntent().removeExtra("mark");
    }

    @Override
    public String getVodPlayId() {
        return Objects.toString(getIntent().getStringExtra("playId"), "");
    }

    @Override
    public void clearVodPlayId() {
        getIntent().removeExtra("playId");
    }

    @Override
    public boolean isSiteChangeable() {
        return getSite().isChangeable();
    }

    @Override
    public boolean isHostFinishing() {
        return isFinishing() || isDestroyed();
    }

    @Override
    public boolean isPlayerEmpty() {
        return !isWebPlaybackActive() && player().isEmpty();
    }

    @Override
    public boolean hasPlaybackSession() {
        return hasActivePlaybackSession();
    }

    @Override
    public boolean isLivePlayback() {
        return service() != null && isOwner() && player().isLive();
    }

    @Override
    public boolean canTrackPlaybackProgress() {
        return isWebPlaybackActive() ? canTrackActivePlaybackProgress() : isPlaybackCurrent() && player().isVod() && !isIsoNavigationPlayback();
    }

    @Override
    public boolean isIsoNavigationPlayback() {
        return super.isIsoNavigationPlayback();
    }

    @Override
    public boolean canPreloadNext() {
        return isNativePlaybackCurrent() && !ExternalPlayback.returnsResult(getIntent()) && player().canPreloadNext();
    }

    public boolean canArmEpisodeEndTimer() {
        if (mVod == null || !isBindingOwner() || ExternalPlayback.returnsResult(getIntent())) return false;
        if (isWebPlaybackActive()) return canStopAfterWebVideo();
        return isNativePlaybackCurrent() && player().isVod() && !isIdle() && !isEnded();
    }

    @Override
    public boolean isEpisodeEndTimerArmed() {
        return mVod != null && mVod.isEpisodeEndTimerArmed();
    }

    public void armEpisodeEndTimer() {
        if (canArmEpisodeEndTimer() && mVod.armEpisodeEndTimer()) cancelPlaybackTimer();
    }

    public void cancelEpisodeEndTimer() {
        mVod.cancelEpisodeEndTimer();
    }

    @Override
    public void onEpisodeEndTimerChanged(boolean armed) {
        if (isBindingOwner()) {
            player().setEpisodeRepeatSuppressed(armed);
            setWebEpisodeRepeatSuppressed(armed);
        }
        updatePlaybackTimerControl();
        TimerDialog.refresh(this);
    }

    @Override
    public void finishAtEpisodeEnd() {
        finishPlaybackOnTimer();
    }

    @Override
    public boolean usesResolvedEpisodeTransition() {
        return player().getEngine() == PlayerSetting.ENGINE_MPV;
    }

    @Override
    public boolean isPlayerPlaying() {
        return isPlaybackCurrent() && !isWebPlaybackActive() && player().isPlaying();
    }

    @Override
    public long getPlayerPosition() {
        return getActivePlaybackPosition();
    }

    @Override
    public long getPlayerDuration() {
        return getActivePlaybackDuration();
    }

    @Override
    public void usePushId(String id) {
        getIntent().putExtra("key", SiteApi.PUSH).putExtra("id", id);
    }

    @Override
    public void onPlaybackRequested() {
        mInput.cancelSeek();
        showProgress();
    }

    @Override
    public void prepareSource(Vod item) {
        clearFullscreenEpisodeFocus();
        mInput.cancelSeek();
        mClock.setCallback(null);
        stopPlaybackForSourceSwitch();
        ExternalPlayback.clearOptions(getIntent());
        getIntent().putExtra("key", item.getSiteKey());
        getIntent().putExtra("id", item.getId());
        getIntent().putExtra("playId", item.getPlayId());
        if (!item.getPlayId().isEmpty()) clearVodMark();
        putPic(getIntent(), item.getPic());
        mBinding.scroll.scrollTo(0, 0);
        updateNavigationKey();
    }

    @Override
    public void stopPlaybackForRefresh() {
        stopVideoPlayback(false);
    }

    @Override
    public void stopPlaybackForEpisodeTransition() {
        stopVideoPlayback(true);
    }

    private void stopVideoPlayback(boolean episodeTransition) {
        mInput.cancelSeek();
        if (!isBindingOwner()) return;
        stopPlaybackForRefresh(episodeTransition);
        mClock.setCallback(null);
    }

    @Override
    public void resetPlaybackForError(String msg, boolean resetTracks) {
        mClock.setCallback(null);
        PlaybackReset.afterError(player(), resetTracks);
        showError(msg);
    }

    @Override
    public void replay(long position) {
        if (replayWebPlayback(position)) return;
        player().replay(position);
    }

    @Override
    public void seekPlayback(long position) {
        mInput.cancelSeek();
        long current = getPlayerPosition();
        if (current >= 0) seekTo(position - current);
    }

    @Override
    protected long endingDurationMs() {
        return mHistory == null ? 0 : mHistory.getEnding();
    }

    @Override
    protected Float initialPlaybackSpeed() {
        return mHistory == null ? null : mHistory.getSpeed();
    }

    @Override
    public void setPlaybackEnding(long endingMs) {
        if (!isWebPlaybackActive() && isPlaybackCurrent()) player().setEnding(endingMs);
    }

    @Override
    public boolean isPlaybackEndingManaged() {
        return !isWebPlaybackActive() && isPlaybackCurrent() && player().isEndingManaged();
    }

    @Override
    public void startPlayback(Result result, boolean useParse, long startPositionMs, MediaMetadata metadata) {
        mInput.cancelSeek();
        ExternalPlayback.apply(result, getIntent());
        startPositionMs = ExternalPlayback.takePosition(getIntent(), startPositionMs);
        if (startWebPlayback(mBinding.video, result, metadata)) return;
        startPlayer(getHistoryKey(), result, useParse, getSite().getTimeout(), startPositionMs, metadata);
    }

    @Override
    public boolean preloadPlayback(Result result, long startPositionMs, MediaMetadata metadata, VodPlayRequest request) {
        return !isWebPlayback(result) && player().preload(PlaySpec.from(result, getHistoryKey(), metadata).setEnding(endingDurationMs()), startPositionMs, request);
    }

    @Override
    public boolean updatePreloadedStartPosition(VodPlayRequest request, long positionMs) {
        return isBindingOwner() && player().updatePreloadedStartPosition(request, positionMs);
    }

    @Override
    public boolean seekToPreloaded(VodPlayRequest request) {
        return isBindingOwner() && player().seekToPreloaded(request);
    }

    @Override
    public void clearPreload() {
        if (service() != null && isOwner() && isBindingOwner()) player().clearPreload();
    }

    @Override
    public void loadDanmaku(Result result, History history, Episode episode) {
        VodPlaybackMedia.searchDanmaku(result, history, episode, () -> isNativePlaybackCurrent() && mVod.isCurrentResult(result), player()::setDanmaku, player()::addDanmaku);
    }

    @Override
    public void renderDetail(Vod item, History history) {
        mHistory = history;
        mBinding.progressLayout.showContent();
        renderFallbackName(item.getName());
        mBinding.video.requestFocus();
        App.removeCallbacks(mR4);
        renderArtwork(item.getPic());
        checkKeepImg();
        setText(item);
        updateKeep();
    }

    @Override
    public void renderVodUpdate(Vod item) {
        if (!item.getId().isEmpty()) updateNavigationKey();
        renderVodMetadata(item.getName(), item.getPic());
        setText(item);
    }

    private void renderVodMetadata(String name, String pic) {
        if (name.isEmpty() && pic.isEmpty()) return;
        if (!name.isEmpty()) renderFallbackName(name);
        if (!name.isEmpty()) setPartAdapter();
        if (!pic.isEmpty()) renderArtwork(pic);
        updateKeep();
    }

    @Override
    public void renderEmptyDetail() {
        showEmpty();
    }

    @Override
    public void renderFallbackName(String name) {
        getIntent().putExtra("name", name);
        mBinding.name.setText(name);
    }

    @Override
    public void renderFlags(List<Flag> items) {
        mBinding.flag.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        mFlagAdapter.addAll(items);
        updateFocus();
    }

    @Override
    public void renderEpisodes(List<Episode> items) {
        setEpisodeAdapter(items, true);
    }

    @Override
    public void renderFlagSelection(Flag item) {
        mBinding.flag.setSelectedPosition(mFlagAdapter.indexOf(item));
        notifyItemChanged(mBinding.flag, mFlagAdapter);
    }

    @Override
    public void renderEpisodeSelection(Episode item) {
        if (isFullscreen() && mFocusEpisode != null && item != null) {
            mFocusFlag = getCurrentFlag();
            mFocusEpisode = item;
        }
        BaseGridView view = getEpisodeView();
        notifyItemChanged(view, mEpisodeAdapter);
        view.setSelectedPosition(mEpisodeAdapter.getPosition());
    }

    @Override
    public void renderReverseEpisodes(List<Episode> items, boolean scroll) {
        setEpisodeAdapter(items, scroll);
    }

    @Override
    public void renderQuality(Result result, boolean visible) {
        mQualityAdapter.addAll(result);
        setQualityVisible(visible);
        setTrackVisible();
    }

    @Nullable
    public VodPlaybackController getVodPlaybackController() {
        return mVod;
    }

    @Override
    public void renderQualityVisible(boolean visible) {
        setQualityVisible(visible);
    }

    @Override
    public void renderSources(List<Vod> items) {
        mQuickAdapter.setItems(items);
        mBinding.quick.setVisibility(mQuickAdapter.isEmpty() ? View.GONE : View.VISIBLE);
        updateFocus();
    }

    @Override
    public void renderHistory(History history) {
        mHistory = history;
        mBinding.control.action.opening.setText(openingText(history.getOpening()));
        mBinding.control.action.ending.setText(endingText(history.getEnding()));
        setScale(getScale());
        setPartAdapter();
    }

    @Override
    public void renderUseParse(boolean useParse) {
        setUseParse(useParse);
        mBinding.control.action.parse.setVisibility(isUseParse() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void renderArtwork(String url) {
        ImgUtil.load(this, url, mArtworkTarget);
    }

    @Override
    public void renderDescription(String desc) {
        mBinding.content.setTag(desc);
    }

    @Override
    public void renderPlaybackMetadata(MediaMetadata metadata) {
        if (isPlaybackCurrent()) player().setMetadata(metadata);
        updatePlaybackTitle();
    }

    private void updatePlaybackTitle() {
        MediaMetadata metadata = mVod.getPlaybackMetadata();
        if (metadata != null) mEpisodeAdapter.bindPlaybackTitle(mBinding.widget.title, mBinding.widget.subtitle, metadata, SiteApi.PUSH.equals(getVodKey()));
    }

    @Override
    public void onDetailFallbackScheduled() {
        App.post(mR4, 10000);
    }

    @Override
    public void onDetailFallbackCancelled() {
        App.removeCallbacks(mR4);
    }

    @Override
    public void showDetailMessage(String msg) {
        Notify.show(msg);
    }

    @Override
    public void showSwitchLine(Flag flag) {
        Notify.show(getString(R.string.play_switch_flag, flag.getFlag()));
    }

    @Override
    public void showSwitchSource(Vod item) {
        Notify.show(getString(R.string.play_switch_site, item.getSiteName()));
    }

    @Override
    public void showSourceEpisodeSelection(String message) {
        if (isFullscreen()) exitFullscreen();
        showError(message);
        getEpisodeView().requestFocus();
    }

    @Override
    public void showNoNext(boolean reversed) {
        Notify.show(reversed ? R.string.error_play_prev : R.string.error_play_next);
    }

    @Override
    public void showNoPrev(boolean reversed) {
        Notify.show(reversed ? R.string.error_play_next : R.string.error_play_prev);
    }

    @Override
    public void finishVod() {
        finish();
    }

    private void checkCast() {
        if (isCast() && !isFullscreen()) enterFullscreen();
        else mBinding.progressLayout.showProgress();
    }

    private void checkId() {
        mVod.checkId();
    }

    private void showEmpty() {
        mBinding.progressLayout.showEmpty();
    }

    private void setText(Vod item) {
        mBinding.content.setTag(item.getContent());
        setText(mBinding.year, R.string.detail_year, item.getYear());
        setText(mBinding.area, R.string.detail_area, item.getArea());
        setText(mBinding.type, R.string.detail_type, item.getTypeName());
        setText(mBinding.site, R.string.detail_site, getSite().getName());
        setText(mBinding.director, R.string.detail_director, item.getDirector());
        setText(mBinding.actor, R.string.detail_actor, item.getActor());
        setText(mBinding.remark, 0, item.getRemarks());
    }

    private void setText(TextView view, int resId, String text) {
        if (TextUtils.isEmpty(text) && !TextUtils.isEmpty(view.getText())) return;
        view.setText(Sniffer.buildClickable(resId > 0 ? getString(resId, text) : text, this::clickableSpan), TextView.BufferType.SPANNABLE);
        view.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        view.setLinkTextColor(MDColor.YELLOW_500);
        CustomMovement.bind(view);
    }

    private ClickableSpan clickableSpan(Result result) {
        return new ClickableSpan() {
            @Override
            public void onClick(@NonNull View view) {
                openFolder(getKey(), result);
            }
        };
    }

    private void openFolder(String key, Result result) {
        VodActivity.start(this, key, result);
        setRedirect(true);
    }

    @Override
    public void onItemClick(Flag item) {
        mVod.selectFlag(item);
    }

    private BaseGridView getEpisodeView() {
        return isVisible(mBinding.episodeGrid) ? mBinding.episodeGrid : mBinding.episode;
    }

    private int getFocusedEpisodePosition(BaseGridView view) {
        View focused = view.findFocus();
        View item = focused != null && focused != view ? view.findContainingItemView(focused) : null;
        return item == null ? RecyclerView.NO_POSITION : view.getChildAdapterPosition(item);
    }

    private int getFocusedOrSelectedPosition(BaseGridView view) {
        int position = getFocusedEpisodePosition(view);
        return position == RecyclerView.NO_POSITION ? view.getSelectedPosition() : position;
    }

    private void setEpisodeAdapter(List<Episode> items, boolean restoreSelection) {
        BaseGridView previous = getEpisodeView();
        mEpisodeAdapter.addAll(items);
        updatePlaybackTitle();
        setEpisodeControlsVisible(items.size() > 1);
        setArrayAdapter(items.size());
        mEpisodeMetrics = getEpisodeListMetrics(items);
        BaseGridView active = updateEpisodeLayout(items.size());
        if (restoreSelection || active != previous) {
            int position = restoreSelection && !items.isEmpty() ? mEpisodeAdapter.getPosition() : mEpisodeAdapter.findSelectedPosition();
            if (position >= 0) active.setSelectedPosition(position);
        }
        updateFocus();
    }

    private void setEpisodeControlsVisible(boolean visible) {
        ViewControlVodActionBinding action = mBinding.control.action;
        boolean moveFocus = !visible && (action.episodes.hasFocus() || action.next.hasFocus() || action.prev.hasFocus());
        int visibility = visible ? View.VISIBLE : View.GONE;
        action.episodes.setVisibility(visibility);
        action.next.setVisibility(visibility);
        action.prev.setVisibility(visibility);
        if (moveFocus) action.shortcuts.getFocusTarget(null).requestFocus();
    }

    @Override
    public void onEpisodeNames() {
        Setting.putCompactEpisodeNames(!Setting.isCompactEpisodeNames());
        refreshEpisodeLayout(true);
        updatePlaybackTitle();
    }

    private void onEpisodeWidthChanged() {
        boolean envChanged = mEpisodeMeasureEnvKey != null && !getEpisodeMeasureEnvKey().equals(mEpisodeMeasureEnvKey);
        int available = getEpisodeAvailableWidth();
        if (!envChanged && (available <= 0 || available == mEpisodeAvailableWidth)) return;
        mEpisodeAvailableWidth = available;
        if (mEpisodeAdapter == null || mEpisodeAdapter.getItemCount() == 0) return;
        scheduleEpisodeRefresh(envChanged);
    }

    private void scheduleEpisodeRefresh(boolean envChanged) {
        if (envChanged) mEpisodePendingConfigRefresh = true;
        mBinding.scroll.removeCallbacks(mEpisodeRefreshRunnable);
        mBinding.scroll.post(mEpisodeRefreshRunnable);
    }

    private void runPendingEpisodeRefresh() {
        boolean rebind = mEpisodePendingConfigRefresh;
        mEpisodePendingConfigRefresh = false;
        refreshEpisodeLayout(rebind);
    }

    private void refreshEpisodeLayout(boolean rebind) {
        if (isFinishing() || isDestroyed() || mEpisodeAdapter == null || mEpisodeAdapter.getItemCount() == 0) return;
        BaseGridView previous = getEpisodeView();
        boolean hadFocus = previous.hasFocus();
        int position = getFocusedOrSelectedPosition(previous);
        if (rebind) {
            mEpisodeMeasureBinding = null;
            mEpisodeMetrics = getEpisodeListMetrics(mEpisodeAdapter.getItems());
            clearEpisodeViews();
        }
        BaseGridView active = updateEpisodeLayout(mEpisodeAdapter.getItemCount());
        forEachChild(active, mEpisodeAdapter::applyLayout);
        active.requestLayout();
        if (position < 0 || position >= mEpisodeAdapter.getItemCount()) position = mEpisodeAdapter.findSelectedPosition();
        if (position >= 0) {
            active.setSelectedPosition(position);
            if (hadFocus) active.requestFocus();
        }
        updateFocus();
    }

    private void clearEpisodeViews() {
        mBinding.episode.setAdapter(null);
        mBinding.episodeGrid.setAdapter(null);
        mBinding.episode.getRecycledViewPool().clear();
        mBinding.episodeGrid.getRecycledViewPool().clear();
    }

    private BaseGridView updateEpisodeLayout(int count) {
        mEpisodeAvailableWidth = getEpisodeAvailableWidth();
        boolean useGrid = count >= 2 && mEpisodeMetrics.averageWidth > mEpisodeAvailableWidth / 4;
        if (useGrid) {
            int columns = getResources().getInteger(R.integer.episode_grid_columns);
            resizeEpisodeGrid(count, columns);
            mEpisodeAdapter.setLayout(columns, mEpisodeMetrics.rowHeight, mEpisodeAvailableWidth);
        } else {
            mEpisodeAdapter.setLayout(1, ViewGroup.LayoutParams.WRAP_CONTENT, mEpisodeAvailableWidth);
        }
        mBinding.episode.setVisibility(count > 0 && !useGrid ? View.VISIBLE : View.GONE);
        mBinding.episodeGrid.setVisibility(useGrid ? View.VISIBLE : View.GONE);
        BaseGridView active = useGrid ? mBinding.episodeGrid : mBinding.episode;
        BaseGridView inactive = useGrid ? mBinding.episode : mBinding.episodeGrid;
        if (active.getAdapter() != mEpisodeAdapter) {
            inactive.setAdapter(null);
            active.setAdapter(mEpisodeAdapter);
        }
        return active;
    }

    private void resizeEpisodeGrid(int count, int columns) {
        if (mEpisodeMetrics.rowHeight <= 0) mEpisodeMetrics.rowHeight = measureEpisodeRowHeight(mEpisodeMetrics.titles);
        int spacing = mBinding.episodeGrid.getVerticalSpacing();
        int rows = (count + columns - 1) / columns;
        int visibleRows = Math.min(rows, EPISODE_GRID_MAX_ROWS);
        int height = visibleRows * mEpisodeMetrics.rowHeight + (visibleRows - 1) * spacing;
        ViewGroup.LayoutParams params = mBinding.episodeGrid.getLayoutParams();
        if (params.height != height) {
            params.height = height;
            mBinding.episodeGrid.setLayoutParams(params);
        }
    }

    private boolean onEpisodeKey(BaseGridView view, KeyEvent event) {
        if (isFullscreen() || !KeyUtil.isActionDown(event)) return false;
        int position = view.getSelectedPosition();
        if (position < 0 || position >= mEpisodeAdapter.getItemCount()) return false;
        if (view == mBinding.episode && getFocusedEpisodePosition(view) == position) return false;
        int keyCode = event.getKeyCode();
        if (KeyUtil.isLeftKey(event) || KeyUtil.isRightKey(event)) {
            boolean forward = KeyUtil.isRightKey(event) != (view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
            int next = mEpisodeAdapter.getHorizontalPosition(position, forward);
            if (next != RecyclerView.NO_POSITION) view.setSelectedPosition(next);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            boolean down = keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
            int next = mEpisodeAdapter.getVerticalPosition(position, down);
            if (next != RecyclerView.NO_POSITION) view.setSelectedPosition(next);
            else focusAdjacentEpisodeSection(view, down);
        } else {
            return false;
        }
        return true;
    }

    private void focusAdjacentEpisodeSection(BaseGridView view, boolean down) {
        int id = findAdjacentFocus(view.getId(), down ? 1 : -1);
        View target = findViewById(id);
        if (target != null) target.requestFocus(down ? View.FOCUS_DOWN : View.FOCUS_UP);
    }

    private int getEpisodeAvailableWidth() {
        BaseGridView view = getEpisodeView();
        int width = isVisible(view) ? view.getWidth() : 0;
        if (width <= 0) {
            view = mBinding.episodeGrid;
            width = mBinding.scroll.getWidth();
        }
        if (width <= 0) width = ResUtil.getScreenWidth(this);
        return Math.max(0, width - view.getPaddingStart() - view.getPaddingEnd());
    }

    private String getEpisodeMeasureEnvKey() {
        Configuration config = getResources().getConfiguration();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int fontWeight = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? config.fontWeightAdjustment : 0;
        return dm.densityDpi + "|" + dm.density + "|" + config.fontScale + "|" + fontWeight + "|" + config.getLocales().toLanguageTags();
    }

    private AdapterEpisodeBinding getEpisodeMeasureBinding() {
        String envKey = getEpisodeMeasureEnvKey();
        if (mEpisodeMeasureBinding == null || !envKey.equals(mEpisodeMeasureEnvKey)) {
            mEpisodeMeasureEnvKey = envKey;
            mEpisodeListCache.evictAll();
            mEpisodeMeasureBinding = AdapterEpisodeBinding.inflate(getLayoutInflater(), mBinding.episodeGrid, false);
            mEpisodeMeasureBinding.text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        return mEpisodeMeasureBinding;
    }

    private EpisodeListMetrics getEpisodeListMetrics(List<Episode> items) {
        int count = items.size();
        if (count < 2) return new EpisodeListMetrics(Collections.emptySet(), 0);
        Paint paint = getEpisodeMeasureBinding().text.getPaint();
        Map<String, Integer> titles = new HashMap<>();
        for (Episode item : items) {
            String title = mEpisodeAdapter.getLabel(item);
            titles.put(title, titles.getOrDefault(title, 0) + 1);
        }
        EpisodeListMetrics cached = mEpisodeListCache.get(titles);
        if (cached != null) return cached;
        long width = 0;
        for (Map.Entry<String, Integer> entry : titles.entrySet()) width += (long) ((int) paint.measureText(entry.getKey())) * entry.getValue();
        EpisodeListMetrics metrics = new EpisodeListMetrics(titles.keySet(), (int) (width / count) + ResUtil.dp2px(this, 24));
        mEpisodeListCache.put(titles, metrics);
        return metrics;
    }

    private int measureEpisodeRowHeight(Set<String> uniqueTitles) {
        AdapterEpisodeBinding sample = getEpisodeMeasureBinding();
        int spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int maxHeight = 0;
        for (String title : uniqueTitles) {
            sample.text.setText(title);
            sample.text.measure(spec, spec);
            maxHeight = Math.max(maxHeight, sample.text.getMeasuredHeight());
        }
        return maxHeight;
    }

    @Override
    public void onArrayFocus(int firstEpisode) {
        if (mEpisodeAdapter.getItemCount() > EPISODE_RANGE_SIZE) getEpisodeView().setSelectedPosition(firstEpisode);
    }

    @Override
    public void onItemClick(Episode item) {
        if (shouldEnterFullscreen(item)) return;
        mVod.selectEpisode(item);
    }

    private void setQualityVisible(boolean visible) {
        mBinding.quality.setVisibility(visible ? View.VISIBLE : View.GONE);
        updateFocus();
    }

    @Override
    public void onItemClick(Result result) {
        mVod.selectQuality(result);
    }

    private void setArrayAdapter(int size) {
        List<ArrayAdapter.Item> items = new ArrayList<>();
        if (size > 1) items.add(new ArrayAdapter.Item(Action.REVERSE, getString(R.string.play_reverse)));
        if (mEpisodeAdapter.hasCompactNames()) items.add(new ArrayAdapter.Item(Action.NAMES, ""));
        if (size > 1) {
            items.add(new ArrayAdapter.Item(Action.PLAY_ORDER, getString(mHistory.getRevPlayText())));
            for (int i = 0; i < size; i += EPISODE_RANGE_SIZE) {
                int end = Math.min(i + EPISODE_RANGE_SIZE, size);
                String title = mHistory.isRevSort() ? (size - i) + "-" + (size - end + 1) : (i + 1) + "-" + end;
                items.add(new ArrayAdapter.Item(Action.RANGE, title, i));
            }
        }
        mBinding.array.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        mArrayAdapter.addAll(items);
    }

    private int indexOfFocusOrder(int viewId) {
        for (int i = 0; i < FOCUS_ORDER.length; i++) if (FOCUS_ORDER[i] == viewId) return i;
        return -1;
    }

    private int findFocusDown(int viewId) {
        return findAdjacentFocus(viewId, 1);
    }

    private int findFocusUp(int viewId) {
        return findAdjacentFocus(viewId, -1);
    }

    private int findAdjacentFocus(int viewId, int step) {
        int index = indexOfFocusOrder(viewId);
        if (index < 0) return 0;
        for (int i = index + step; i >= 0 && i < FOCUS_ORDER.length; i += step) if (isVisible(findViewById(FOCUS_ORDER[i]))) return FOCUS_ORDER[i];
        return 0;
    }

    private void updateFocus() {
        int episodeId = isVisible(mBinding.episodeGrid) ? R.id.episodeGrid : R.id.episode;
        int flagDown = findFocusDown(R.id.flag);
        int qualityDown = findFocusDown(R.id.quality);
        int arrayUp = findFocusUp(R.id.array);
        int arrayDown = findFocusDown(R.id.array);
        int episodeUp = findFocusUp(episodeId);
        int episodeDown = findFocusDown(episodeId);
        int partUp = findFocusUp(R.id.part);
        mPartAdapter.setNextFocusUp(partUp);
        mEpisodeAdapter.setNextFocusUp(episodeUp);
        mEpisodeAdapter.setNextFocusDown(episodeDown);
        mArrayAdapter.setNextFocusUp(arrayUp);
        mArrayAdapter.setNextFocusDown(arrayDown);
        mQualityAdapter.setNextFocusDown(qualityDown);
        mFlagAdapter.setNextFocusDown(flagDown);
        forEachChild(mBinding.flag, mFlagAdapter::applyFocus);
        forEachChild(mBinding.quality, mQualityAdapter::applyFocus);
        forEachChild(mBinding.array, mArrayAdapter::applyFocus);
        forEachChild(mBinding.part, mPartAdapter::applyFocus);
        syncEpisodeFocus();
    }

    private void forEachChild(RecyclerView view, Consumer<View> action) {
        for (int i = 0; i < view.getChildCount(); i++) action.accept(view.getChildAt(i));
    }

    private void syncEpisodeFocus() {
        BaseGridView view = getEpisodeView();
        for (int i = 0; i < view.getChildCount(); i++) {
            View child = view.getChildAt(i);
            int position = view.getChildAdapterPosition(child);
            if (position != RecyclerView.NO_POSITION) mEpisodeAdapter.applyFocus(child, position);
        }
    }

    @Override
    public void onRevSort() {
        mVod.setRevSort(!mHistory.isRevSort());
        mVod.reverseEpisode(false);
    }

    @Override
    public void onRevPlay(TextView view) {
        mVod.setRevPlay(!mHistory.isRevPlay());
        view.setText(mHistory.getRevPlayText());
        Notify.show(mHistory.getRevPlayHint());
    }

    private boolean shouldEnterFullscreen(Episode item) {
        boolean enter = !isFullscreen() && item.isSelected();
        if (enter) enterFullscreen();
        return enter;
    }

    private Flag getCurrentFlag() {
        if (mFlagAdapter == null || mFlagAdapter.getItemCount() == 0) return null;
        int position = mFlagAdapter.getPosition();
        return position >= 0 && position < mFlagAdapter.getItemCount() ? mFlagAdapter.get(position) : null;
    }

    private void clearFullscreenEpisodeFocus() {
        mFocusFlag = null;
        mFocusEpisode = null;
    }

    private void captureFullscreenFocus() {
        mFocus1 = getCurrentFocus();
        clearFullscreenEpisodeFocus();
        BaseGridView view = getEpisodeView();
        if (!view.hasFocus()) return;
        int position = getFocusedOrSelectedPosition(view);
        List<Episode> items = mEpisodeAdapter.getItems();
        if (position < 0 || position >= items.size()) return;
        mFocusFlag = getCurrentFlag();
        mFocusEpisode = items.get(position);
    }

    private int findFocusEpisodePosition(List<Episode> items, Episode target) {
        for (int i = 0; i < items.size(); i++) if (items.get(i) == target) return i;
        for (int i = 0; i < items.size(); i++) if (Objects.equals(items.get(i), target)) return i;
        return -1;
    }

    private boolean restoreFullscreenEpisodeFocus() {
        if (mFocusEpisode == null) return false;
        if (!Objects.equals(getCurrentFlag(), mFocusFlag)) return false;
        BaseGridView view = getEpisodeView();
        if (!isVisible(view) || view.getAdapter() != mEpisodeAdapter) return false;
        List<Episode> items = mEpisodeAdapter.getItems();
        int position = findFocusEpisodePosition(items, mFocusEpisode);
        if (position < 0) return false;
        view.setSelectedPosition(position);
        return view.requestFocus();
    }

    private void enterFullscreen() {
        captureFullscreenFocus();
        mBinding.video.requestFocus();
        mBinding.video.setForeground(null);
        mBinding.video.setLayoutParams(new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        mBinding.flag.setSelectedPosition(mFlagAdapter.getPosition());
        mInput.setFullscreen(true);
        setFullscreen(true);
        mFocus2 = null;
    }

    private void exitFullscreen() {
        mBinding.video.setForeground(ResUtil.getDrawable(R.drawable.selector_video));
        mBinding.video.setLayoutParams(mFrameParams);
        mInput.setFullscreen(false);
        setFullscreen(false);
        mFocus2 = null;
        hideInfo();
        boolean restored = restoreFullscreenEpisodeFocus();
        clearFullscreenEpisodeFocus();
        if (!restored) getFocus1().requestFocus();
    }

    private void onContent() {
        if (mBinding.content.getTag() == null) return;
        ContentDialog.create().content(mBinding.content.getTag().toString()).show(this);
    }

    private void onKeep() {
        Keep keep = Keep.find(getHistoryKey());
        Notify.show(keep != null ? R.string.keep_del : R.string.keep_add);
        if (keep != null) keep.delete();
        else createKeep();
        checkKeepImg();
        RefreshEvent.keep();
    }

    private void onVideo() {
        if (!isFullscreen()) enterFullscreen();
    }

    private void onChange() {
        mVod.manualSwitchSource();
    }

    private void onRepeat() {
        player().setRepeatOne(!player().isRepeatOne());
        mBinding.control.action.repeat.setSelected(player().isRepeatOne());
    }

    @Override
    public void onRepeatModeChanged(int repeatMode) {
        mBinding.control.action.repeat.setSelected(player().isRepeatOne());
    }

    private void checkNext() {
        checkNext(true);
    }

    private void checkNext(boolean notify) {
        mVod.nextEpisode(notify);
    }

    private void checkPrev() {
        mVod.prevEpisode(true);
    }

    private void onNext(boolean notify) {
        Episode item = mEpisodeAdapter.getNext();
        if (!item.isSelected()) onItemClick(item);
        else if (notify) Notify.show(mHistory.isRevPlay() ? R.string.error_play_prev : R.string.error_play_next);
    }

    private void onPrev(boolean notify) {
        Episode item = mEpisodeAdapter.getPrev();
        if (!item.isSelected()) onItemClick(item);
        else if (notify) Notify.show(mHistory.isRevPlay() ? R.string.error_play_next : R.string.error_play_prev);
    }

    private void onScale() {
        setScale((getScale() + 1) % ResUtil.getStringArray(R.array.select_scale).length);
    }

    private void onSpeed() {
        SpeedSettingDialog.create().show(this);
        hideControl();
    }

    private void onTimer() {
        if (TimerDialog.show(this)) hideControl();
    }

    private void onSpeedAdd() {
        PlaybackAction.adjustSpeed(player(), mBinding.widget.message, true);
    }

    private void onSpeedSub() {
        PlaybackAction.adjustSpeed(player(), mBinding.widget.message, false);
    }

    private boolean onSpeedLong() {
        PlaybackAction.toggleSpeed(player(), mBinding.widget.message);
        return true;
    }

    private void onReset() {
        onRefresh();
    }

    private void onParse() {
        ParseDialog.create().show(this);
        hideControl();
    }

    private void onReplay() {
        mVod.replay();
    }

    @Override
    protected boolean onRefresh() {
        mVod.refresh();
        return true;
    }

    private void onOpening() {
        long position = player().getPosition();
        long duration = player().getDuration();
        if (player().canSetOpening(position, duration)) setOpening(position);
    }

    private void onOpeningAdd() {
        setOpening(Math.max(0, Math.max(0, mHistory.getOpening()) + 1000));
    }

    private void onOpeningSub() {
        setOpening(Math.max(0, Math.max(0, mHistory.getOpening()) - 1000));
    }

    private boolean onOpeningReset() {
        setOpening(History.AUTO_SKIP);
        return true;
    }

    private void setOpening(long opening) {
        mVod.setOpening(opening);
        mBinding.control.action.opening.setText(openingText(opening));
    }

    private String openingText(long opening) {
        return opening <= 0 ? getString(R.string.play_op) : Util.timeMs(opening);
    }

    private void onEnding() {
        long position = player().getPosition();
        long duration = player().getDuration();
        if (player().canSetEnding(position, duration)) setEnding(duration - position);
    }

    private void onEndingAdd() {
        setEnding(Math.max(0, Math.max(0, mHistory.getEnding()) + 1000));
    }

    private void onEndingSub() {
        setEnding(Math.max(0, Math.max(0, mHistory.getEnding()) - 1000));
    }

    private boolean onEndingReset() {
        setEnding(History.AUTO_SKIP);
        return true;
    }

    private void setEnding(long ending) {
        mVod.setEnding(ending);
        mBinding.control.action.ending.setText(endingText(ending));
    }

    private String endingText(long ending) {
        return ending <= 0 ? getString(R.string.play_ed) : Util.timeMs(ending);
    }

    private void onPlayer() {
        PlayerEngineDialog.show(this, isFullscreen());
        hideControl();
    }

    private void onDecoder() {
        DecoderSettingDialog.create().show(this);
        hideControl();
    }

    private void onEpisodes() {
        if (mEpisodeAdapter.getItemCount() > 1 && EpisodeListDialog.show(this)) hideControl();
    }

    @Override
    public List<Episode> getPlaybackEpisodes() {
        return mEpisodeAdapter == null ? List.of() : List.copyOf(mEpisodeAdapter.getItems());
    }

    @Override
    public void onEpisodeListCancelled() {
        if (!isFinishing() && isFullscreen()) showControl(mBinding.control.action.episodes);
    }

    private void onTrack(View view) {
        TrackDialog.create().type(Integer.parseInt(view.getTag().toString())).show(this);
        hideControl();
    }

    private void onEdition() {
        EditionDialog.create().show(this);
        hideControl();
    }

    private void onChapter() {
        ChapterDialog.create().show(this);
        hideControl();
    }

    private void onDiscMenu(View view) {
        openDiscMenu();
        hideControl();
    }

    private boolean onDiscMenuLong(View view) {
        if (openDiscPopupMenu()) hideControl();
        return true;
    }

    private void onDanmaku() {
        DanmakuDialog.create().show(this);
        hideControl();
    }

    private void onToggle() {
        if (isVisible(mBinding.control.getRoot())) hideControl();
        else showControl(getFocus2());
    }

    private void showProgress() {
        hideCenter();
        mBinding.progress.getRoot().setVisibility(View.VISIBLE);
        App.post(mR3, 0);
        hideError();
    }

    private void hideProgress() {
        mBinding.progress.getRoot().setVisibility(View.GONE);
        App.removeCallbacks(mR3);
        Traffic.reset();
    }

    private void showError(String text) {
        PlaybackAction.hideSpeedHint(mBinding.widget.message);
        mBinding.widget.error.setVisibility(View.VISIBLE);
        mBinding.widget.text.setText(text);
        hideProgress();
    }

    private void hideError() {
        mBinding.widget.error.setVisibility(View.GONE);
        mBinding.widget.text.setText("");
    }

    private void showInfo() {
        if (isVisible(mBinding.progress.getRoot())) return;
        mBinding.widget.top.setVisibility(View.VISIBLE);
        mBinding.widget.center.setVisibility(View.VISIBLE);
        setSeekPreviewTime(mBinding.widget.duration, mBinding.widget.position, 0);
    }

    private void hideInfo() {
        mBinding.widget.top.setVisibility(View.GONE);
        mBinding.widget.center.setVisibility(View.GONE);
    }

    private void showControl(View view) {
        mInput.cancelSeek();
        updateDiscMenuVisibility();
        mBinding.control.getRoot().setVisibility(View.VISIBLE);
        if (!view.isShown() || !view.requestFocus()) mBinding.control.action.shortcuts.getFocusTarget(view).requestFocus();
        setR1Callback();
    }

    private void hideControl() {
        mBinding.control.getRoot().setVisibility(View.GONE);
        App.removeCallbacks(mR1);
    }

    private void hideCenter() {
        mBinding.widget.statusIcon.setImageResource(R.drawable.ic_widget_play);
        hideInfo();
    }

    private void setTraffic() {
        Traffic.setSpeed(mBinding.progress.traffic);
        App.post(mR3, 1000);
    }

    private void setR1Callback() {
        if (isScrubbing()) return;
        App.post(mR1, Constant.INTERVAL_HIDE);
    }

    @Override
    protected void onScrubbingChanged(boolean scrubbing) {
        if (scrubbing) App.removeCallbacks(mR1);
        else if (isVisible(mBinding.control.getRoot())) setR1Callback();
    }

    private final CustomTarget<Drawable> mArtworkTarget = new CustomTarget<>() {
        @Override
        public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
            mBinding.player.setDefaultArtwork(resource);
        }

        @Override
        public void onLoadFailed(@Nullable Drawable errorDrawable) {
            mBinding.player.setDefaultArtwork(errorDrawable);
        }

        @Override
        public void onLoadCleared(@Nullable Drawable placeholder) {
            mBinding.player.setDefaultArtwork(null);
        }
    };

    private void setPartAdapter() {
        mPartAdapter.addAll(PartUtil.split(mHistory.getVodName()));
        mBinding.part.setVisibility(View.VISIBLE);
        updateFocus();
    }

    private void saveHistory(boolean exit) {
        if (!isWebPlaybackActive() && !isPlaybackCurrent()) return;
        long position = getActivePlaybackPosition();
        long duration = getActivePlaybackDuration();
        if (mVod != null) mVod.saveHistory(exit, System.currentTimeMillis(), position, duration);
    }

    private void checkKeepImg() {
        mBinding.keep.setCompoundDrawablesWithIntrinsicBounds(Keep.find(getHistoryKey()) == null ? R.drawable.ic_detail_keep_off : R.drawable.ic_detail_keep_on, 0, 0, 0);
    }

    private void createKeep() {
        Keep keep = new Keep();
        keep.setKey(getHistoryKey());
        keep.setCid(VodConfig.getCid());
        keep.setVodPic(mHistory.getVodPic());
        keep.setVodName(mHistory.getVodName());
        keep.setSiteName(getSite().getName());
        keep.setCreateTime(System.currentTimeMillis());
        keep.save();
    }

    private void updateKeep() {
        Keep keep = Keep.find(getHistoryKey());
        if (keep != null) {
            keep.setVodName(mHistory.getVodName());
            keep.setVodPic(mHistory.getVodPic());
            keep.save();
        }
    }

    private final PlaybackService.NavigationCallback mNavigationCallback = new PlaybackService.NavigationCallback() {

        @Override
        public Boolean isKept() {
            return mHistory == null ? null : Keep.find(getHistoryKey()) != null;
        }

        @Override
        public boolean onKeep() {
            if (mHistory == null) return false;
            VideoActivity.this.onKeep();
            return true;
        }

        @Override
        public void onSaveProgress() {
            saveHistory(true);
        }

        @Override
        public void onSpeedChanged(float speed) {
            if (isNativePlaybackCurrent()) mVod.setSpeed(speed);
        }

        @Override
        public boolean onPush(String url) {
            if (isFinishing() || isDestroyed()) return false;
            mVod.redirectPush(url);
            return true;
        }

        @Override
        public void onPlay() {
            VideoActivity.this.onPlay();
        }

        @Override
        public void onPause() {
            VideoActivity.this.onPaused();
        }

        @Override
        public void onNext() {
            checkNext();
        }

        @Override
        public void onPrev() {
            checkPrev();
        }

        @Override
        public void onStop() {
            finish();
        }

        @Override
        public void onReplay() {
            VideoActivity.this.onReplay();
        }
    };

    @Override
    protected String getPlaybackKey() {
        return getHistoryKey();
    }

    @Override
    protected void onPrepare() {
        setPlaybackMode();
    }

    @Override
    protected void onDecodeChanged() {
        setPlaybackMode();
    }

    @Override
    protected void onTracksChanged() {
        setTrackVisible();
    }

    @Override
    protected void onMediaOptionsChanged() {
        setMediaOptionVisible();
    }

    @Override
    protected void onError(String msg) {
        mVod.playbackError(msg);
    }

    @Override
    protected void onReclaim() {
        mVod.refresh();
    }

    @Override
    public void onDiscMenuStateChanged(@NonNull DiscMenuState state) {
        if (!isNativePlaybackCurrent()) return;
        super.onDiscMenuStateChanged(state);
        updateDiscMenuVisibility();
        if (isDiscMenuTransition()) hideProgress();
    }

    private void updateDiscMenuVisibility() {
        View button = mBinding.control.action.discMenu;
        boolean focused = button.hasFocus();
        boolean available = hasDiscMenu();
        button.setVisibility(available ? View.VISIBLE : View.GONE);
        if (!available && focused && mBinding.control.getRoot().getVisibility() == View.VISIBLE) mBinding.control.action.shortcuts.getFocusTarget(mBinding.control.action.opening).requestFocus();
    }

    @Override
    protected void onStateChanged(int state) {
        switch (state) {
            case Player.STATE_BUFFERING:
                if (isDiscMenuTransition()) hideProgress();
                else showProgress();
                mClock.setCallback(null);
                break;
            case Player.STATE_READY:
                hideProgress();
                player().reset();
                mVod.onSourcePlaybackReady();
                mVod.bindNativeSkip();
                mClock.setCallback(this);
                break;
            case Player.STATE_ENDED:
                hideProgress();
                if (isDiscMenuActive()) hideInfo();
                mClock.setCallback(null);
                if (isWebPlaybackActive()) onPlaybackEnded();
                break;
        }
    }

    @Override
    protected void onPreloadError(Object tag) {
        if (tag instanceof VodPlayRequest request) mVod.onPreloadError(request);
    }

    @Override
    protected void onPreloadTransition(Object tag, long oldPositionMs, long oldDurationMs) {
        mInput.cancelSeek();
        if (tag instanceof VodPlayRequest request) mVod.onPreloadTransition(request, oldPositionMs, oldDurationMs);
    }

    @Override
    protected void onPlaybackEnded() {
        if (ExternalPlayback.returnsResult(getIntent())) {
            externalPlaybackCompleted = true;
            finish();
            return;
        }
        mVod.playbackEnded();
    }

    @Override
    public void finish() {
        if (ExternalPlayback.returnsResult(getIntent())) ExternalPlayback.setResult(this, externalPlaybackCompleted ? getActivePlaybackDuration() : getActivePlaybackPosition(), externalPlaybackCompleted);
        super.finish();
    }

    @Override
    protected void onPlayingChanged(boolean isPlaying) {
        mVod.onPlayingChanged(isPlaying && isPlayerPlaying());
        if (isDiscMenuActive()) {
            hideInfo();
        } else if (isPlaying) {
            hideCenter();
        } else if (isPaused() || isWebPlaybackActive()) {
            if (isFullscreen()) showInfo();
            else hideInfo();
        }
    }

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (!playWhenReady && isOwner()) mInput.cancelSeek();
    }

    @Override
    public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
        if (isPlaybackCurrent()) mVod.onPositionDiscontinuity(oldPosition, newPosition, reason);
    }

    @Override
    public void onTimeChanged(long time) {
        if (!canTrackPlaybackProgress()) return;
        long position = getPlayerPosition();
        long duration = getPlayerDuration();
        if (position < 0) return;
        mVod.onTimeChanged(time, position, duration);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        if (isRedirect()) return;
        if (event.getType() == RefreshEvent.Type.DETAIL) mVod.requestDetail();
        else if (event.getType() == RefreshEvent.Type.PLAYER) mVod.refresh();
        else if (event.getType() == RefreshEvent.Type.KEEP) checkKeepImg();
        else if (event.getType() == RefreshEvent.Type.SUBTITLE) player().setSub(Sub.from(event.getPath()));
        else if (event.getType() == RefreshEvent.Type.DANMAKU) player().setDanmaku(Danmaku.from(event.getPath()));
    }

    @Override
    protected long startPositionMs() {
        return mVod == null ? C.TIME_UNSET : mVod.startPositionMs();
    }

    @Override
    protected boolean supportsWebSeek() {
        return true;
    }

    @Override
    protected void onWebProgressChanged(boolean visible) {
        if (visible) showProgress();
        else hideProgress();
    }

    @Override
    protected void onWebPlaybackChanged(boolean active) {
        if (active) setWebEpisodeRepeatSuppressed(isEpisodeEndTimerArmed());
        PlaybackAction.setWebPlaybackMode(active, mBinding.control.action.player, mBinding.control.action.decoder, mBinding.control.action.reset, mBinding.control.action.replay, mBinding.control.action.repeat, mBinding.control.action.speed, mBinding.control.action.scale, mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video, mBinding.control.action.danmaku, mBinding.control.action.edition, mBinding.control.action.chapter, mBinding.control.action.opening, mBinding.control.action.ending);
        if (!active) {
            setPlaybackMode();
            setTrackVisible();
            setMediaOptionVisible();
            mBinding.control.action.danmaku.setVisibility(DanmakuSetting.isLoad() ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    protected void onWebFullscreenChanged(boolean fullscreen) {
        if (fullscreen) {
            webFullscreen = !isFullscreen();
            if (webFullscreen) enterFullscreen();
        } else if (webFullscreen) {
            webFullscreen = false;
            if (isFullscreen()) exitFullscreen();
        }
    }

    private void setTrackVisible() {
        if (isWebPlaybackActive()) return;
        boolean hasVideoQualities = mVod != null && mVod.getYouTubeVideoQualities() != null;
        PlaybackAction.setTracks(getPlaybackPlayer(), mBinding.control.action.text, mBinding.control.action.audio, mBinding.control.action.video, hasVideoQualities);
    }

    private void setMediaOptionVisible() {
        if (isWebPlaybackActive()) return;
        PlaybackAction.setMediaOptions(player(), mBinding.control.action.edition, mBinding.control.action.chapter);
    }

    @Override
    public void onItemClick(Vod item) {
        if (item.isFolder()) openFolder(item.getSiteKey(), Result.folder(item));
        else mVod.selectSource(item);
    }

    @Override
    public void onParse(Parse item) {
        mVod.selectParse(item);
    }

    private void onPaused() {
        mInput.cancelSeek();
        if (pauseWebPlayback()) return;
        controller().pause();
    }

    private void onPlay() {
        mInput.cancelSeek();
        if (resumeWebPlayback()) return;
        if (mHistory != null && isEnded() && !isDiscMenuActive() && !isIsoPlaybackOngoing()) controller().seekTo(mVod.openingPositionMs());
        if (!player().isEmpty() && isIdle()) controller().prepare();
        if (isEnded() && isIsoPlaybackOngoing()) controller().setPlayWhenReady(true);
        else controller().play();
    }

    private boolean isPlayingForControls() {
        if (isWebPlaybackActive()) return isWebPlaybackPlaying();
        return player().isPlaying() || ((isDiscMenuActive() || (isEnded() && isIsoPlaybackOngoing())) && controller().getPlayWhenReady());
    }

    private boolean onSeekBack() {
        mInput.cancelSeek();
        controller().seekBack();
        return true;
    }

    private boolean onSeekForward() {
        mInput.cancelSeek();
        controller().seekForward();
        return true;
    }

    private boolean isFullscreen() {
        return fullscreen;
    }

    @Override
    public boolean isPlaybackFullscreen() {
        return isFullscreen();
    }

    private void setFullscreen(boolean fullscreen) {
        this.fullscreen = fullscreen;
    }

    public boolean isUseParse() {
        return useParse;
    }

    public void setUseParse(boolean useParse) {
        this.useParse = useParse;
    }

    private View getFocus1() {
        return mFocus1 == null || !mFocus1.isAttachedToWindow() || !mFocus1.isShown() ? mBinding.video : mFocus1;
    }

    private View getFocus2() {
        return mFocus2 == null || !mFocus2.isAttachedToWindow() || mFocus2.getVisibility() != View.VISIBLE || mFocus2 == mBinding.control.action.opening || mFocus2 == mBinding.control.action.ending ? mBinding.control.action.next : mFocus2;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        KeyEvent playbackEvent = pairPlaybackKeyRelease(event);
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_MENU && KeyUtil.isActionDown(event)) mInput.cancelSeek();
        boolean discMenuShortcut = keyCode == KeyEvent.KEYCODE_MEDIA_TOP_MENU || keyCode == KeyEvent.KEYCODE_TV_CONTENTS_MENU;
        boolean discMenuNavigation = keyCode != KeyEvent.KEYCODE_MENU && isFullscreen() && isGone(mBinding.control.getRoot());
        boolean watchDiscKeys = discMenuShortcut || discMenuNavigation;
        if (dispatchDiscMenuKey(event, watchDiscKeys)) {
            if (watchDiscKeys) {
                mInput.cancelSeek();
                hideControl();
            }
            return true;
        }
        if (isFullscreen() && KeyUtil.isMenuKey(event)) onToggle();
        if (isVisible(mBinding.control.getRoot())) setR1Callback();
        if (isVisible(mBinding.control.getRoot())) mFocus2 = getCurrentFocus();
        if (isFullscreen() && isGone(mBinding.control.getRoot()) && service() != null && mInput.onKeyEvent(playbackEvent)) return true;
        if (KeyUtil.isMediaFastForward(event)) return onSeekForward();
        if (KeyUtil.isMediaRewind(event)) return onSeekBack();
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onSeeking(long time) {
        hideProgress();
        mBinding.widget.center.setVisibility(View.VISIBLE);
        setSeekPreviewTime(mBinding.widget.duration, mBinding.widget.position, time);
        mBinding.widget.statusIcon.setImageResource(time > 0 ? R.drawable.ic_widget_forward : R.drawable.ic_widget_rewind);
    }

    @Override
    public void onSeekEnd(long time) {
        hideCenter();
        seekTo(time);
    }

    @Override
    public void onSeekCancel() {
        hideCenter();
    }

    @Override
    public boolean onSpeedPressStart() {
        if (!player().isPlaying()) return false;
        return PlaybackAction.startSpeedPress(player(), mBinding.widget.message);
    }

    @Override
    public void onSpeedPressEnd() {
        PlaybackAction.endSpeedPress(player(), mBinding.widget.message);
    }

    @Override
    public void onKeyUp() {
        long position = player().getPosition();
        long duration = player().getDuration();
        if (player().canSetOpening(position, duration)) showControl(mBinding.control.action.opening);
        else if (player().canSetEnding(position, duration)) showControl(mBinding.control.action.ending);
        else showControl(getFocus2());
    }

    @Override
    public void onKeyDown() {
        showControl(getFocus2());
    }

    @Override
    public void onKeyCenter() {
        if (isPlayingForControls()) onPaused();
        else if (!isWebPlaybackActive() && player().isEmpty()) onRefresh();
        else onPlay();
        hideControl();
    }

    @Override
    public void onSingleTap() {
        if (isFullscreen()) onToggle();
    }

    @Override
    public void onDoubleTap() {
        if (isFullscreen()) onKeyCenter();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == RESULT_OK && requestCode == 1001) PlaybackIntent.onExternalResult(data, service()::dispatchNext, controller()::seekTo);
    }

    @Override
    protected void onStart() {
        super.onStart();
        mClock.stop().start();
    }

    @Override
    protected void onStop() {
        mInput.cancelSeek();
        super.onStop();
        saveHistory(false);
        if (PlayerSetting.isBackgroundOff()) mClock.stop();
    }

    @Override
    protected void onBackInvoked() {
        if (handleWebViewNavigation()) {
            return;
        } else if (isVisible(mBinding.control.getRoot())) {
            hideControl();
        } else if (handleDiscMenuBack()) {
            mInput.cancelSeek();
        } else if (isVisible(mBinding.widget.center)) {
            mInput.cancelSeek();
            hideCenter();
        } else if (isFullscreen()) {
            exitFullscreen();
        } else {
            mViewModel.stopSearch();
            if (isTaskRoot()) startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            super.onBackInvoked();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!getEpisodeMeasureEnvKey().equals(mEpisodeMeasureEnvKey)) scheduleEpisodeRefresh(true);
        else onEpisodeWidthChanged();
    }

    @Override
    protected void onPlaybackBindingReplaced() {
        if (mVod != null) mVod.clearEpisodeEndTimer();
    }

    @Override
    protected void onDestroy() {
        clearFullscreenEpisodeFocus();
        mBinding.scroll.removeCallbacks(mEpisodeRefreshRunnable);
        mEpisodeMeasureBinding = null;
        mEpisodeMetrics = null;
        mEpisodeListCache.evictAll();
        mInput.cancelSeek();
        if (mVod != null) {
            mVod.clearEpisodeEndTimer();
            mVod.releaseNativeSkip();
        }
        mClock.release();
        saveHistory(true);
        if (isBindingOwner()) DanmakuApi.cancelAutomaticSearch();
        RefreshEvent.keep();
        App.removeCallbacks(mR1, mR3, mR4);
        super.onDestroy();
    }
}
