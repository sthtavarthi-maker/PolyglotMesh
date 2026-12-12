package com.polyglotmesh.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.polyglotmesh.model.Language;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Command construction is the part of the Rust, Go and R adapters that can be
 * checked on every host, including one without those toolchains. It also pins
 * the Go flag order, which differs from the C-family compilers.
 */
class NativeToolchainTest {

    private static final Path TOOL = Path.of("tool");
    private static final Path SOURCE = Path.of("source");
    private static final Path OUTPUT = Path.of("output");

    @Test
    void onlyNativeLanguagesHaveProfiles() {
        assertThat(NativeToolchain.forLanguage(Language.C)).isNotNull();
        assertThat(NativeToolchain.forLanguage(Language.CPP)).isNotNull();
        assertThat(NativeToolchain.forLanguage(Language.RUST)).isNotNull();
        assertThat(NativeToolchain.forLanguage(Language.GO)).isNotNull();
        assertThat(NativeToolchain.forLanguage(Language.R)).isNotNull();

        assertThat(NativeToolchain.forLanguage(Language.JAVA)).isNull();
        assertThat(NativeToolchain.forLanguage(Language.PYTHON)).isNull();
        assertThat(NativeToolchain.forLanguage(Language.JAVASCRIPT)).isNull();
        assertThat(NativeToolchain.forLanguage(Language.RUBY)).isNull();
    }

    @Test
    void cAndCppUseTheSharedCompilerShape() {
        List<String> c = NativeToolchain.C.compileCommand(TOOL, SOURCE, OUTPUT, false);
        assertThat(c).contains("-std=gnu11", "-O2", "-lm");
        assertThat(c.indexOf(SOURCE.toString())).isLessThan(c.indexOf(OUTPUT.toString()));

        List<String> cpp = NativeToolchain.CPP.compileCommand(TOOL, SOURCE, OUTPUT, false);
        assertThat(cpp).contains("-std=gnu++14", "-O2", "-lm");
    }

    @Test
    void windowsStaticLinkingIsOnlyAddedForTheCFamily() {
        assertThat(NativeToolchain.C.compileCommand(TOOL, SOURCE, OUTPUT, true))
                .contains("-static");
        assertThat(NativeToolchain.CPP.compileCommand(TOOL, SOURCE, OUTPUT, true))
                .contains("-static");
        assertThat(NativeToolchain.RUST.compileCommand(TOOL, SOURCE, OUTPUT, true))
                .doesNotContain("-static");
    }

    @Test
    void goPutsTheOutputFlagBeforeThePackageArgument() {
        assertThat(NativeToolchain.GO.compileCommand(TOOL, SOURCE, OUTPUT, false))
                .containsExactly(
                        TOOL.toString(), "build", "-o", OUTPUT.toString(), SOURCE.toString());
    }

    @Test
    void rustCompilesWithOptimisation() {
        List<String> command = NativeToolchain.RUST.compileCommand(TOOL, SOURCE, OUTPUT, false);
        assertThat(command).containsExactly(
                TOOL.toString(), "-O", SOURCE.toString(), "-o", OUTPUT.toString());
    }

    @Test
    void rIsInterpretedAndRunsTheSourceDirectly() {
        NativeToolchain r = NativeToolchain.R;
        assertThat(r.interpreted()).isTrue();
        assertThat(r.sourceName()).isEqualTo("main.R");
        assertThat(r.runCommand(TOOL, SOURCE)).containsExactly(
                TOOL.toString(), "--vanilla", SOURCE.toString());
    }

    @Test
    void compiledProfilesUseTheExpectedSourceNames() {
        assertThat(NativeToolchain.C.sourceName()).isEqualTo("main.c");
        assertThat(NativeToolchain.CPP.sourceName()).isEqualTo("main.cpp");
        assertThat(NativeToolchain.RUST.sourceName()).isEqualTo("main.rs");
        assertThat(NativeToolchain.GO.sourceName()).isEqualTo("main.go");
    }
}
