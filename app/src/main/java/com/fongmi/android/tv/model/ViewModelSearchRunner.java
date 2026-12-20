package com.fongmi.android.tv.model;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.github.catvod.utils.Task;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

final class ViewModelSearchRunner {

    private final List<Future<?>> futures;
    private final AtomicInteger epoch;
    private final Executor callbackExecutor;

    ViewModelSearchRunner(Executor callbackExecutor) {
        futures = new CopyOnWriteArrayList<>();
        epoch = new AtomicInteger(0);
        this.callbackExecutor = callbackExecutor;
    }

    void start(List<Site> sites, Function<Site, Callable<Result>> taskFactory, Consumer<Result> onResult) {
        int current = nextEpoch();
        cancelFutures();
        sites.forEach(site -> execute(taskFactory.apply(site), current, onResult));
    }

    void stop() {
        nextEpoch();
        cancelFutures();
    }

    private int nextEpoch() {
        return epoch.incrementAndGet();
    }

    private void cancelFutures() {
        futures.forEach(future -> future.cancel(true));
        futures.clear();
    }

    private void execute(Callable<Result> callable, int current, Consumer<Result> onResult) {
        ListenableFuture<Result> future = Task.submitLarge(callable, Constant.TIMEOUT_SEARCH);
        futures.add(future);
        Futures.addCallback(future, Task.callback(
                result -> {
                    if (epoch.get() == current) onResult.accept(result);
                }
        ), callbackExecutor);
    }
}
