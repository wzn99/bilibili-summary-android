package io.github.bilisummary.core;

import okhttp3.Call;

import java.io.InterruptedIOException;
import java.util.*;

public final class TaskToken {
    private volatile boolean canceled;
    private final Set<Call> calls = new HashSet<>();

    public synchronized void attach(Call call) throws InterruptedIOException {
        check();
        calls.add(call);
    }

    public synchronized void detach(Call call) {
        calls.remove(call);
    }

    public synchronized void cancel() {
        canceled = true;
        for (Call call : calls) call.cancel();
        calls.clear();
    }

    public boolean isCanceled() {
        return canceled;
    }

    public void check() throws InterruptedIOException {
        if (canceled || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("任务已取消");
    }

    public void sleep(int seconds) throws Exception {
        for (int i = 0; i < seconds * 10; i++) {
            check();
            Thread.sleep(100);
        }
    }
}
