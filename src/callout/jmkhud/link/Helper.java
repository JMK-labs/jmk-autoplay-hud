package jmkhud.link;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */





public final class Helper {

    public interface Late { void late(String what, long ms); }

    private final ExecutorService ex;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Clock clock;
    private final Late late;

    public Helper(Clock clock, Late late) {
        this.clock = clock;
        this.late = late;
        this.ex = Executors.newSingleThreadExecutor(new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, Lex.get(Lex.THREAD));
                t.setDaemon(true);
                return t;
            }
        });
    }


    public <T> T call(final String what, final Callable<T> c, long budgetMs) {
        if (!busy.compareAndSet(false, true)) return null;
        final long t0 = clock.el();
        final AtomicBoolean gaveUp = new AtomicBoolean(false);
        final AtomicBoolean reported = new AtomicBoolean(false);
        Future<T> f;
        try {
            f = ex.submit(new Callable<T>() {
                public T call() throws Exception {
                    try {
                        return c.call();
                    } finally {
                        busy.set(false);
                        if (gaveUp.get() && late != null && reported.compareAndSet(false, true)) late.late(what, clock.el() - t0);
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            busy.set(false);
            return null;
        }
        try {
            return f.get(Math.max(1, budgetMs), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            gaveUp.set(true);
            if (f.isDone() && late != null && reported.compareAndSet(false, true)) late.late(what, clock.el() - t0);
            return null;
        } catch (InterruptedException e) {
            gaveUp.set(true);
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            return null;
        }
    }

    public boolean isBusy() { return busy.get(); }

    public void shutdown() { ex.shutdownNow(); }
}
