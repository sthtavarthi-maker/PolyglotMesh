package com.polyglotmesh.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Best-effort termination of a child process and everything it spawned.
 *
 * <p>Java's {@link Process#destroyForcibly()} kills only the direct child. A guest
 * program that starts its own processes (shell commands, background workers) can
 * leave those running after a timeout. This utility snapshots
 * {@link Process#descendants()} before killing the parent, then terminates the
 * whole snapshot and sweeps again for anything that is still alive.</p>
 *
 * <p>This is still not a security boundary: a descendant that detaches or is
 * re-parented between the snapshot and the kill can escape, and a process can
 * always spawn children faster than they are reaped. It is a reliability
 * improvement for timeout cleanup, not a sandbox. The authoritative fix is a
 * Windows Job Object or a Linux cgroup/PID namespace.</p>
 */
public final class ProcessTree {

    private static final long GRACE_MILLIS = 150;
    private static final long SWEEP_WAIT_MILLIS = 2_000;

    private ProcessTree() {
    }

    /** Requests a normal shutdown of the process tree. */
    public static void destroy(Process process) {
        terminate(process, false);
    }

    /** Forces the process tree down; used when a timeout has already expired. */
    public static void destroyForcibly(Process process) {
        terminate(process, true);
    }

    private static void terminate(Process process, boolean force) {
        if (process == null) {
            return;
        }

        // Snapshot before touching the parent: once it dies, its descendants are
        // re-parented and are no longer reachable through process.descendants().
        List<ProcessHandle> descendants = new ArrayList<>();
        try {
            process.descendants().forEach(descendants::add);
        } catch (RuntimeException ignored) {
            // The tree can change while it is being walked; the parent is still killed.
        }

        kill(process.toHandle(), force);
        for (ProcessHandle descendant : descendants) {
            kill(descendant, force);
        }

        try {
            process.waitFor(GRACE_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }

        // Anything that ignored the first request is forced down.
        for (ProcessHandle descendant : descendants) {
            if (isAlive(descendant)) {
                kill(descendant, true);
            }
        }
        if (process.isAlive()) {
            process.destroyForcibly();
            try {
                process.waitFor(SWEEP_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void kill(ProcessHandle handle, boolean force) {
        try {
            if (!handle.isAlive()) {
                return;
            }
            if (force) {
                handle.destroyForcibly();
            } else {
                handle.destroy();
            }
        } catch (RuntimeException ignored) {
            // Already gone or not permitted; the caller cannot do more.
        }
    }

    private static boolean isAlive(ProcessHandle handle) {
        try {
            return handle.isAlive();
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
