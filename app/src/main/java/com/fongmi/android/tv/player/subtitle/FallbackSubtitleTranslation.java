package com.fongmi.android.tv.player.subtitle;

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

    @Override
    public String translate(String text, String language, TranslationCancellation cancellation) throws IOException {
        IOException failure = null;
        int start = activeIndex.get();
        for (int attempt = 0; attempt < providers.size(); attempt++) {
            cancellation.check();
            int index = (start + attempt) % providers.size();
            try {
                String result = translateWith(index, text, language, cancellation);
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

    private String translateWith(int index, String text, String language, TranslationCancellation cancellation) throws IOException {
        String result = providers.get(index).translate(text, language, cancellation);
        if (result == null || result.isBlank()) throw new IOException("Empty translation response");
        return result;
    }

    boolean usedFallback() {
        return usedFallback;
    }
}
