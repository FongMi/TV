package com.fongmi.android.tv.ui.dialog;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogSubtitleTranslationBinding;
import com.fongmi.android.tv.databinding.ViewSettingSliderBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.PlayerManager.SubtitleTranslationScope;
import com.fongmi.android.tv.player.PlayerManager.SubtitleTranslationTarget;
import com.fongmi.android.tv.player.PlayerManager.SubtitleTranslationTrack;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.audio.AudioTranslationService.Route;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SliderUtil;
import com.fongmi.android.tv.utils.SubtitleOffsetUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.runtime.OcrRuntime;
import com.github.catvod.utils.RuntimeModule;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class TrackTranslationDialog {

    private static final String TAG = "TrackTranslationDialog";
    private static final int DEFAULT_FOCUS = -1;
    private static final long STATUS_UPDATE_MS = 350;
    private static final float AUDIO_OFFSET_STEP_MS = 100;
    private static final List<String> DOUBAO_MANDARIN_VARIANTS = List.of("lany", "shaanxi", "jilu", "jlua", "sc");

    private final PlaybackActivity activity;
    private final PlayerManager player;
    private final boolean audioTrack;
    private final long playbackAttempt;
    @Nullable private final String playbackId;
    private final Deque<Step> history = new ArrayDeque<>();
    private final Runnable updateStatus = this::pollStatus;
    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            goBack();
        }
    };
    private DialogFragment sheet;
    private DialogSubtitleTranslationBinding binding;
    private View stop;
    private Step step;
    private PlaybackState playbackState;

    private TrackTranslationDialog(PlaybackActivity activity, PlayerManager player, @C.TrackType int type) {
        this.activity = activity;
        this.player = player;
        this.audioTrack = type == C.TRACK_TYPE_AUDIO;
        this.playbackAttempt = player.getPlaybackAttempt();
        this.playbackId = player.getPlaybackId();
    }

    static boolean canShow(PlayerManager player, @C.TrackType int type) {
        if (player.isReleased()) return false;
        return switch (type) {
            case C.TRACK_TYPE_AUDIO -> player.haveTrack(C.TRACK_TYPE_AUDIO) || player.isAudioSubtitleTranslationEnabled();
            case C.TRACK_TYPE_TEXT -> player.hasActiveTextSubtitleTranslation() || player.getSubtitleTranslationScope() != null;
            default -> false;
        };
    }

    static boolean show(PlaybackActivity activity, PlayerManager player, @C.TrackType int type) {
        if (!canShow(player, type)) return false;
        TrackTranslationDialog picker = new TrackTranslationDialog(activity, player, type);
        picker.playbackState = picker.readPlaybackState();
        picker.open(picker.rootPage(picker.playbackState));
        return picker.sheet != null;
    }

    private static boolean hasSubtitleService() {
        return SubtitleTranslationSetting.getPreferredConfig() != null;
    }

    private Page rootPage(PlaybackState state) {
        return audioTrack ? audioPage(state) : subtitlePage(state);
    }

    private Page subtitlePage(PlaybackState state) {
        SubtitleTranslationScope scope = player.getSubtitleTranslationScope();
        boolean translateSubtitles = hasSubtitleService();
        SubtitleTranslationTarget target = scope == null ? null : scope.getTarget();
        boolean canStart = canStartSubtitles(state, scope, target, translateSubtitles);
        List<Choice> choices = new ArrayList<>();
        if (canStart) choices.add(new Choice(R.id.translationCurrentSubtitles, activity.getString(R.string.translation_current_subtitles), this::startQuickSubtitles));
        if (state.liveSubtitles() || canStart) addTargetLanguage(choices, R.id.translationLanguage, subtitleTargetLanguage(), this::onSubtitleTargetLanguage);
        if (scope != null) addTrackOptions(choices, trackOptions(scope, target, translateSubtitles));
        int help = choices.isEmpty() && scope != null && !translateSubtitles ? R.string.translation_no_service : 0;
        return new Page(R.string.subtitle_translation_title, choices, help);
    }

    private boolean canStartSubtitles(PlaybackState state, @Nullable SubtitleTranslationScope scope, @Nullable SubtitleTranslationTarget target, boolean translateSubtitles) {
        if (scope == null || state.liveSubtitles() || state.translatingFile() || state.translatedTrackSelected()) return false;
        if (translateSubtitles && (target != null || !scope.sources().isEmpty())) return true;
        return target != null && player.canReuseSubtitle(scope, target, subtitleTargetLanguage());
    }

    private Page audioPage(PlaybackState state) {
        List<Choice> choices = new ArrayList<>();
        AudioTranslationService service = state.audioService();
        if (service != null && !state.translatingAudio()) choices.add(new Choice(R.id.translationCurrentAudio, activity.getString(R.string.translation_current_audio), this::startCurrentAudio));
        if (service != null || state.translatingAudio()) addTargetLanguage(choices, R.id.translationAudioTargetLanguage, audioTargetLanguage(), this::onAudioTargetLanguage);
        addAudioSourceLanguage(choices, service);
        return new Page(R.string.audio_translation_title, choices, state.audioHelp());
    }

    private void addTargetLanguage(List<Choice> choices, @IdRes int id, String language, Runnable action) {
        choices.add(new Choice(id, activity.getString(R.string.translation_target_language, languageName(language)), action));
    }

    private Page trackOptions(SubtitleTranslationScope scope, @Nullable SubtitleTranslationTarget target, boolean translateSubtitles) {
        List<Choice> tracks = new ArrayList<>();
        if (translateSubtitles) addSubtitleSources(tracks, scope, target == null ? null : target.track());
        if (!scope.translated().isEmpty()) tracks.add(new Choice(activity.getString(R.string.content_translation_export), () -> chooseExport(scope.translated())));
        return new Page(R.string.translation_track_details, tracks);
    }

    private void addTrackOptions(List<Choice> choices, Page details) {
        if (!details.choices().isEmpty()) choices.add(new Choice(R.id.translationTrackOptions, activity.getString(details.title()), () -> open(details)));
    }

    private void addAudioSourceLanguage(List<Choice> choices, @Nullable AudioTranslationService service) {
        if (service == null || service.sourceLanguages().isEmpty()) return;
        choices.add(new Choice(R.id.translationAudioLanguage, activity.getString(R.string.audio_translation_language), () -> chooseAudioLanguage(service, getSelectedAudioTrack())));
    }

    private String subtitleTargetLanguage() {
        String language = player.getLiveSubtitleTranslationLanguage();
        return language == null ? SubtitleTranslationSetting.getTargetLanguage() : language;
    }

    private void startQuickSubtitles() {
        if (!isCurrentPlayback()) return;
        SubtitleTranslationScope current = player.getSubtitleTranslationScope();
        if (current == null) return;
        SubtitleTranslationTarget target = current.getTarget();
        String language = SubtitleTranslationSetting.getTargetLanguage();
        if (target != null && player.selectReusableSubtitle(current, target, language)) {
            sheet.dismiss();
            return;
        }
        if (!hasSubtitleService()) return;
        if (target == null) {
            Page details = trackOptions(current, null, true);
            if (!details.choices().isEmpty()) open(details);
            return;
        }
        translateQuickTarget(current, target, language);
    }

    private void translateQuickTarget(SubtitleTranslationScope current, SubtitleTranslationTarget target, String language) {
        SubtitleTranslationTrack track = target.track();
        if (track != null && track.isBitmap()) {
            String label = bitmapLabel(track);
            chooseOcrModel(model -> startQuickWholeTranslation(current, target, model, language, label));
        } else if (track != null && track.live()) {
            startLiveTranslation(current, track, language);
        } else {
            String label = target.source() == null ? embeddedLabel(track) : sourceName(target.source(), 0);
            startQuickWholeTranslation(current, target, null, language, label);
        }
    }

    private void startQuickWholeTranslation(SubtitleTranslationScope scope, SubtitleTranslationTarget target, @Nullable OcrRuntime.Model model, String language, String source) {
        startFileTranslation(source, language, (code, title) -> player.startWholeSubtitleTranslation(scope, target, model, code, title));
    }

    private void onSubtitleTargetLanguage() {
        chooseSubtitleLanguage(subtitleTargetLanguage(), this::setSubtitleTargetLanguage);
    }

    private void onAudioTargetLanguage() {
        chooseTargetLanguage(AudioTranslationService.TARGET_LANGUAGES, audioTargetLanguage(), this::setAudioTargetLanguage);
    }

    private void chooseSubtitleLanguage(String selected, Consumer<String> selection) {
        chooseTargetLanguage(SubtitleTranslationSetting.TARGET_LANGUAGES, selected, selection);
    }

    private void chooseTargetLanguage(List<String> languages, String selected, Consumer<String> selection) {
        List<Choice> choices = new ArrayList<>();
        for (String code : languages) choices.add(new Choice(languageName(code), () -> selection.accept(code), View.NO_ID, code.equals(selected)));
        open(new Page(R.string.content_translation_language, choices));
    }

    private void setSubtitleTargetLanguage(String language) {
        if (!isCurrentPlayback()) return;
        if (player.isLiveSubtitleTranslationRunning() && !player.setLiveSubtitleTranslationLanguage(language)) return;
        SubtitleTranslationSetting.putTargetLanguage(language);
        goBack();
    }

    private String audioTargetLanguage() {
        String current = player.getAudioTranslationTargetLanguage();
        return current == null ? AudioTranslationSetting.getTargetLanguage() : current;
    }

    private void setAudioTargetLanguage(String language) {
        if (!isCurrentPlayback()) return;
        if (player.isAudioSubtitleTranslationEnabled() && !player.setAudioTranslationTargetLanguage(language)) {
            Notify.show(R.string.audio_translation_language_failed);
            return;
        }
        AudioTranslationSetting.putTargetLanguage(language);
        goBack();
    }

    private void addSubtitleSources(List<Choice> choices, SubtitleTranslationScope scope, @Nullable SubtitleTranslationTrack quickTrack) {
        for (MediaItem.SubtitleConfiguration source : scope.sources()) addExternalSubtitleChoice(choices, scope, source);
        for (SubtitleTranslationTrack track : scope.tracks()) addTrackChoices(choices, scope, track, track != quickTrack);
    }

    private void addExternalSubtitleChoice(List<Choice> choices, SubtitleTranslationScope scope, MediaItem.SubtitleConfiguration source) {
        String label = sourceName(source, choices.size());
        String action = activity.getString(R.string.content_translation_external, label);
        choices.add(new Choice(action, () -> chooseLanguages(label, (language, title) -> player.startSubtitleTranslation(scope, source, language, title))));
    }

    private void startCurrentAudio() {
        if (!isCurrentPlayback()) return;
        if (player.isAudioSubtitleTranslationEnabled()) {
            sheet.dismiss();
            return;
        }
        AudioTranslationService service = player.getPreferredAudioTranslationService();
        TrackSelectionOverride track = getSelectedAudioTrack();
        if (service == null || track == null) {
            renderRoot(View.NO_ID);
            return;
        }
        startAudioTranslation(service, player.getRememberedAudioTranslationLanguage(service), track);
    }

    private void chooseAudioLanguage(AudioTranslationService service, @Nullable TrackSelectionOverride track) {
        if (track == null) return;
        List<Choice> choices = new ArrayList<>();
        String trackLanguage = player.getAudioTranslationTrackLanguage(service);
        for (String language : service.sourceLanguages()) choices.add(new Choice(audioSourceLanguageLabel(language, trackLanguage), () -> startAudioTranslation(service, language, track)));
        open(new Page(R.string.audio_translation_language, choices));
    }

    private String audioSourceLanguageLabel(String language, String trackLanguage) {
        String name = doubaoLanguageName(language);
        return language.equals(trackLanguage) ? activity.getString(R.string.audio_translation_track_language, name) : name;
    }

    private String doubaoLanguageName(String language) {
        int variant = DOUBAO_MANDARIN_VARIANTS.indexOf(language);
        if (variant >= 0) return activity.getResources().getStringArray(R.array.audio_translation_mandarin_variants)[variant];
        return switch (language) {
            case "auto" -> activity.getString(R.string.audio_translation_automatic);
            case "es" -> Locale.forLanguageTag("es-MX").getDisplayName();
            case "pt" -> Locale.forLanguageTag("pt-BR").getDisplayName();
            case "sh-CN" -> activity.getString(R.string.audio_translation_shanghainese);
            default -> Locale.forLanguageTag(language).getDisplayLanguage();
        };
    }

    private void startAudioTranslation(AudioTranslationService service, String sourceLanguage, TrackSelectionOverride track) {
        if (!isCurrentAudioTrack(track)) return;
        String target = audioTargetLanguage();
        List<Route> routes = player.getAudioTranslationRoutes(service, sourceLanguage, target);
        if (player.startAudioTranslation(routes, target)) sheet.dismiss();
        else Notify.show(R.string.audio_translation_start_failed);
    }

    @Nullable
    private TrackSelectionOverride getSelectedAudioTrack() {
        return isCurrentPlayback() ? AudioTranslationService.selectedAudioTrack(player.getCurrentTracks()) : null;
    }

    private boolean isCurrentAudioTrack(TrackSelectionOverride track) {
        return track.equals(getSelectedAudioTrack());
    }

    private boolean isCurrentPlayback() {
        return activity.getPlaybackPlayer() == player && !player.isReleased() && player.getPlaybackAttempt() == playbackAttempt && Objects.equals(player.getPlaybackId(), playbackId);
    }

    private void addTrackChoices(List<Choice> choices, SubtitleTranslationScope scope, SubtitleTranslationTrack track, boolean showLive) {
        if (track.isBitmap()) {
            String label = bitmapLabel(track);
            choices.add(new Choice(label, () -> chooseOcrModel(model -> chooseEmbeddedLanguage(scope, track, model, label + " · " + modelName(model)))));
        } else if (track.embedded() != null) {
            String label = embeddedLabel(track);
            choices.add(new Choice(label, () -> chooseEmbeddedLanguage(scope, track, null, label)));
        }
        if (track.live() && (showLive || track.isBitmap())) {
            String label = activity.getString(track.secondary() ? R.string.content_translation_secondary_live : R.string.content_translation_live);
            choices.add(new Choice(label, () -> chooseLiveLanguage(scope, track)));
        }
    }

    private String embeddedLabel(SubtitleTranslationTrack track) {
        return activity.getString(track.secondary() ? R.string.content_translation_secondary_embedded : R.string.content_translation_embedded);
    }

    private String bitmapLabel(SubtitleTranslationTrack track) {
        boolean dvb = MimeTypes.APPLICATION_DVBSUBS.equals(track.embedded().mimeType());
        if (dvb) return activity.getString(track.secondary() ? R.string.content_translation_secondary_dvb : R.string.content_translation_dvb);
        return activity.getString(track.secondary() ? R.string.content_translation_secondary_pgs : R.string.content_translation_pgs);
    }

    private void chooseOcrModel(Consumer<OcrRuntime.Model> select) {
        try {
            List<Choice> choices = ocrModelChoices(select);
            if (choices.isEmpty()) Notify.show(Notify.getMissingModuleMessage(RuntimeModule.OCR));
            else open(new Page(R.string.content_translation_ocr_model, choices));
        } catch (IOException e) {
            Notify.show(Notify.getError(e));
        }
    }

    private List<Choice> ocrModelChoices(Consumer<OcrRuntime.Model> select) throws IOException {
        List<Choice> choices = new ArrayList<>();
        for (OcrRuntime.Model model : OcrRuntime.Model.values()) {
            if (!model.isAvailable()) continue;
            choices.add(new Choice(modelName(model), () -> select.accept(model)));
        }
        return choices;
    }

    private String modelName(OcrRuntime.Model model) {
        return activity.getString(switch (model) {
            case LATIN -> R.string.content_translation_ocr_latin;
            case CHINESE -> R.string.content_translation_ocr_chinese;
            case JAPANESE -> R.string.content_translation_ocr_japanese;
            case KOREAN -> R.string.content_translation_ocr_korean;
        });
    }

    private void chooseEmbeddedLanguage(SubtitleTranslationScope scope, SubtitleTranslationTrack track, @Nullable OcrRuntime.Model model, String source) {
        chooseLanguages(source, (language, title) -> player.startEmbeddedSubtitleTranslation(scope, track, model, language, title));
    }

    private void chooseLiveLanguage(SubtitleTranslationScope scope, SubtitleTranslationTrack track) {
        chooseSubtitleLanguage(SubtitleTranslationSetting.getTargetLanguage(), code -> startLiveTranslation(scope, track, code));
    }

    private void startLiveTranslation(SubtitleTranslationScope scope, SubtitleTranslationTrack track, String language) {
        if (track.isLiveBitmap()) chooseOcrModel(model -> onLiveTranslationStarted(player.startLiveBitmapSubtitleTranslation(scope, track, model, language), language));
        else onLiveTranslationStarted(player.startLiveSubtitleTranslation(scope, track, language), language);
    }

    private void onLiveTranslationStarted(boolean started, String language) {
        if (!started) return;
        SubtitleTranslationSetting.putTargetLanguage(language);
        sheet.dismiss();
    }

    private void chooseLanguages(String source, BiConsumer<String, String> translate) {
        chooseSubtitleLanguage(SubtitleTranslationSetting.getTargetLanguage(), code -> startFileTranslation(source, code, translate));
    }

    private void startFileTranslation(String source, String language, BiConsumer<String, String> translate) {
        if (!isCurrentPlayback()) return;
        SubtitleTranslationSetting.putTargetLanguage(language);
        translate.accept(language, activity.getString(R.string.content_translation_track, source, languageName(language)));
        history.clear();
        renderRoot(View.NO_ID);
    }

    private String languageName(String code) {
        return switch (code) {
            case "zh-TW" -> activity.getString(R.string.content_translation_traditional_chinese);
            case "zh-CN" -> activity.getString(R.string.content_translation_simplified_chinese);
            default -> Locale.forLanguageTag(code).getDisplayName(activity.getResources().getConfiguration().getLocales().get(0));
        };
    }

    private void chooseExport(List<MediaItem.SubtitleConfiguration> translated) {
        if (translated.size() == 1) {
            export(translated.get(0));
            return;
        }
        List<Choice> choices = new ArrayList<>();
        for (MediaItem.SubtitleConfiguration track : translated) choices.add(new Choice(sourceName(track, choices.size()), () -> export(track)));
        open(new Page(R.string.content_translation_export, choices));
    }

    private String sourceName(MediaItem.SubtitleConfiguration source, int index) {
        return source.label == null || source.label.isBlank() ? activity.getString(R.string.content_translation_source, index + 1) : source.label;
    }

    private void export(MediaItem.SubtitleConfiguration track) {
        finish(() -> exportIfCurrent(track));
    }

    private void exportIfCurrent(MediaItem.SubtitleConfiguration track) {
        SubtitleTranslationScope current = player.getSubtitleTranslationScope();
        if (current != null && current.translated().contains(track)) activity.exportTranslatedSubtitle(track);
    }

    private void finish(Runnable action) {
        if (isCurrentPlayback()) action.run();
        if (sheet != null) sheet.dismiss();
    }

    private void open(Page page) {
        if (sheet == null) {
            show(page);
        } else {
            history.push(step);
            render(new Step(page, DEFAULT_FOCUS));
        }
    }

    private void show(Page page) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        step = new Step(page, DEFAULT_FOCUS);
        sheet = PlaybackDialog.usesSideSheet(activity) ? new SideSheet(this) : new BottomSheet(this);
        sheet.showNow(manager, TAG);
    }

    private void bind(DialogFragment fragment) {
        binding = DialogSubtitleTranslationBinding.bind(fragment.requireView());
        fragment.getViewLifecycleOwner().getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onDestroy(@NonNull LifecycleOwner owner) {
                binding.getRoot().removeCallbacks(updateStatus);
            }
        });
        stop = PlaybackDialog.addActionRow(binding.statusAction, activity.getText(R.string.translation_stop), this::onStopTranslation);
        stop.setId(R.id.stop);
        if (fragment.requireDialog() instanceof ComponentDialog dialog) dialog.getOnBackPressedDispatcher().addCallback(fragment.getViewLifecycleOwner(), backCallback);
        render(step);
        binding.getRoot().postDelayed(updateStatus, STATUS_UPDATE_MS);
        activity.getPlaybackPlayerState().observe(fragment.getViewLifecycleOwner(), current -> {
            if (current != player) fragment.dismiss();
        });
    }

    private void onStopTranslation(View view) {
        finish(audioTrack ? player::stopAudioSubtitleTranslation : player::stopTextSubtitleTranslation);
    }

    private void goBack() {
        if (history.isEmpty()) {
            sheet.dismiss();
            return;
        }
        Step previous = history.pop();
        if (history.isEmpty()) renderRoot(previous.actionId());
        else render(previous);
    }

    private void renderRoot(@IdRes int actionId) {
        renderRoot(readPlaybackState(), actionId);
    }

    private void renderRoot(PlaybackState state, @IdRes int actionId) {
        playbackState = state;
        Page page = rootPage(state);
        render(new Step(page, page.positionOf(actionId)));
    }

    private void render(Step next) {
        step = next;
        Page page = next.page();
        binding.title.setText(page.title());
        backCallback.setEnabled(!history.isEmpty());
        binding.options.removeAllViews();
        List<Choice> choices = page.choices();
        for (int i = 0; i < choices.size(); i++) addOption(choices.get(i), i);
        boolean active = history.isEmpty() && playbackState.active();
        if (active && audioTrack) addAudioOffset();
        binding.scroll.setVisibility(active || !choices.isEmpty() ? View.VISIBLE : View.GONE);
        binding.scroll.scrollTo(0, 0);
        updateTranslationStatus();
        if (Util.isLeanback()) focusOption(next.position());
    }

    private void addAudioOffset() {
        ViewSettingSliderBinding offset = ViewSettingSliderBinding.inflate(LayoutInflater.from(binding.options.getContext()), binding.options, true);
        offset.title.setText(R.string.audio_translation_offset);
        offset.slider.setContentDescription(offset.title.getText());
        long limit = SubtitleOffsetUtil.MAX_AUDIO_TRANSLATION_OFFSET_MS;
        offset.slider.setValueFrom(-limit);
        offset.slider.setValueTo(limit);
        offset.slider.setStepSize(AUDIO_OFFSET_STEP_MS);
        offset.slider.setLabelFormatter(this::formatAudioOffset);
        updateAudioOffset(offset);
        offset.slider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) setAudioOffset(offset, Math.round(value));
        });
        View reset = PlaybackDialog.addActionRow(binding.options, activity.getText(R.string.subtitle_offset_reset), view -> setAudioOffset(offset, 0));
        layoutAudioOffset(offset, reset);
    }

    private static void layoutAudioOffset(ViewSettingSliderBinding offset, View reset) {
        int start = reset.getPaddingStart();
        int end = reset.getPaddingEnd();
        View labels = (View) offset.title.getParent();
        labels.setPaddingRelative(start, labels.getPaddingTop(), end, labels.getPaddingBottom());

        int trackInset = offset.slider.getTrackSidePadding() - offset.slider.getTrackCornerSize();
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) offset.slider.getLayoutParams();
        margins.setMarginStart(start - trackInset);
        margins.setMarginEnd(end - trackInset);
        offset.slider.setLayoutParams(margins);

        if (Util.isLeanback()) spaceLeanbackAudioOffset(offset.getRoot(), reset);
    }

    private static void spaceLeanbackAudioOffset(View offset, View reset) {
        ViewGroup.MarginLayoutParams offsetMargins = (ViewGroup.MarginLayoutParams) offset.getLayoutParams();
        offsetMargins.topMargin = reset.getResources().getDimensionPixelSize(R.dimen.playback_dialog_spacing);
        offset.setLayoutParams(offsetMargins);
        ViewGroup.MarginLayoutParams resetMargins = (ViewGroup.MarginLayoutParams) reset.getLayoutParams();
        resetMargins.topMargin = 0;
        reset.setLayoutParams(resetMargins);
    }

    private void setAudioOffset(ViewSettingSliderBinding offset, long valueMs) {
        if (!isCurrentPlayback() || !player.isAudioSubtitleTranslationEnabled()) return;
        player.setAudioSubtitleOffsetMs(valueMs);
        updateAudioOffset(offset);
    }

    private void updateAudioOffset(ViewSettingSliderBinding offset) {
        long valueMs = player.getAudioSubtitleOffsetMs();
        SliderUtil.setValue(offset.slider, valueMs);
        offset.value.setText(formatAudioOffset(valueMs));
    }

    private String formatAudioOffset(float valueMs) {
        return String.format(Locale.getDefault(), "%+.3fs", valueMs / 1000.0f);
    }

    private void focusOption(int position) {
        View option = binding.options.getChildAt(position);
        if (option == null) option = binding.statusAction.getVisibility() == View.VISIBLE ? stop : binding.options.getChildAt(0);
        if (option != null) option.post(option::requestFocusFromTouch);
    }

    private void pollStatus() {
        if (!isCurrentPlayback()) {
            sheet.dismiss();
            return;
        }
        PlaybackState state = readPlaybackState();
        if (history.isEmpty()) {
            refreshRoot(state);
        } else if (!state.hasSameTracks(playbackState)) {
            int action = history.getLast().actionId();
            history.clear();
            renderRoot(state, action);
        }
        binding.getRoot().postDelayed(updateStatus, STATUS_UPDATE_MS);
    }

    private void refreshRoot(PlaybackState state) {
        if (!state.equals(playbackState)) {
            View focused = binding.options.getFocusedChild();
            renderRoot(state, focused == null ? View.NO_ID : focused.getId());
        } else {
            updateTranslationStatus();
        }
    }

    private PlaybackState readPlaybackState() {
        boolean ready = player.getPlaybackState() == Player.STATE_READY;
        Tracks tracks = player.getCurrentTracks();
        if (audioTrack) return readAudioPlaybackState(ready, tracks);
        return new PlaybackState(ready, player.isLiveSubtitleTranslationRunning(), false, player.getSubtitleTranslationProgress() != null,
                player.isTranslatedTrackSelected(), null, 0, tracks, player.getSubtitleSelectionRevision());
    }

    private PlaybackState readAudioPlaybackState(boolean ready, Tracks tracks) {
        boolean translating = player.isAudioSubtitleTranslationEnabled();
        AudioTranslationService service = player.getPreferredAudioTranslationService();
        int help = service == null && !translating ? audioTranslationHelp() : 0;
        return new PlaybackState(ready, false, translating, false, false, service, help, tracks, 0);
    }

    @StringRes
    private int audioTranslationHelp() {
        if (player.isOpenAiPrefetchMissingSilero()) return R.string.audio_translation_install_silero;
        if (!player.canPrefetchAudioTranslation()) {
            int error = player.getAudioSubtitleTranslationError();
            if (error != 0) return error;
        }
        return R.string.audio_translation_enable_service;
    }

    private void updateTranslationStatus() {
        boolean root = history.isEmpty();
        bindTranslationStatus(binding, stop, root ? translationStatus() : "", root && playbackState.active(), audioTrack);
    }

    static void bindTranslationStatus(DialogSubtitleTranslationBinding binding, View stop, String status, boolean active, boolean audioTrack) {
        boolean restoreFocus = !active && stop.hasFocus();
        if (!TextUtils.equals(binding.description.getText(), status)) binding.description.setText(status);
        binding.description.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        updateStopAction(binding, active, audioTrack);
        View first = binding.options.getChildAt(0);
        if (first != null) {
            first.setNextFocusUpId(active ? R.id.stop : View.NO_ID);
            if (restoreFocus) first.requestFocus();
        }
    }

    private static void updateStopAction(DialogSubtitleTranslationBinding binding, boolean active, boolean audioTrack) {
        int visibility = active ? View.VISIBLE : View.GONE;
        if (binding.statusAction.getVisibility() == visibility) return;
        binding.statusAction.setVisibility(visibility);
        View options = binding.options;
        boolean spaceActions = active && !(audioTrack && Util.isLeanback());
        int spacing = spaceActions ? PlaybackDialog.getActionSpacing(options) : options.getResources().getDimensionPixelSize(R.dimen.playback_dialog_spacing);
        options.setPaddingRelative(options.getPaddingStart(), spacing, options.getPaddingEnd(), options.getPaddingBottom());
    }

    private String translationStatus() {
        if (audioTrack) return audioTranslationStatus();
        Service service = player.getActiveSubtitleTranslationService();
        SubtitleTranslation.Progress progress = player.getSubtitleTranslationProgress();
        if (progress != null) return progressText(progress, service);
        if (service != null) return activeTranslationStatus(service.label);
        if (playbackState.translatedTrackSelected()) return activity.getString(R.string.translation_showing_translated_track);
        return pageHelp();
    }

    private String audioTranslationStatus() {
        AudioTranslationService service = player.getActiveAudioTranslationService();
        return service == null ? pageHelp() : activeTranslationStatus(service.label);
    }

    private String activeTranslationStatus(@StringRes int serviceLabel) {
        return activity.getString(R.string.translation_active_source, activity.getString(serviceLabel));
    }

    private String pageHelp() {
        int help = step.page().help();
        return help == 0 ? "" : activity.getString(help);
    }

    private String progressText(SubtitleTranslation.Progress progress, @Nullable Service service) {
        if (progress.total() < 0) return activity.getString(R.string.content_translation_ocr_progress, progress.completed());
        if (progress.total() == 0) return activity.getString(R.string.content_translation_reading);
        if (service != null) return activity.getString(R.string.translation_active_progress, activity.getString(service.label), progress.completed(), progress.total());
        return activity.getString(R.string.content_translation_progress, progress.completed(), progress.total());
    }

    private void addOption(Choice choice, int position) {
        View option = PlaybackDialog.addActionRow(binding.options, choice.label(), view -> selectOption(choice, position));
        if (choice.id() != View.NO_ID) option.setId(choice.id());
        if (choice.selected()) PlaybackDialog.markActionSelected(option);
    }

    private void selectOption(Choice choice, int position) {
        if (!isCurrentPlayback()) return;
        step = new Step(step.page(), position);
        choice.action().run();
    }

    private record Choice(String label, Runnable action, @IdRes int id, boolean selected) {

        private Choice(String label, Runnable action) {
            this(label, action, View.NO_ID, false);
        }

        private Choice(@IdRes int id, String label, Runnable action) {
            this(label, action, id, false);
        }
    }

    private record Page(@StringRes int title, List<Choice> choices, @StringRes int help) {

        private Page(@StringRes int title, List<Choice> choices) {
            this(title, choices, 0);
        }

        int positionOf(@IdRes int actionId) {
            if (actionId == View.NO_ID) return DEFAULT_FOCUS;
            for (int i = 0; i < choices.size(); i++) if (choices.get(i).id() == actionId) return i;
            return DEFAULT_FOCUS;
        }
    }

    private record Step(Page page, int position) {

        @IdRes int actionId() {
            return position == DEFAULT_FOCUS ? View.NO_ID : page.choices().get(position).id();
        }
    }

    private record PlaybackState(boolean ready, boolean liveSubtitles, boolean translatingAudio, boolean translatingFile, boolean translatedTrackSelected, @Nullable AudioTranslationService audioService, @StringRes int audioHelp, Tracks tracks, long selectionRevision) {

        private boolean active() {
            return liveSubtitles || translatingAudio || translatingFile || translatedTrackSelected;
        }

        private boolean hasSameTracks(PlaybackState other) {
            return selectionRevision == other.selectionRevision && tracks.equals(other.tracks);
        }
    }

    public static final class BottomSheet extends BaseBottomSheetDialog {

        private TrackTranslationDialog picker;

        public BottomSheet() {
        }

        private BottomSheet(TrackTranslationDialog picker) {
            this.picker = picker;
        }

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return DialogSubtitleTranslationBinding.inflate(inflater, container, false);
        }

        @Override
        protected int getMaxHeight() {
            return ResUtil.getScreenHeight() / 2;
        }

        @Override
        protected boolean fillsMaxHeight() {
            return false;
        }

        @Override
        protected void initView() {
            if (picker != null) picker.bind(this);
        }

        @Override
        public void onStart() {
            super.onStart();
            if (picker == null) dismiss();
        }
    }

    public static final class SideSheet extends BaseSideSheetDialog {

        private TrackTranslationDialog picker;

        public SideSheet() {
        }

        private SideSheet(TrackTranslationDialog picker) {
            this.picker = picker;
        }

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return DialogSubtitleTranslationBinding.inflate(inflater, container, false);
        }

        @Override
        protected int getWidth() {
            return PlaybackDialog.getSideSheetWidth();
        }

        @Override
        protected void initView() {
            if (picker != null) picker.bind(this);
        }

        @Override
        public void onStart() {
            super.onStart();
            if (picker == null) dismiss();
        }
    }
}
