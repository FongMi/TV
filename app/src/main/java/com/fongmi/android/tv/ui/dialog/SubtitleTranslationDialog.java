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
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogSubtitleTranslationBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.PlayerManager.SubtitleTranslationScope;
import com.fongmi.android.tv.player.PlayerManager.SubtitleTranslationTarget;
import com.fongmi.android.tv.player.PlayerManager.SubtitleTranslationTrack;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.audio.AudioTranslationService.Route;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslation;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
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

public final class SubtitleTranslationDialog {

    private static final String TAG = "SubtitleTranslationDialog";
    private static final int DEFAULT_FOCUS = -1;
    private static final long STATUS_UPDATE_MS = 350;
    private static final List<String> DOUBAO_MANDARIN_VARIANTS = List.of("lany", "shaanxi", "jilu", "jlua", "sc");

    private final PlaybackActivity activity;
    private final PlayerManager player;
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
    @Nullable private SubtitleTranslationScope scope;
    private PlaybackState playbackState;

    private SubtitleTranslationDialog(PlaybackActivity activity, PlayerManager player) {
        this.activity = activity;
        this.player = player;
        this.playbackAttempt = player.getPlaybackAttempt();
        this.playbackId = player.getPlaybackId();
    }

    static boolean canShow(PlayerManager player) {
        if (player.isReleased()) return false;
        if (player.hasActiveSubtitleTranslation() || player.getPreferredAudioTranslationService() != null) return true;
        SubtitleTranslationScope scope = player.getSubtitleTranslationScope();
        return scope != null && (!scope.translated().isEmpty() || hasSubtitleService());
    }

    static boolean show(PlaybackActivity activity, PlayerManager player) {
        if (player.isReleased()) return false;
        SubtitleTranslationDialog picker = new SubtitleTranslationDialog(activity, player);
        picker.playbackState = picker.readPlaybackState();
        Page page = picker.quickPage(picker.playbackState);
        if (!page.choices().isEmpty() || player.hasActiveSubtitleTranslation()) picker.open(page);
        return picker.sheet != null;
    }

    private static boolean hasSubtitleService() {
        return SubtitleTranslationSetting.getPreferredConfig() != null;
    }

    private Page quickPage(PlaybackState state) {
        scope = player.getSubtitleTranslationScope();
        boolean translateSubtitles = hasSubtitleService();
        SubtitleTranslationTarget target = scope == null ? null : scope.getTarget();
        boolean canStart = canStartSubtitles(state, target, translateSubtitles);
        List<Choice> choices = new ArrayList<>();
        if (canStart) choices.add(new Choice(R.id.translationCurrentSubtitles, activity.getString(R.string.translation_current_subtitles), this::startQuickSubtitles));
        addAudioAction(choices, state);
        if (!state.audio() && (state.live() || canStart)) addSubtitleTargetLanguage(choices);
        if (state.audio() || state.audioService() != null) addAudioTargetLanguage(choices);
        if (scope != null) addTrackOptions(choices, trackOptions(scope, target, translateSubtitles));
        addAudioSourceLanguage(choices, state.audioService());
        return new Page(R.string.content_translate, choices);
    }

    private boolean canStartSubtitles(PlaybackState state, @Nullable SubtitleTranslationTarget target, boolean translateSubtitles) {
        if (scope == null || state.live() || state.translatingTrack() || state.translated()) return false;
        if (translateSubtitles && (target != null || !scope.sources().isEmpty())) return true;
        return target != null && player.canReuseSubtitle(scope, target, subtitleTargetLanguage());
    }

    private void addAudioAction(List<Choice> choices, PlaybackState state) {
        if (state.audioService() == null || state.audio()) return;
        choices.add(new Choice(R.id.translationCurrentAudio, activity.getString(R.string.translation_current_audio), this::startCurrentAudio));
    }

    private void addSubtitleTargetLanguage(List<Choice> choices) {
        String label = activity.getString(R.string.translation_target_language, languageName(subtitleTargetLanguage()));
        choices.add(new Choice(R.id.translationLanguage, label, this::onSubtitleTargetLanguage));
    }

    private void addAudioTargetLanguage(List<Choice> choices) {
        String label = activity.getString(R.string.audio_translation_target_language, languageName(audioTargetLanguage()));
        choices.add(new Choice(R.id.translationAudioTargetLanguage, label, this::onAudioTargetLanguage));
    }

    private Page trackOptions(SubtitleTranslationScope scope, @Nullable SubtitleTranslationTarget target, boolean translateSubtitles) {
        List<Choice> tracks = new ArrayList<>();
        if (translateSubtitles) addSubtitleSources(tracks, scope, target == null ? null : target.track());
        if (!scope.translated().isEmpty()) tracks.add(new Choice(activity.getString(R.string.content_translation_export), this::chooseExport));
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
        scope = current;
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
        if (track != null && track.live()) {
            if (player.startLiveSubtitleTranslation(current, track, language)) sheet.dismiss();
        } else if (track != null && track.isBitmap()) {
            String label = bitmapLabel(track);
            chooseOcrModel(model -> startQuickWholeTranslation(current, target, model, language, label));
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
        if (!isCurrentPlayback() || player.isAudioSubtitleTranslationEnabled()) return;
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
            Notify.show(R.string.audio_translation_failed);
            return;
        }
        AudioTranslationSetting.putTargetLanguage(language);
        goBack();
    }

    private void addSubtitleSources(List<Choice> choices, SubtitleTranslationScope scope, @Nullable SubtitleTranslationTrack quickTrack) {
        for (MediaItem.SubtitleConfiguration source : scope.sources()) {
            String label = sourceName(source, choices.size());
            String action = activity.getString(R.string.content_translation_external, label);
            choices.add(new Choice(action, () -> chooseLanguages(label, (language, title) -> player.startSubtitleTranslation(scope, source, language, title))));
        }
        for (SubtitleTranslationTrack track : scope.tracks()) addTrackChoices(choices, track, track != quickTrack);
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
        for (String language : service.sourceLanguages()) {
            String name = doubaoLanguageName(language);
            if (language.equals(trackLanguage)) name = activity.getString(R.string.audio_translation_track_language, name);
            choices.add(new Choice(name, () -> startAudioTranslation(service, language, track)));
        }
        open(new Page(R.string.audio_translation_language, choices));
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
        else Notify.show(R.string.audio_translation_failed);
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

    private void addTrackChoices(List<Choice> choices, SubtitleTranslationTrack track, boolean showLive) {
        if (track.isBitmap()) {
            String label = bitmapLabel(track);
            choices.add(new Choice(label, () -> chooseOcrModel(model -> chooseEmbeddedLanguage(track, model, label + " · " + modelName(model)))));
        } else if (track.embedded() != null) {
            String label = embeddedLabel(track);
            choices.add(new Choice(label, () -> chooseEmbeddedLanguage(track, null, label)));
        }
        if (showLive && track.live()) {
            String label = activity.getString(track.secondary() ? R.string.content_translation_secondary_live : R.string.content_translation_live);
            choices.add(new Choice(label, () -> chooseLiveLanguage(track)));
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

    private void chooseEmbeddedLanguage(SubtitleTranslationTrack track, @Nullable OcrRuntime.Model model, String source) {
        chooseLanguages(source, (language, title) -> player.startEmbeddedSubtitleTranslation(scope, track, model, language, title));
    }

    private void chooseLiveLanguage(SubtitleTranslationTrack track) {
        chooseSubtitleLanguage(SubtitleTranslationSetting.getTargetLanguage(), code -> startLiveTranslation(track, code));
    }

    private void startLiveTranslation(SubtitleTranslationTrack track, String language) {
        if (!player.startLiveSubtitleTranslation(scope, track, language)) return;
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

    private void chooseExport() {
        List<MediaItem.SubtitleConfiguration> translated = scope.translated();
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
        stop = PlaybackDialog.addActionRow(binding.statusAction, activity.getText(R.string.translation_stop), view -> finish(player::stopPlaybackTranslation));
        stop.setId(R.id.stop);
        if (fragment.requireDialog() instanceof ComponentDialog dialog) dialog.getOnBackPressedDispatcher().addCallback(fragment.getViewLifecycleOwner(), backCallback);
        render(step);
        binding.getRoot().postDelayed(updateStatus, STATUS_UPDATE_MS);
        activity.getPlaybackPlayerState().observe(fragment.getViewLifecycleOwner(), current -> {
            if (current != player) fragment.dismiss();
        });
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
        Page page = quickPage(state);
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
        binding.scroll.scrollTo(0, 0);
        updateTranslationStatus();
        if (Util.isLeanback()) focusOption(next.position());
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
        AudioTranslationService service = player.getPreferredAudioTranslationService();
        return new PlaybackState(player.getPlaybackState() == Player.STATE_READY, player.isLiveSubtitleTranslationRunning(),
                player.isAudioSubtitleTranslationEnabled(), player.getSubtitleTranslationProgress() != null, player.isTranslatedTrackSelected(),
                service, player.getCurrentTracks(), player.getSubtitleSelectionRevision());
    }

    private void updateTranslationStatus() {
        bindTranslationStatus(binding, stop, history.isEmpty() ? translationStatus() : "");
    }

    static void bindTranslationStatus(DialogSubtitleTranslationBinding binding, View stop, String status) {
        boolean active = !status.isEmpty();
        boolean restoreFocus = !active && stop.hasFocus();
        int visibility = active ? View.VISIBLE : View.GONE;
        if (!TextUtils.equals(binding.description.getText(), status)) binding.description.setText(status);
        binding.description.setVisibility(visibility);
        if (binding.statusAction.getVisibility() != visibility) {
            binding.statusAction.setVisibility(visibility);
            View options = binding.options;
            int spacing = active ? PlaybackDialog.getActionSpacing(options) : options.getResources().getDimensionPixelSize(R.dimen.playback_dialog_spacing);
            options.setPaddingRelative(options.getPaddingStart(), spacing, options.getPaddingEnd(), options.getPaddingBottom());
        }
        View first = binding.options.getChildAt(0);
        if (first != null) {
            first.setNextFocusUpId(active ? R.id.stop : View.NO_ID);
            if (restoreFocus) first.requestFocus();
        }
    }

    private String translationStatus() {
        SubtitleTranslation.Progress progress = player.getSubtitleTranslationProgress();
        if (progress != null) return progressText(progress);
        if (player.isLiveSubtitleTranslationRunning()) return activity.getString(R.string.translation_active_source, languageName(player.getLiveSubtitleTranslationLanguage()));
        if (player.isAudioSubtitleTranslationEnabled()) return activity.getString(R.string.audio_translation_active);
        return player.isTranslatedTrackSelected() ? activity.getString(R.string.translation_showing_translated_track) : "";
    }

    private String progressText(SubtitleTranslation.Progress progress) {
        if (progress.total() < 0) return activity.getString(R.string.content_translation_ocr_progress, progress.completed());
        if (progress.total() == 0) return activity.getString(R.string.content_translation_reading);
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

    private record Page(@StringRes int title, List<Choice> choices) {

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

    private record PlaybackState(boolean ready, boolean live, boolean audio, boolean translatingTrack, boolean translated, @Nullable AudioTranslationService audioService, Tracks tracks, long selectionRevision) {

        private boolean hasSameTracks(PlaybackState other) {
            return selectionRevision == other.selectionRevision && tracks.equals(other.tracks);
        }
    }

    public static final class BottomSheet extends BaseBottomSheetDialog {

        private SubtitleTranslationDialog picker;

        public BottomSheet() {
        }

        private BottomSheet(SubtitleTranslationDialog picker) {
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

        private SubtitleTranslationDialog picker;

        public SideSheet() {
        }

        private SideSheet(SubtitleTranslationDialog picker) {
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
