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
 * Resolves and verifies a native toolchain for C, C++, Rust, Go and R.
 *
 * <p>A configured command is looked up on {@code PATH}; if it is not found, a
 * small set of conventional install directories is checked. That fallback
 * matters on Windows, where MinGW, Go and R are commonly installed outside
 * {@code PATH}. An explicitly configured path is never replaced by a fallback: a
 * typo should show up as an unavailable language, not silently select a
 * different toolchain.</p>
 *
 * <p>Discovery also compiles a trivial program (or, for interpreted R, runs a
 * trivial script) before reporting the toolchain as usable. Checking
 * {@code --version} alone is not enough: an incomplete MinGW install can launch
 * {@code gcc.exe} but fail when {@code cc1} or the linker is missing, and a Go
 * installation without a writable build cache fails only at build time. The
 * whole pipeline is verified once per process and then cached.</p>
 */
final class NativeCompilerLocator {

    private static final Logger log = LoggerFactory.getLogger(NativeCompilerLocator.class);

    private static final int VERSION_TIMEOUT_SECONDS = 10;
    private static final int CHECK_TIMEOUT_SECONDS = 20;
    private static final int MAX_VERSION_CHARS = 200;

    /** Negative results are cached too, so a missing toolchain is not re-probed per request. */
    private static final Map<String, Optional<Compiler>> CACHE = new ConcurrentHashMap<>();

    private NativeCompilerLocator() {
    }

    /** A verified toolchain executable and its reported version line. */
    record Compiler(Path executable, String version) {
    }

    /**
     * Locates and verifies the toolchain for one native language.
     *
     * @param configured command or path from configuration
     * @param language   one of C, C++, Rust, Go or R
     * @return the verified toolchain, or {@code null} when it cannot be used
     */
    static Compiler locate(String configured, Language language) {
        NativeToolchain toolchain = NativeToolchain.forLanguage(language);
        if (toolchain == null) {
            return null;
        }

        String key = language.id() + "|" + configured + "|" + isWindows();
        Optional<Compiler> cached = CACHE.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }

        Compiler compiler = discover(configured, toolchain);
        CACHE.put(key, Optional.ofNullable(compiler));
        return compiler;
    }

    private static Compiler discover(String configured, NativeToolchain toolchain) {
        Language language = toolchain.language();
        Path executable = resolve(configured, language);
        if (executable == null) {
            log.warn("{} toolchain '{}' was not found on PATH or in a common install location",
                    language.displayName(), configured);
            return null;
        }

        String version = readVersion(executable, toolchain);
        if (version == null) {
            log.warn("{} toolchain '{}' could not report a version",
                    language.displayName(), executable);
            return null;
        }

        if (!canRun(toolchain, executable)) {
            log.warn("{} toolchain '{}' failed its {} check; the installation is incomplete",
                    language.displayName(),
                    executable,
                    toolchain.interpreted() ? "script" : "compile");
            return null;
        }

        Compiler compiler = new Compiler(executable, version);
        log.info("{} toolchain ready: {} ({})",
                language.displayName(), executable, version);
        return compiler;
    }

    private static Path resolve(String configured, Language language) {
        String value = configured == null ? "" : configured.trim();
        if (value.isEmpty()) {
            return null;
        }

        Path direct = Path.of(value);
        if (direct.isAbsolute() || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
            return Files.isRegularFile(direct) ? direct.toAbsolutePath() : null;
        }

        Path onPath = findOnPath(value);
        return onPath != null ? onPath : findCommonLocation(value, language);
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

    private static Path findCommonLocation(String command, Language language) {
        for (String directory : commonDirectories(language)) {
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

    private static List<String> commonDirectories(Language language) {
        List<String> directories = new ArrayList<>();
        if (isWindows()) {
            switch (language) {
                case C, CPP -> {
                    directories.add("C:\\MinGW\\bin");
                    directories.add("C:\\msys64\\mingw64\\bin");
                    directories.add("C:\\msys64\\ucrt64\\bin");
                    directories.add("C:\\msys64\\clang64\\bin");
                    directories.add("C:\\Program Files\\LLVM\\bin");
                    directories.add("C:\\Program Files (x86)\\LLVM\\bin");
                }
                case RUST -> addRustDirectories(directories);
                case GO -> {
                    directories.add("C:\\Program Files\\Go\\bin");
                    directories.add("C:\\Go\\bin");
                }
                case R -> {
                    addRInstallDirectories(directories);
                }
                default -> {
                    // No native directories for other languages.
                }
            }
        } else {
            directories.add("/usr/bin");
            directories.add("/usr/local/bin");
            directories.add("/opt/homebrew/bin");
            directories.add("/opt/local/bin");
            if (language == Language.GO) {
                directories.add("/usr/local/go/bin");
                directories.add("/usr/lib/go/bin");
            }
            if (language == Language.R) {
                directories.add("/Library/Frameworks/R.framework/Resources/bin");
            }
            if (language == Language.RUST) {
                addRustDirectories(directories);
            }
        }
        return directories;
    }

    private static void addRustDirectories(List<String> directories) {
        String home = System.getProperty("user.home");
        if (home != null && !home.isBlank()) {
            directories.add(Path.of(home, ".cargo", "bin").toString());
        }
        String userProfile = System.getenv("USERPROFILE");
        if (userProfile != null && !userProfile.isBlank()) {
            directories.add(Path.of(userProfile, ".cargo", "bin").toString());
        }
    }

    private static void addRInstallDirectories(List<String> directories) {
        for (String root : List.of("C:\\Program Files\\R", "C:\\Program Files (x86)\\R")) {
            Path rootPath = Path.of(root);
            if (!Files.isDirectory(rootPath)) {
                continue;
            }
            try (var children = Files.list(rootPath)) {
                children.filter(Files::isDirectory)
                        .sorted()
                        .forEach(child -> {
                            directories.add(child.resolve("bin").toString());
                            directories.add(child.resolve("bin").resolve("x64").toString());
                        });
            } catch (IOException exception) {
                log.debug("Could not list R installations under {}: {}",
                        root, exception.getMessage());
            }
        }
    }

    private static String readVersion(Path executable, NativeToolchain toolchain) {
        try {
            ProcessBuilder builder = new ProcessBuilder(toolchain.versionCommand(executable))
                    .redirectErrorStream(true);
            Process process = builder.start();
            try {
                boolean finished = process.waitFor(VERSION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (!finished) {
                    ProcessTree.destroyForcibly(process);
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
                    ProcessTree.destroyForcibly(process);
                }
            }
        } catch (IOException exception) {
            log.debug("Could not run {} for {}: {}",
                    executable, toolchain.language().displayName(), exception.getMessage());
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Verifies the whole pipeline: compilation and linking for compiled
     * languages, or a real script run for interpreted R.
     */
    private static boolean canRun(NativeToolchain toolchain, Path executable) {
        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("polyglotmesh-toolchain-check-");
            Path source = workDir.resolve(toolchain.checkSourceName());
            Files.writeString(source, toolchain.checkSource(), StandardCharsets.UTF_8);

            boolean windows = isWindows();
            List<String> command;
            Path output = null;
            if (toolchain.interpreted()) {
                command = toolchain.runCommand(executable, source);
            } else {
                output = workDir.resolve(windows ? "check.exe" : "check");
                command = toolchain.compileCommand(executable, source, output, windows);
            }

            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(workDir.toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            limitEnvironment(builder, executable.getParent(), workDir);
            toolchain.applyEnvironment(builder, workDir);

            Process process = builder.start();
            try {
                boolean finished = process.waitFor(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (!finished) {
                    ProcessTree.destroyForcibly(process);
                    return false;
                }
                return process.exitValue() == 0
                        && (toolchain.interpreted() || Files.isRegularFile(output));
            } finally {
                if (process.isAlive()) {
                    ProcessTree.destroyForcibly(process);
                }
            }
        } catch (IOException exception) {
            log.debug("Toolchain check failed for {}: {}", executable, exception.getMessage());
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            deleteRecursively(workDir);
        }
    }

    /**
     * Keeps the toolchain environment minimal but able to find its own DLLs.
     *
     * <p>The executable's directory is prepended to {@code PATH}. On Windows
     * this is essential: MinGW's {@code cc1.exe} loads DLLs from its own
     * directory, and a {@code PATH} that only contains the launcher's parent
     * still works, while a cleared {@code PATH} makes {@code cc1.exe} exit with
     * a DLL-not-found code. {@code HOME}/{@code USERPROFILE} point at the
     * private work directory so the toolchain never reads or writes the real
     * user profile.</p>
     */
    static void limitEnvironment(ProcessBuilder builder, Path pathDirectory, Path workDir) {
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.put("TEMP", workDir.toString());
        environment.put("TMP", workDir.toString());
        environment.put("HOME", workDir.toString());
        if (isWindows()) {
            environment.put("USERPROFILE", workDir.toString());
        }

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
