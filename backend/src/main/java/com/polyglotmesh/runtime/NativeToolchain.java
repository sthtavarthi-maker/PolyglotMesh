package com.polyglotmesh.runtime;

import com.polyglotmesh.model.Language;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Command profiles for the native languages.
 *
 * <p>C, C++, Rust and Go are compiled: a source file is turned into an
 * executable and then run. R is interpreted: {@code Rscript} runs the source
 * file directly, so it has no separate compile step. Keeping the differences in
 * one place means {@link NativeCompilerLocator} and
 * {@link NativeExecutionSandbox} share the same discovery, verification and
 * timeout logic for every language.</p>
 *
 * <p>The profiles contain commands only, never credentials or host-specific
 * paths. A missing executable is reported as unavailable by the locator; it is
 * never replaced by a different toolchain.</p>
 */
enum NativeToolchain {

    C(
            Language.C,
            false,
            "main.c",
            "check.c",
            "int main(void) { return 0; }\n",
            List.of("--version"),
            List.of("-fdiagnostics-color=never", "-std=gnu11", "-O2"),
            List.of("-lm"),
            true,
            List.of()),

    CPP(
            Language.CPP,
            false,
            "main.cpp",
            "check.cpp",
            "int main() { return 0; }\n",
            List.of("--version"),
            List.of("-fdiagnostics-color=never", "-std=gnu++14", "-O2"),
            List.of("-lm"),
            true,
            List.of()),

    RUST(
            Language.RUST,
            false,
            "main.rs",
            "check.rs",
            "fn main() {}\n",
            List.of("--version"),
            List.of("-O"),
            List.of(),
            false,
            List.of()),

    GO(
            Language.GO,
            false,
            "main.go",
            "check.go",
            "package main\n\nfunc main() {}\n",
            List.of("version"),
            List.of("build"),
            List.of(),
            false,
            List.of()),

    R(
            Language.R,
            true,
            "main.R",
            "check.R",
            "cat(\"ok\\n\")\n",
            List.of("--version"),
            List.of(),
            List.of(),
            false,
            List.of("--vanilla"));

    private final Language language;
    private final boolean interpreted;
    private final String sourceName;
    private final String checkSourceName;
    private final String checkSource;
    private final List<String> versionArgs;
    private final List<String> compileArgs;
    private final List<String> linkArgs;
    private final boolean staticLink;
    private final List<String> runArgs;

    NativeToolchain(
            Language language,
            boolean interpreted,
            String sourceName,
            String checkSourceName,
            String checkSource,
            List<String> versionArgs,
            List<String> compileArgs,
            List<String> linkArgs,
            boolean staticLink,
            List<String> runArgs) {
        this.language = language;
        this.interpreted = interpreted;
        this.sourceName = sourceName;
        this.checkSourceName = checkSourceName;
        this.checkSource = checkSource;
        this.versionArgs = List.copyOf(versionArgs);
        this.compileArgs = List.copyOf(compileArgs);
        this.linkArgs = List.copyOf(linkArgs);
        this.staticLink = staticLink;
        this.runArgs = List.copyOf(runArgs);
    }

    /** The profile for a language, or {@code null} when it has no native adapter. */
    static NativeToolchain forLanguage(Language language) {
        for (NativeToolchain toolchain : values()) {
            if (toolchain.language == language) {
                return toolchain;
            }
        }
        return null;
    }

    static boolean supports(Language language) {
        return forLanguage(language) != null;
    }

    Language language() {
        return language;
    }

    /** False for compilers, true for interpreters such as {@code Rscript}. */
    boolean interpreted() {
        return interpreted;
    }

    String sourceName() {
        return sourceName;
    }

    String checkSourceName() {
        return checkSourceName;
    }

    String checkSource() {
        return checkSource;
    }

    List<String> versionCommand(Path executable) {
        List<String> command = new ArrayList<>();
        command.add(executable.toString());
        command.addAll(versionArgs);
        return command;
    }

    /**
     * Builds the compile command. Go's flag parser stops at the first package
     * argument, so {@code -o} must come before the source file; the C-family and
     * Rust compilers accept the conventional source-then-output form.
     */
    List<String> compileCommand(Path compiler, Path source, Path output, boolean windows) {
        List<String> command = new ArrayList<>();
        command.add(compiler.toString());
        if (language == Language.GO) {
            command.addAll(compileArgs);
            command.add("-o");
            command.add(output.toString());
            command.add(source.toString());
            return command;
        }

        command.addAll(compileArgs);
        if (windows && staticLink) {
            // A static executable does not depend on MinGW DLLs at run time.
            command.add("-static");
        }
        command.add(source.toString());
        command.add("-o");
        command.add(output.toString());
        command.addAll(linkArgs);
        return command;
    }

    /** Command that runs the source file for an interpreted language. */
    List<String> runCommand(Path interpreter, Path source) {
        List<String> command = new ArrayList<>();
        command.add(interpreter.toString());
        command.addAll(runArgs);
        command.add(source.toString());
        return command;
    }

    String executableName(boolean windows) {
        return windows ? "program.exe" : "program";
    }

    /**
     * Adds toolchain-specific environment needed by a private work directory.
     * Go insists on a writable build cache and module/cgo behaviour that does
     * not depend on the host user's configuration.
     */
    void applyEnvironment(ProcessBuilder builder, Path workDir) {
        if (language != Language.GO) {
            return;
        }
        Map<String, String> environment = builder.environment();
        environment.put("GOCACHE", workDir.resolve(".gocache").toString());
        environment.put("GOPATH", workDir.resolve(".gopath").toString());
        environment.put("GOTMPDIR", workDir.toString());
        environment.put("GO111MODULE", "off");
        environment.put("CGO_ENABLED", "0");
    }
}
