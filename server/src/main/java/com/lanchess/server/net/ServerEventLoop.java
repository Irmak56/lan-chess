package com.lanchess.server.net;

import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The one thread that owns all lobby/game state. Everything that reads or changes that state
 * is submitted here, so services need no locking and races (e.g. a host accepting an invitation
 * that is being withdrawn) are resolved by ordering.
 */
public final class ServerEventLoop {
    private static final Logger LOG = Logger.getLogger(ServerEventLoop.class.getName());

    private final ScheduledExecutorService exec;
    private volatile Thread thread;

    public ServerEventLoop() {
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "event-loop");
            t.setDaemon(true);
            thread = t;
            return t;
        });
    }

    /** Tasks submitted after shutdown are dropped. */
    public void submit(Runnable task) {
        try {
            exec.execute(guard(task));
        } catch (RejectedExecutionException e) {
            LOG.fine("Event loop stopped; task dropped");
        }
    }

    public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
        return exec.schedule(guard(task), delay, unit);
    }

    public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long initial, long period, TimeUnit unit) {
        return exec.scheduleAtFixedRate(guard(task), initial, period, unit);
    }

    public boolean inLoop() {
        return Thread.currentThread() == thread;
    }

    /** Runs the tasks already queued, then stops (waits at most two seconds). */
    public void shutdown() {
        exec.shutdown();
        try {
            if (!exec.awaitTermination(2, TimeUnit.SECONDS)) exec.shutdownNow();
        } catch (InterruptedException e) {
            exec.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /** An exception must not kill the loop thread or cancel a periodic task. */
    private static Runnable guard(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (Throwable t) {
                LOG.log(Level.SEVERE, "Event loop task failed", t);
            }
        };
    }
}
