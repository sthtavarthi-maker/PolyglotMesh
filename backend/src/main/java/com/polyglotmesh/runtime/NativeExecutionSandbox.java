package com.polyglotmesh.runtime;

import com.polyglotmesh.config.ExecutionProperties;
import com.polyglotmesh.config.NativeExecutionProperties;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.ExecutionStatus;
import com.polyglotmesh.model.Language;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Compiles and runs the native languages: C, C++, Rust, Go and R.
 *
 * <p>C, C++, Rust and Go are compiled first and then executed. R is interpreted
 * by {@code Rscript}, so it has no separate compile step and its errors are
 * runtime errors. Compilation (when present) and execution are separate child
 * processes. The compiler gets the shared
 * {@code polyglotmesh.execution.compile-timeout} budget; the resulting program
 * gets the independent {@code polyglotmesh.native.execution-timeout} budget.
 * Keeping them apart means a slow compiler never consumes the program's run
 * time, and a hung program is killed without leaving the compiler blocked.</p>
 *
 * <p>On Windows C/C++ executables are linked statically, so running them does
 * not require MinGW DLLs on {@code PATH}. Compiler diagnostics use
 * {@code -fdiagnostics-color=never}; colour escape codes would corrupt the JSON
 * response and make messages hard to read in the output panel.</p>
 *
 * <p>This is process isolation, not a security sandbox. A compiled or
 * interpreted program runs as the backend user and can read and write files,
 * open network connections and start processes. The limits here (timeout,
 * output cap, private working directory, cleared environment) protect
 * availability, not the host.</p>
 */
@Component
public class NativeExecutionSandbox {

    private static final Logger log = LoggerFactory.getLogger(NativeExecutionSandbox.class);

    private static final String WORK_DIR_PREFIX = "polyglotmesh-native-";
    private static final long DEFERRED_CLEANUP_SECONDS = 30;
    private static final String OUTPUT_TRUNCATED = "\n[output truncated]";
    private static final String ERROR_TRUNCATED = "\n[error truncated]";
    private static final int STREAM_JOIN_MILLIS = 2_000;

    private final NativeExecutionProperties nativeProperties;
    private final ExecutionProperties executionProperties;
    private final ExecutorService compilerExecutor;
    private final ScheduledExecutorService cleanupExecutor;
    private final Set<Process> runningProcesses = ConcurrentHashMap.newKeySet();
    private final Set<Path> activeWorkDirs = ConcurrentHashMap.newKeySet();
    private final Set<Path> pendingCleanup = ConcurrentHashMap.newKeySet();

    public NativeExecutionSandbox(
            NativeExecutionProperties nativeProperties, ExecutionProperties executionProperties) {
        this.nativeProperties = nativeProperties;
        this.executionProperties = executionProperties;
        this.compilerExecutor = Executors.newFixedThreadPool(
                Math.max(1, executionProperties.maxConcurrentExecutions()),
                daemonThreads("polyglotmesh-native-compile"));
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(
                daemonThreads("polyglotmesh-native-cleanup"));
        sweepStaleWorkDirs();
    }

    /** True only for a native language whose toolchain passed its check. */
    public boolean isAvailable(Language language) {
        return NativeToolchain.supports(language) && compilerFor(language) != null;
    }

    /**
     * Compiles (when needed) and runs one native program.
     *
     * @param source   program text
     * @param stdin    text piped to the program's standard input
     * @param language a language with a {@link NativeToolchain} profile
     */
    public ExecutionResult execute(String source, String stdin, Language language) {
        long startedAt = System.nanoTime();
        NativeToolchain toolchain = NativeToolchain.forLanguage(language);
        if (toolchain == null) {
            return ExecutionResult.failure(
                    ExecutionStatus.INTERNAL_ERROR,
                    "",
                    "",
                    "Native execution does not support this language.",
                    elapsedMillis(startedAt));
        }

        NativeCompilerLocator.Compiler compiler = compilerFor(toolchain);
        if (compiler == null) {
            return ExecutionResult.failure(
                    ExecutionStatus.INTERNAL_ERROR,
                    "",
                    "",
                    "No " + language.displayName()
                            + " execution toolchain is available on this server.",
                    elapsedMillis(startedAt));
        }

        Path workDir = null;
        boolean deferCleanup = false;
        try {
            workDir = Files.createTempDirectory(WORK_DIR_PREFIX);
            activeWorkDirs.add(workDir);

            boolean windows = isWindows();
            Path sourceFile = workDir.resolve(toolchain.sourceName());
            Files.writeString(sourceFile, source, StandardCharsets.UTF_8);

            if (toolchain.interpreted()) {
                return run(compiler.executable(), sourceFile, workDir, stdin, startedAt, toolchain);
            }

            Path executable = workDir.resolve(toolchain.executableName(windows));
            CompileOutcome compilation =
                    compile(compiler, toolchain, sourceFile, executable, workDir);
            if (compilation.error() != null) {
                // A timed-out compiler may still be writing files; let it finish.
                deferCleanup = compilation.status() == ExecutionStatus.TIMEOUT;
                return ExecutionResult.failure(
                        compilation.status(),
                        "",
                        "",
                        compilation.error(),
                        elapsedMillis(startedAt));
            }

            return run(executable, sourceFile, workDir, stdin, startedAt, toolchain);
        } catch (IOException exception) {
            log.error("Native execution setup failed", exception);
            return ExecutionResult.failure(
                    ExecutionStatus.INTERNAL_ERROR,
                    "",
                    "",
                    "Execution failed on the server.",
                    elapsedMillis(startedAt));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return ExecutionResult.failure(
                    ExecutionStatus.CANCELLED,
                    "",
                    "",
                    "Execution was interrupted.",
                    elapsedMillis(startedAt));
        } finally {
            if (workDir != null) {
                activeWorkDirs.remove(workDir);
                if (deferCleanup) {
                    scheduleCleanup(workDir);
                } else {
                    deleteRecursively(workDir);
                }
            }
        }
    }

    private NativeCompilerLocator.Compiler compilerFor(Language language) {
        return compilerFor(NativeToolchain.forLanguage(language));
    }

    private NativeCompilerLocator.Compiler compilerFor(NativeToolchain toolchain) {
        if (toolchain == null) {
            return null;
        }
        String configured = switch (toolchain.language()) {
            case C -> nativeProperties.cCompiler();
            case CPP -> nativeProperties.cppCompiler();
            case RUST -> nativeProperties.rustCompiler();
            case GO -> nativeProperties.goCompiler();
            case R -> nativeProperties.rInterpreter();
            default -> null;
        };
        return NativeCompilerLocator.locate(configured, toolchain.language());
    }

    private CompileOutcome compile(
            NativeCompilerLocator.Compiler compiler,
            NativeToolchain toolchain,
            Path sourceFile,
            Path executable,
            Path workDir) {
        Future<CompileOutcome> task = compilerExecutor.submit(
                () -> compileNow(compiler, toolchain, sourceFile, executable, workDir));
        try {
            return task.get(executionProperties.compileTimeoutNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException timeout) {
            task.cancel(true);
            long timeoutMs = Math.max(
                    1, TimeUnit.NANOSECONDS.toMillis(executionProperties.compileTimeoutNanos()));
            return new CompileOutcome(
                    "Compilation timed out after " + timeoutMs + " ms.",
                    ExecutionStatus.TIMEOUT);
        } catch (ExecutionException failure) {
            log.error("Native compilation failed", failure.getCause());
            return new CompileOutcome(
                    "Execution failed on the server.", ExecutionStatus.INTERNAL_ERROR);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            task.cancel(true);
            return new CompileOutcome(
                    "Execution was interrupted.", ExecutionStatus.CANCELLED);
        }
    }

    private CompileOutcome compileNow(
            NativeCompilerLocator.Compiler compiler,
            NativeToolchain toolchain,
            Path sourceFile,
            Path executable,
            Path workDir) throws IOException, InterruptedException {
        List<String> command = toolchain.compileCommand(
                compiler.executable(), sourceFile, executable, isWindows());

        ProcessBuilder builder = new ProcessBuilder(command).directory(workDir.toFile());
        NativeCompilerLocator.limitEnvironment(builder, compiler.executable().getParent(), workDir);
        toolchain.applyEnvironment(builder, workDir);

        Process process = builder.start();
        runningProcesses.add(process);
        try {
            StreamCollector stdout = new StreamCollector(
                    process.getInputStream(), nativeProperties.maxErrorChars(), ERROR_TRUNCATED);
            StreamCollector stderr = new StreamCollector(
                    process.getErrorStream(), nativeProperties.maxErrorChars(), ERROR_TRUNCATED);
            Thread stdoutReader = stdout.start("polyglotmesh-native-compile-stdout");
            Thread stderrReader = stderr.start("polyglotmesh-native-compile-stderr");

            int exitCode;
            try {
                exitCode = process.waitFor();
            } catch (InterruptedException interrupted) {
                ProcessTree.destroyForcibly(process);
                throw interrupted;
            }
            stdoutReader.join(STREAM_JOIN_MILLIS);
            stderrReader.join(STREAM_JOIN_MILLIS);

            String standardOutput = normalizeNewlines(stdout.text());
            String standardError = normalizeNewlines(stderr.text());
            if (exitCode != 0) {
                String diagnostics = !standardError.isBlank() ? standardError : standardOutput;
                if (diagnostics.isBlank()) {
                    diagnostics = "Compilation failed with exit status " + exitCode + ".";
                }
                return new CompileOutcome(
                        limit(diagnostics, nativeProperties.maxErrorChars(), ERROR_TRUNCATED),
                        ExecutionStatus.COMPILE_ERROR);
            }
            if (!Files.isRegularFile(executable)) {
                return new CompileOutcome(
                        "The compiler reported success but produced no executable.",
                        ExecutionStatus.INTERNAL_ERROR);
            }
            return new CompileOutcome(null, ExecutionStatus.SUCCESS);
        } finally {
            runningProcesses.remove(process);
            if (process.isAlive()) {
                ProcessTree.destroyForcibly(process);
            }
        }
    }

    private ExecutionResult run(
            Path executable,
            Path sourceFile,
            Path workDir,
            String stdin,
            long startedAt,
            NativeToolchain toolchain)
            throws IOException, InterruptedException {
        List<String> command = toolchain.interpreted()
                ? toolchain.runCommand(executable, sourceFile)
                : List.of(executable.toString());
        ProcessBuilder builder = new ProcessBuilder(command).directory(workDir.toFile());
        configureRuntimeEnvironment(builder, workDir);
        toolchain.applyEnvironment(builder, workDir);

        Process process = builder.start();
        runningProcesses.add(process);
        try {
            StreamCollector stdout = new StreamCollector(
                    process.getInputStream(), nativeProperties.maxOutputChars(), OUTPUT_TRUNCATED);
            StreamCollector stderr = new StreamCollector(
                    process.getErrorStream(), nativeProperties.maxOutputChars(), OUTPUT_TRUNCATED);
            Thread stdoutReader = stdout.start("polyglotmesh-native-stdout");
            Thread stderrReader = stderr.start("polyglotmesh-native-stderr");

            try (OutputStream childStdin = process.getOutputStream()) {
                childStdin.write(
                        (stdin == null ? "" : stdin).getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // The child may exit before reading input; its exit status reports that.
            }

            boolean finished = process.waitFor(
                    nativeProperties.executionTimeoutMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                ProcessTree.destroyForcibly(process);
            }
            stdoutReader.join(STREAM_JOIN_MILLIS);
            stderrReader.join(STREAM_JOIN_MILLIS);

            long elapsed = elapsedMillis(startedAt);
            String output = normalizeNewlines(stdout.text());
            String errorText = normalizeNewlines(stderr.text());

            if (!finished) {
                return ExecutionResult.failure(
                        ExecutionStatus.TIMEOUT,
                        output,
                        errorText,
                        "Execution timed out after "
                                + nativeProperties.executionTimeoutMillis() + " ms.",
                        elapsed);
            }
            int exitCode = process.exitValue();
            if (exitCode == 0) {
                return ExecutionResult.success(output, errorText, elapsed);
            }
            String failure = errorText.isBlank()
                    ? "Program exited with status " + exitCode + "."
                    : limit(errorText, nativeProperties.maxErrorChars(), ERROR_TRUNCATED);
            return ExecutionResult.failure(
                    ExecutionStatus.RUNTIME_ERROR, output, errorText, failure, elapsed);
        } finally {
            runningProcesses.remove(process);
            if (process.isAlive()) {
                ProcessTree.destroyForcibly(process);
            }
        }
    }

    /**
     * Runs guest code with a cleared environment. Only {@code TEMP}/{@code TMP}
     * and {@code HOME}/{@code USERPROFILE} point at the private work directory;
     * system variables Windows needs for basic process startup are copied but
     * nothing user-specific is exposed.
     */
    private static void configureRuntimeEnvironment(ProcessBuilder builder, Path workDir) {
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.put("TEMP", workDir.toString());
        environment.put("TMP", workDir.toString());
        environment.put("HOME", workDir.toString());
        if (isWindows()) {
            environment.put("USERPROFILE", workDir.toString());
            copyIfPresent(environment, "SystemRoot");
            copyIfPresent(environment, "WINDIR");
            copyIfPresent(environment, "COMSPEC");
        }
    }

    private static void copyIfPresent(Map<String, String> environment, String name) {
        String value = System.getenv(name);
        if (value != null && !value.isBlank()) {
            environment.put(name, value);
        }
    }

    private void scheduleCleanup(Path workDir) {
        pendingCleanup.add(workDir);
        try {
            cleanupExecutor.schedule(() -> {
                pendingCleanup.remove(workDir);
                deleteRecursively(workDir);
            }, DEFERRED_CLEANUP_SECONDS, TimeUnit.SECONDS);
        } catch (RejectedExecutionException shuttingDown) {
            pendingCleanup.remove(workDir);
            deleteRecursively(workDir);
        }
    }

    private void sweepStaleWorkDirs() {
        String tmp = System.getProperty("java.io.tmpdir");
        if (tmp == null) {
            return;
        }
        Path root = Path.of(tmp);
        long cutoff = System.currentTimeMillis() - executionProperties.staleWorkDirAgeMillis();
        try (Stream<Path> entries = Files.list(root)) {
            entries.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().startsWith(WORK_DIR_PREFIX))
                    .filter(path -> lastModified(path) < cutoff)
                    .forEach(NativeExecutionSandbox::deleteRecursively);
        } catch (IOException exception) {
            log.debug("Could not sweep stale native work directories: {}", exception.getMessage());
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException exception) {
            return Long.MAX_VALUE;
        }
    }

    private static String limit(String text, int max, String suffix) {
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + suffix;
    }

    /** Compilers and programs on Windows emit CRLF; the API keeps LF. */
    private static String normalizeNewlines(String text) {
        return text.replace("\r\n", "\n");
    }

    private static long elapsedMillis(long startedAt) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT)
                .contains("win");
    }

    private static ThreadFactory daemonThreads(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    private static void deleteRecursively(Path root) {
        if (root == null) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best effort: the compiler or OS may still hold a handle.
                }
            });
        } catch (IOException exception) {
            log.debug("Could not remove temporary directory {}: {}",
                    root, exception.getMessage());
        }
    }

    /** Stops compiler/cleanup threads and removes anything still tracked. */
    @PreDestroy
    public void close() {
        compilerExecutor.shutdownNow();
        cleanupExecutor.shutdownNow();
        for (Process process : runningProcesses) {
            ProcessTree.destroyForcibly(process);
        }
        runningProcesses.clear();
        for (Path workDir : activeWorkDirs) {
            deleteRecursively(workDir);
        }
        activeWorkDirs.clear();
        for (Path workDir : pendingCleanup) {
            deleteRecursively(workDir);
        }
        pendingCleanup.clear();
    }

    private record CompileOutcome(String error, ExecutionStatus status) {
    }

    /** Drains a child stream, keeping at most {@code maxChars} characters. */
    private static final class StreamCollector implements Runnable {

        private final InputStream stream;
        private final int maxChars;
        private final String suffix;
        private final StringBuilder kept = new StringBuilder();

        private volatile boolean truncated;
        private Thread thread;

        StreamCollector(InputStream stream, int maxChars, String suffix) {
            this.stream = stream;
            this.maxChars = maxChars;
            this.suffix = suffix;
        }

        Thread start(String name) {
            thread = new Thread(this, name);
            thread.setDaemon(true);
            thread.start();
            return thread;
        }

        @Override
        public void run() {
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                char[] buffer = new char[4_096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    synchronized (kept) {
                        int room = maxChars - kept.length();
                        if (room > 0) {
                            kept.append(buffer, 0, Math.min(room, read));
                        }
                        if (read > room) {
                            truncated = true;
                        }
                    }
                }
            } catch (IOException exception) {
                // Stream closed because the child was killed; the exit status covers it.
            }
        }

        String text() {
            if (thread != null) {
                try {
                    thread.join(STREAM_JOIN_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            synchronized (kept) {
                return kept + (truncated ? suffix : "");
            }
        }
    }
}
