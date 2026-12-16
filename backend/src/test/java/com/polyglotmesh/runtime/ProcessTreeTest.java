package com.polyglotmesh.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Verifies that terminating a process also takes down its descendants, which a
 * plain {@code process.destroyForcibly()} would leave running.
 */
class ProcessTreeTest {

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void killsChildAndItsSpawnedDescendants() throws Exception {
        Process parent = new ProcessBuilder(
                "cmd.exe", "/c", "ping -n 30 127.0.0.1 > NUL")
                .redirectErrorStream(true)
                .start();

        List<ProcessHandle> descendants = new ArrayList<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (descendants.isEmpty() && System.nanoTime() < deadline && parent.isAlive()) {
            parent.descendants().forEach(descendants::add);
            if (descendants.isEmpty()) {
                Thread.sleep(50);
            }
        }
        assertThat(parent.isAlive()).isTrue();
        assertThat(descendants).as("cmd.exe should have spawned ping").isNotEmpty();

        ProcessTree.destroyForcibly(parent);

        assertThat(awaitExit(parent.toHandle())).isTrue();
        for (ProcessHandle descendant : descendants) {
            assertThat(awaitDescendantExit(descendant))
                    .as("descendant pid %d should be terminated", descendant.pid())
                    .isTrue();
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void toleratesAnAlreadyExitedProcess() throws Exception {
        Process quick = new ProcessBuilder("cmd.exe", "/c", "exit 0").start();
        assertThat(quick.waitFor(5, TimeUnit.SECONDS)).isTrue();

        // Must not throw even though the process is gone.
        ProcessTree.destroyForcibly(quick);
        ProcessTree.destroy(quick);
    }

    private static boolean awaitExit(ProcessHandle handle) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (handle.isAlive() && System.nanoTime() < deadline) {
            Thread.sleep(25);
        }
        return !handle.isAlive();
    }

    private static boolean awaitDescendantExit(ProcessHandle handle) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (handle.isAlive() && System.nanoTime() < deadline) {
            try {
                handle.destroyForcibly();
            } catch (RuntimeException ignored) {
                // Already reaped.
            }
            Thread.sleep(25);
        }
        return !handle.isAlive();
    }
}
