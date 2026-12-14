package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.player.TranslationFailureStreak;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

final class FallbackSubtitleTranslation implements SubtitleTranslationProvider {

    private static final long MIN_LIVE_ATTEMPT_MS = 300;
    private static final long FALLBACK_RESERVE_MS = 700;
    private final List<Provider> providers;
    private volatile int activeIndex;
    private volatile boolean usedFallback;

    FallbackSubtitleTranslation(List<SubtitleTranslationProvider> providers) {
        this.providers = providers.stream().map(Provider::new).toList();
    }

    @Nullable
    @Override
    public Service service() {
        return providers.get(activeIndex).translator.service();
    }

    @Override
    public int batchSize() {
        return providers.get(activeIndex).translator.batchSize();
    }

    @Override
    public boolean supportsDialogueContext() {
        return providers.stream().anyMatch(provider -> provider.translator.supportsDialogueContext());
    }

    @Override
    public String translate(String text, String language, TranslationCancellation cancellation) throws IOException {
        return translateSegments(List.of(text), language, List.of(), cancellation).get(0);
    }

    @Override
    public synchronized List<String> translateSegments(List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        IOException failure = null;
        int index = activeIndex;
        for (int tried = 0; tried < providers.size(); tried++, index = nextIndex(index)) {
            Provider provider = providers.get(index);
            cancellation.check();
            if (provider.unavailable != null) {
                if (failure == null) failure = provider.unavailable;
                continue;
            }
            if (!canWaitFor(provider, cancellation)) {
                if (failure == null) failure = new RateLimitedException(provider.retryDelayMs(), false);
                continue;
            }
            while (true) {
                cancellation.awaitRetry(provider.retryDelayMs());
                reserveFallbackTime(index, providers.size() - tried - 1, cancellation);
                try {
                    List<String> result = translateWith(provider.translator, texts, language, context, cancellation);
                    cancellation.check();
                    onTranslated(index, provider, cancellation);
                    return result;
                } catch (IOException e) {
                    recordProviderError(index, provider, e);
                    boolean leave = !cancellation.wasAborted() && shouldLeaveProvider(index, provider, e, cancellation);
                    cancellation.check();
                    failure = e;
                    if (leave) break;
                    if (cancellation.isLive()) throw e;
                }
            }
        }
        if (failure == null) throw new IOException("No subtitle translation service");
        throw failure;
    }

    private void onTranslated(int index, Provider provider, TranslationCancellation cancellation) {
        provider.failures.reset();
        if (!cancellation.isLive()) activeIndex = index;
        if (index != 0) usedFallback = true;
    }

    private boolean shouldLeaveProvider(int index, Provider provider, IOException error, TranslationCancellation cancellation) {
        if (provider.unavailable != null || providers.size() == 1) return true;
        if (advanceAfterRepeatedFailure(index, provider, error)) return true;
        return cancellation.isLive() && error instanceof RateLimitedException && !canWaitFor(provider, cancellation);
    }

    private void recordProviderError(int index, Provider provider, IOException error) {
        provider.recordServiceError(error);
        if (provider.unavailable != null && index == activeIndex) advanceActiveProvider(index);
    }

    private boolean advanceAfterRepeatedFailure(int index, Provider provider, IOException error) {
        if (!provider.recordFailure(error)) return false;
        if (index == activeIndex) advanceActiveProvider(index);
        return true;
    }

    private int nextIndex(int index) {
        return (index + 1) % providers.size();
    }

    private void advanceActiveProvider(int previous) {
        for (int index = nextIndex(previous); index != previous; index = nextIndex(index)) {
            if (providers.get(index).unavailable != null) continue;
            activeIndex = index;
            return;
        }
    }

    private boolean canWaitFor(Provider provider, TranslationCancellation cancellation) {
        long delay = provider.retryDelayMs();
        return !cancellation.isLive() || delay == 0 || delay <= cancellation.remainingMillis() - MIN_LIVE_ATTEMPT_MS;
    }

    private void reserveFallbackTime(int index, int remainingProviders, TranslationCancellation cancellation) {
        if (!cancellation.isLive()) return;
        boolean canReserve = providers.get(index).failures.willReachLimit()
                && cancellation.remainingMillis() >= FALLBACK_RESERVE_MS + MIN_LIVE_ATTEMPT_MS
                && hasReadyFallback(index, remainingProviders);
        cancellation.reserveTimeForFallback(canReserve ? FALLBACK_RESERVE_MS : 0);
    }

    private boolean hasReadyFallback(int current, int remainingProviders) {
        for (int index = nextIndex(current); remainingProviders > 0; remainingProviders--, index = nextIndex(index)) {
            Provider provider = providers.get(index);
            if (provider.unavailable == null && provider.retryDelayMs() == 0) return true;
        }
        return false;
    }

    private List<String> translateWith(SubtitleTranslationProvider provider, List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        List<String> result = provider.translateSegments(texts, language, context, cancellation);
        if (result.size() != texts.size() || result.stream().anyMatch(text -> text == null || text.isBlank())) throw new IOException("Invalid translation response");
        return result;
    }

    boolean usedFallback() {
        return usedFallback;
    }

    boolean hasUsableProvider() {
        return providers.stream().anyMatch(provider -> provider.unavailable == null);
    }

    private static final class Provider {

        private final SubtitleTranslationProvider translator;
        private final TranslationFailureStreak failures = new TranslationFailureStreak();
        @Nullable private volatile IOException unavailable;
        private long retryAtNanos;

        private Provider(SubtitleTranslationProvider translator) {
            this.translator = translator;
        }

        private boolean recordFailure(IOException error) {
            return (!(error instanceof RateLimitedException limited) || limited.requestAttempted) && failures.recordFailure();
        }

        private void recordServiceError(IOException error) {
            if (SubtitleTranslationServices.isPermanentFailure(error)) {
                unavailable = error;
            } else if (error instanceof RateLimitedException limited && limited.retryDelayMs > 0) {
                retryAtNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(limited.retryDelayMs);
            }
        }

        private long retryDelayMs() {
            if (retryAtNanos == 0) return 0;
            long remainingNanos = retryAtNanos - System.nanoTime();
            return remainingNanos <= 0 ? 0 : 1 + TimeUnit.NANOSECONDS.toMillis(remainingNanos - 1);
        }
    }
}
