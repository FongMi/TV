package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class FallbackSubtitleTranslation implements SubtitleTranslationProvider {

    private final List<SubtitleTranslationProvider> providers;
    private final AtomicInteger activeIndex = new AtomicInteger();
    private volatile boolean usedFallback;

    FallbackSubtitleTranslation(List<SubtitleTranslationProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    @Nullable
    @Override
    public Service service() {
        return providers.get(activeIndex.get()).service();
    }

    @Override
    public int batchSize() {
        return providers.get(activeIndex.get()).batchSize();
    }

    @Override
    public String translate(String text, String language, TranslationCancellation cancellation) throws IOException {
        return translateSegments(List.of(text), language, List.of(), cancellation).get(0);
    }

    @Override
    public List<String> translateSegments(List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        IOException failure = null;
        int start = activeIndex.get();
        for (int attempt = 0; attempt < providers.size(); attempt++) {
            cancellation.check();
            int index = (start + attempt) % providers.size();
            try {
                List<String> result = translateWith(index, texts, language, context, cancellation);
                cancellation.check();
                if (index != 0) usedFallback = true;
                if (index != start) activeIndex.compareAndSet(start, index);
                return result;
            } catch (IOException e) {
                cancellation.check();
                failure = e;
            }
        }
        if (failure == null) throw new IOException("No subtitle translation service");
        throw failure;
    }

    private List<String> translateWith(int index, List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        List<String> result = providers.get(index).translateSegments(texts, language, context, cancellation);
        if (result.size() != texts.size() || result.stream().anyMatch(text -> text == null || text.isBlank())) throw new IOException("Invalid translation response");
        return result;
    }

    boolean usedFallback() {
        return usedFallback;
    }
}
