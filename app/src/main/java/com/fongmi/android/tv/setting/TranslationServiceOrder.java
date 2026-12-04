package com.fongmi.android.tv.setting;

import android.content.res.Resources;

import com.fongmi.android.tv.App;

import java.text.Collator;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

final class TranslationServiceOrder {

    private TranslationServiceOrder() {
    }

    static List<String> parsePreference(String priority) {
        return priority.isEmpty() ? List.of() : List.of(priority.split(","));
    }

    static <S> List<S> resolve(List<String> priority, S[] services, Function<String, S> find, ToIntFunction<S> label) {
        LinkedHashSet<S> order = new LinkedHashSet<>();
        for (String name : priority) {
            S service = find.apply(name);
            if (service != null) order.add(service);
        }
        if (order.size() < services.length) order.addAll(byName(services, label));
        return List.copyOf(order);
    }

    static <S> List<S> configured(List<String> priority, Function<String, S> find) {
        return priority.stream().map(find).filter(Objects::nonNull).distinct().toList();
    }

    private static <S> List<S> byName(S[] services, ToIntFunction<S> label) {
        Resources resources = App.get().getResources();
        Collator collator = Collator.getInstance(resources.getConfiguration().getLocales().get(0));
        return Arrays.stream(services).sorted(Comparator.comparing(service -> resources.getString(label.applyAsInt(service)), collator)).toList();
    }

    static <O, S> List<S> byProbeTime(List<O> options, Function<O, S> service, Predicate<O> ready, Map<S, Long> timings) {
        List<S> ranked = options.stream().filter(ready).map(service)
                .filter(candidate -> timings.getOrDefault(candidate, 0L) > 0)
                .sorted(Comparator.comparingLong(timings::get)).toList();
        if (ranked.isEmpty()) return List.of();
        LinkedHashSet<S> order = new LinkedHashSet<>(ranked);
        for (O option : options) order.add(service.apply(option));
        return List.copyOf(order);
    }
}
