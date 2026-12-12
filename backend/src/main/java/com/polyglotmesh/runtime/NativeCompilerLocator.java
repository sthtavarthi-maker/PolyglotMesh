package com.polyglotmesh.runtime;

import com.polyglotmesh.model.Language;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves and verifies a native C or C++ compiler.
 *
 * <p>A configured command is looked up on {@code PATH}; if it is not found, a
 * small set of conventional install directories is checked. That fallback
 * matters on Windows, where MinGW is commonly installed outside {@code PATH}.
 * An explicitly configured path is never replaced by a fallback: a typo should
 * show up as an unavailable language, not silently select a different compiler.</p>
 *
 * <p>Discovery also compiles a trivial program before reporting the compiler as
 * usable. Checking {@code --version} alone is not enough: an incomplete MinGW
 * install can launch {@code gcc.exe} but fail when {@code cc1} or the linker is
 * missing. The whole pipeline is verified once per process and then cached.</p>
 */
final class NativeCompilerLocator {

    private static final Logger log = LoggerFactory.getLogger(NativeCompilerLocator.class);

    private static final int VERSION_TIMEOUT_SECONDS = 10;
    private static final int CHECK_TIMEOUT_SECONDS = 20;
    private static final int MAX_VERSION_CHARS = 200;

    /** Negative results are cached too, so a missing compiler is not re-probed per request. */
    private static final Map<String, Optional<Compiler>> CACHE = new ConcurrentHashMap<>();

    private NativeCompilerLocator() {
    }

    /** A verified compiler executable and its reported version line. */
    record Compiler(Path executable, String version) {
    }

    /**
     * Locates and verifies the compiler for one native language.
     *
     * @param configured command or path from configuration
     * @param language   {@link Language#C} or {@link Language#CPP}
     * @return the verified compiler, or {@code null} when it cannot be used
     */
    static Compiler locate(String configured, Language language) {
        String key = language.id() + "|" + configured + "|" + isWindows();
        Optional<Compiler> cached = CACHE.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }

        Compiler compiler = discover(configured, language);
        CACHE.put(key, Optional.ofNullable(compiler));
        return compiler;
    }

    private static Compiler discover(String configured, Language language) {
        Path executable = resolve(configured);
        if (executable == null) {
            log.warn("{} compiler '{}' was not found on PATH or in a common install location",
                    language.displayName(), configured);
            return null;
        }

        String version = readVersion(executable);
        if (version == null) {
            log.warn("{} compiler '{}' could not report a version", language.displayName(), executable);
            return null;
        }

        if (!canCompile(executable, language)) {
            log.warn("{} compiler '{}' failed its compile check; the toolchain is incomplete",
                    language.displayName(), executable);
            return null;
        }

        Compiler compiler = new Compiler(executable, version);
        log.info("{} compiler ready: {} ({})",
                language.displayName(), executable, version);
        return compiler;
    }

    private static Path resolve(String configured) {
        String value = configured == null ? "" : configured.trim();
        if (value.isEmpty()) {
            return null;
        }

        Path direct = Path.of(value);
        if (direct.isAbsolute() || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
            return Files.isRegularFile(direct) ? direct.toAbsolutePath() : null;
        }

        Path onPath = findOnPath(value);
        return onPath != null ? onPath : findCommonLocation(value);
    }

    private static Path findOnPath(String command) {
        String path = System.getenv("PATH");
        if (path == null || path.isBlank()) {
            return null;
        }

        for (String directory : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            String trimmed = directory.trim();
            if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                trimmed = trimmed.substring(1, trimmed.length() - 1);
            }
            if (trimmed.isEmpty()) {
                continue;
            }

            for (String name : executableNames(command)) {
                Path candidate = Path.of(trimmed, name);
                if (Files.isRegularFile(candidate)) {
                    return candidate.toAbsolutePath();
                }
            }
        }
        return null;
    }

    private static Path findCommonLocation(String command) {
        for (String directory : commonDirectories()) {
            for (String name : executableNames(command)) {
                Path candidate = Path.of(directory, name);
                if (Files.isRegularFile(candidate)) {
                    return candidate.toAbsolutePath();
                }
            }
        }
        return null;
    }

    private static Set<String> executableNames(String command) {
        Set<String> names = new LinkedHashSet<>();
        names.add(command);
        if (isWindows() && !command.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            names.add(command + ".exe");
        }
        return names;
    }

    private static List<String> commonDirectories() {
        List<String> directories = new ArrayList<>();
        if (isWindows()) {
            directories.add("C:\\MinGW\\bin");
            directories.add("C:\\msys64\\mingw64\\bin");
            directories.add("C:\\msys64\\ucrt64\\bin");
            directories.add("C:\\msys64\\clang64\\bin");
            directories.add("C:\\Program Files\\LLVM\\bin");
            directories.add("C:\\Program Files (x86)\\LLVM\\bin");
        } else {
            directories.add("/usr/bin");
            directories.add("/usr/local/bin");
            directories.add("/opt/homebrew/bin");
            directories.add("/opt/local/bin");
        }
        return directories;
    }

    private static String readVersion(Path executable) {
        try {
            ProcessBuilder builder = new ProcessBuilder(
                    executable.toString(), "--version")
                    .redirectErrorStream(true);
            Process process = builder.start();
            try {
                boolean finished = process.waitFor(VERSION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    return null;
                }
                String output = new String(
                        process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                String firstLine = output.lines()
                        .map(String::trim)
                        .filter(line -> !line.isEmpty())
                        .findFirst()
                        .orElse("");
                if (process.exitValue() != 0 || firstLine.isEmpty()) {
                    return null;
                }
                return firstLine.length() <= MAX_VERSION_CHARS
                        ? firstLine
                        : firstLine.substring(0, MAX_VERSION_CHARS);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        } catch (IOException exception) {
            log.debug("Could not run {} --version: {}", executable, exception.getMessage());
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Compiles and links a trivial program, verifying the compiler's internal
     * stages and linker rather than only its launcher.
     */
    private static boolean canCompile(Path executable, Language language) {
        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("polyglotmesh-compiler-check-");
            boolean windows = isWindows();
            String sourceName = language == Language.CPP ? "check.cpp" : "check.c";
            String executableName = windows ? "check.exe" : "check";
            Path source = workDir.resolve(sourceName);
            Path output = workDir.resolve(executableName);
            Files.writeString(
                    source,
                    language == Language.CPP
                            ? "int main() { return 0; }\n"
                            : "int main(void) { return 0; }\n",
                    StandardCharsets.UTF_8);

            List<String> command = new ArrayList<>();
            command.add(executable.toString());
            command.add("-fdiagnostics-color=never");
            if (windows) {
                // A static executable does not depend on MinGW DLLs at run time.
                command.add("-static");
            }
            command.add(source.toString());
            command.add("-o");
            command.add(output.toString());
            command.add("-lm");

            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(workDir.toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            limitEnvironment(builder, executable.getParent(), workDir);

            Process process = builder.start();
            try {
                boolean finished = process.waitFor(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    return false;
                }
                return process.exitValue() == 0 && Files.isRegularFile(output);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        } catch (IOException exception) {
            log.debug("Compile check failed for {}: {}", executable, exception.getMessage());
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            deleteRecursively(workDir);
        }
    }

    /**
     * Keeps the compiler environment minimal but able to find its own DLLs.
     *
     * <p>The compiler directory is prepended to {@code PATH}. On Windows this is
     * essential: MinGW's {@code cc1.exe} loads DLLs from its own directory, and a
     * {@code PATH} that only contains the launcher's parent still works, while a
     * cleared {@code PATH} makes {@code cc1.exe} exit with a DLL-not-found
     * code.</p>
     */
    static void limitEnvironment(ProcessBuilder builder, Path pathDirectory, Path workDir) {
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.put("TEMP", workDir.toString());
        environment.put("TMP", workDir.toString());

        String inheritedPath = System.getenv("PATH");
        String path = pathDirectory == null ? "" : pathDirectory.toString();
        if (inheritedPath != null && !inheritedPath.isBlank()) {
            path = path.isEmpty()
                    ? inheritedPath
                    : path + File.pathSeparator + inheritedPath;
        }
        if (!path.isEmpty()) {
            environment.put("PATH", path);
        }
        if (isWindows()) {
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

    private static boolean isWindows() {
        return System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT)
                .contains("win");
    }

    private static void deleteRecursively(Path root) {
        if (root == null) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best effort: a compiler or the OS may still hold a handle.
                }
            });
        } catch (IOException exception) {
            log.debug("Could not remove compiler check directory {}: {}",
                    root, exception.getMessage());
        }
    }
}
