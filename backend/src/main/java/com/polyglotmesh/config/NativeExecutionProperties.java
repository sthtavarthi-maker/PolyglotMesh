package com.polyglotmesh.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Toolchain and limit settings for compiled native languages (C and C++).
 *
 * <p>Compilation uses the shared
 * {@code polyglotmesh.execution.compile-timeout} budget, while a compiled
 * program gets the independent budget defined here. Keeping the run budget
 * separate means a slow compiler never becomes the program's run time.</p>
 *
 * <p>Compiler names are resolved on {@code PATH} first, then from common
 * install locations on Windows and Unix. Set an absolute path here when the
 * toolchain lives somewhere unusual. A missing compiler is reported as
 * unavailable through {@code GET /api/languages}; it is never replaced by fake
 * output.</p>
 *
 * @param cCompiler       command or absolute path used to compile C
 * @param cppCompiler     command or absolute path used to compile C++
 * @param executionTimeout wall-clock limit for one compiled program
 * @param maxOutputChars  cap on returned stdout/stderr
 * @param maxErrorChars   cap on compiler diagnostics and runtime error text
 */
@ConfigurationProperties(prefix = "polyglotmesh.native")
public record NativeExecutionProperties(
        String cCompiler,
        String cppCompiler,
        Duration executionTimeout,
        int maxOutputChars,
        int maxErrorChars) {

    private static final String DEFAULT_C_COMPILER = "gcc";
    private static final String DEFAULT_CPP_COMPILER = "g++";
    private static final Duration DEFAULT_EXECUTION_TIMEOUT = Duration.ofSeconds(10);
    private static final int DEFAULT_MAX_OUTPUT_CHARS = 100_000;
    private static final int DEFAULT_MAX_ERROR_CHARS = 20_000;

    public NativeExecutionProperties {
        if (cCompiler == null || cCompiler.isBlank()) {
            cCompiler = DEFAULT_C_COMPILER;
        }
        if (cppCompiler == null || cppCompiler.isBlank()) {
            cppCompiler = DEFAULT_CPP_COMPILER;
        }
        if (executionTimeout == null
                || executionTimeout.isZero()
                || executionTimeout.isNegative()) {
            executionTimeout = DEFAULT_EXECUTION_TIMEOUT;
        }
        if (maxOutputChars <= 0) {
            maxOutputChars = DEFAULT_MAX_OUTPUT_CHARS;
        }
        if (maxErrorChars <= 0) {
            maxErrorChars = DEFAULT_MAX_ERROR_CHARS;
        }
    }

    public long executionTimeoutMillis() {
        return executionTimeout.toMillis();
    }
}
