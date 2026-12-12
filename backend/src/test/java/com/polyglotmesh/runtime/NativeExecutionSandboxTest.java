package com.polyglotmesh.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.polyglotmesh.config.ExecutionProperties;
import com.polyglotmesh.config.NativeExecutionProperties;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.ExecutionStatus;
import com.polyglotmesh.model.Language;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Limit checks that do not need a working compiler, plus real timeout,
 * truncation and cleanup checks when one is installed.
 */
class NativeExecutionSandboxTest {

    private static final String MISSING = "polyglotmesh-missing-toolchain-xyz";

    @Test
    void missingToolchainsAreReportedUnavailableAndNeverFakeAProgramResult() {
        NativeExecutionSandbox sandbox = new NativeExecutionSandbox(
                new NativeExecutionProperties(
                        MISSING,
                        MISSING,
                        MISSING,
                        MISSING,
                        MISSING,
                        Duration.ofSeconds(2),
                        1_000,
                        1_000),
                executionProperties(Duration.ofSeconds(20)));
        try {
            for (Language language : List.of(Language.C, Language.CPP, Language.RUST,
                    Language.GO, Language.R)) {
                assertThat(sandbox.isAvailable(language))
                        .as("availability of %s", language.id())
                        .isFalse();
            }

            ExecutionResult result =
                    sandbox.execute("int main(void) { return 0; }", "", Language.C);

            assertThat(result.success()).isFalse();
            assertThat(result.status()).isEqualTo(ExecutionStatus.INTERNAL_ERROR);
            assertThat(result.output()).isEmpty();
            assertThat(result.stderr()).isEmpty();
            assertThat(result.error()).contains("No C execution toolchain");
        } finally {
            sandbox.close();
        }
    }

    @Test
    void runawayProgramIsKilledAtTheExecutionTimeout() {
        NativeExecutionSandbox sandbox =
                cSandbox(Duration.ofSeconds(20), Duration.ofMillis(500), 10_000);
        try {
            assumeTrue(sandbox.isAvailable(Language.C), "No working C compiler on this host");

            ExecutionResult result = sandbox.execute("""
                    int main(void) {
                        volatile unsigned long counter = 0;
                        for (;;) {
                            counter++;
                        }
                    }
                    """, "", Language.C);

            assertThat(result.success()).isFalse();
            assertThat(result.status()).isEqualTo(ExecutionStatus.TIMEOUT);
            assertThat(result.error()).contains("timed out after 500 ms");
            // The measured time includes compilation, so only the lower bound
            // is meaningful; a value near zero would mean the timeout was faked.
            assertThat(result.executionTimeMs()).isGreaterThanOrEqualTo(500L);
        } finally {
            sandbox.close();
        }
    }

    @Test
    void compilationTimeoutIsClassifiedAsTimeout() {
        NativeExecutionSandbox sandbox =
                cSandbox(Duration.ofMillis(1), Duration.ofSeconds(5), 10_000);
        try {
            assumeTrue(sandbox.isAvailable(Language.C), "No working C compiler on this host");

            ExecutionResult result =
                    sandbox.execute("int main(void) { return 0; }", "", Language.C);

            assertThat(result.success()).isFalse();
            assertThat(result.status()).isEqualTo(ExecutionStatus.TIMEOUT);
            assertThat(result.error()).contains("Compilation timed out");
        } finally {
            sandbox.close();
        }
    }

    @Test
    void outputIsTruncatedAtTheConfiguredCap() {
        NativeExecutionSandbox sandbox =
                cSandbox(Duration.ofSeconds(20), Duration.ofSeconds(5), 64);
        try {
            assumeTrue(sandbox.isAvailable(Language.C), "No working C compiler on this host");

            ExecutionResult result = sandbox.execute("""
                    #include <stdio.h>

                    int main(void) {
                        for (int i = 0; i < 200; i++) {
                            putchar('x');
                        }
                        putchar('\\n');
                        return 0;
                    }
                    """, "", Language.C);

            assertThat(result.success()).isTrue();
            assertThat(result.output()).startsWith("x");
            assertThat(result.output()).endsWith("[output truncated]");
        } finally {
            sandbox.close();
        }
    }

    @Test
    void temporaryWorkDirectoryIsRemovedAfterExecution() throws IOException {
        NativeExecutionSandbox sandbox =
                cSandbox(Duration.ofSeconds(20), Duration.ofSeconds(5), 10_000);
        try {
            assumeTrue(sandbox.isAvailable(Language.C), "No working C compiler on this host");
            Set<String> before = nativeWorkDirectories();

            ExecutionResult result =
                    sandbox.execute("int main(void) { return 0; }", "", Language.C);
            assertThat(result.success()).isTrue();

            assertThat(nativeWorkDirectories()).isEqualTo(before);
        } finally {
            sandbox.close();
        }
    }

    private static NativeExecutionSandbox cSandbox(
            Duration compileTimeout, Duration executionTimeout, int maxOutputChars) {
        return new NativeExecutionSandbox(
                new NativeExecutionProperties(
                        "gcc", "g++", "rustc", "go", "Rscript",
                        executionTimeout, maxOutputChars, 1_000),
                executionProperties(compileTimeout));
    }

    private static ExecutionProperties executionProperties(Duration compileTimeout) {
        return new ExecutionProperties(
                true,
                60,
                Duration.ofMinutes(1),
                2,
                Duration.ofSeconds(1),
                compileTimeout,
                Duration.ofSeconds(10),
                Duration.ofHours(1));
    }

    private static Set<String> nativeWorkDirectories() throws IOException {
        Path root = Path.of(System.getProperty("java.io.tmpdir"));
        try (Stream<Path> entries = Files.list(root)) {
            return entries
                    .filter(Files::isDirectory)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("polyglotmesh-native-"))
                    .collect(Collectors.toSet());
        }
    }
}
