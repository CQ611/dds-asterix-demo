package de.lynxdigital.tracks.config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Co-ordinates an orderly shutdown between a JVM shutdown hook and the main thread.
 *
 * <p>Why this exists: the JVM halts as soon as the last shutdown hook <em>returns</em>. A hook
 * that merely sets a flag therefore does <b>not</b> give {@code main} time to unwind, so a
 * try-with-resources that deletes the DDS participant may never run on Ctrl-C. Conversely, a
 * hook that closes the participant <em>itself</em> races the main thread and can delete it
 * twice, which crashes inside the RTI native library.
 *
 * <p>So the hook does both halves of the handshake: it signals {@link #running()} false, wakes
 * anyone sleeping, and then <b>waits</b> (bounded) for the main thread to report
 * {@link #cleanupComplete()}. The participant is closed exactly once, by the main thread, and
 * the JVM does not halt until that has happened (or the grace period expires).
 */
public final class Shutdown {

    /** How long the hook waits for main to finish closing DDS entities before giving up. */
    private static final long CLEANUP_GRACE_SEC = 5;

    private final AtomicBoolean running = new AtomicBoolean(true);
    private final CountDownLatch cleanupDone = new CountDownLatch(1);
    private final Object monitor = new Object();

    private Shutdown() {
    }

    /** Register the hook. Call once, before acquiring the resources main must release. */
    public static Shutdown install() {
        Shutdown shutdown = new Shutdown();
        Runtime.getRuntime().addShutdownHook(new Thread(shutdown::onSignal, "shutdown"));
        return shutdown;
    }

    private void onSignal() {
        running.set(false);
        synchronized (monitor) {
            monitor.notifyAll();       // wake await()/sleep() immediately
        }
        try {
            if (!cleanupDone.await(CLEANUP_GRACE_SEC, TimeUnit.SECONDS)) {
                System.err.println("[shutdown] cleanup did not finish within "
                        + CLEANUP_GRACE_SEC + "s; exiting anyway");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** False once a shutdown signal has been received. */
    public boolean running() {
        return running.get();
    }

    /** Main thread: call in a finally block once all resources are released. */
    public void cleanupComplete() {
        cleanupDone.countDown();
    }

    /** Block until shutdown is signalled. For services whose main thread just waits. */
    public void await() throws InterruptedException {
        synchronized (monitor) {
            while (running.get()) {
                monitor.wait();
            }
        }
    }

    /** Sleep, returning early if shutdown is signalled. */
    public void sleep(long millis) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        synchronized (monitor) {
            long remaining;
            while (running.get() && (remaining = deadlineNanos - System.nanoTime()) > 0) {
                monitor.wait(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            }
        }
    }
}
