package com.polyglotmesh.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.polyglotmesh.model.Language;
import org.junit.jupiter.api.Test;

/**
 * Discovery must fail closed. A wrong name or a path that does not exist has to
 * report "unavailable"; it must never fall back to a different toolchain.
 */
class NativeCompilerLocatorTest {

    private static final String MISSING = "polyglotmesh-missing-toolchain-xyz";

    @Test
    void unknownCommandIsUnavailableForEveryNativeLanguage() {
        for (Language language : new Language[] {
                Language.C, Language.CPP, Language.RUST, Language.GO, Language.R}) {
            assertThat(NativeCompilerLocator.locate(MISSING, language))
                    .as("availability of %s", language.id())
                    .isNull();
        }
    }

    @Test
    void nonexistentAbsolutePathIsNotReplacedByAFallback() {
        for (Language language : new Language[] {
                Language.C, Language.CPP, Language.RUST, Language.GO, Language.R}) {
            assertThat(NativeCompilerLocator.locate(
                    "C:\\polyglotmesh\\definitely-missing\\tool.exe", language))
                    .as("availability of %s", language.id())
                    .isNull();
        }
    }

    @Test
    void emptyCommandIsUnavailable() {
        assertThat(NativeCompilerLocator.locate("  ", Language.C)).isNull();
    }

    @Test
    void nonNativeLanguagesHaveNoToolchain() {
        assertThat(NativeCompilerLocator.locate("gcc", Language.JAVA)).isNull();
        assertThat(NativeCompilerLocator.locate("gcc", Language.RUBY)).isNull();
    }

    @Test
    void installedCompilerIsVerifiedByCompilingATrivialProgram() {
        NativeCompilerLocator.Compiler compiler =
                NativeCompilerLocator.locate("gcc", Language.C);
        assumeTrue(compiler != null, "No working gcc on this host");

        assertThat(compiler.executable()).isRegularFile();
        assertThat(compiler.version()).isNotBlank();
        assertThat(compiler.version()).containsIgnoringCase("gcc");
    }

    @Test
    void installedRustToolchainIsVerifiedByCompilingATrivialProgram() {
        NativeCompilerLocator.Compiler compiler =
                NativeCompilerLocator.locate("rustc", Language.RUST);
        assumeTrue(compiler != null, "No working rustc on this host");

        assertThat(compiler.executable()).isRegularFile();
        assertThat(compiler.version()).isNotBlank();
    }

    @Test
    void installedGoToolchainIsVerifiedByBuildingATrivialProgram() {
        NativeCompilerLocator.Compiler compiler =
                NativeCompilerLocator.locate("go", Language.GO);
        assumeTrue(compiler != null, "No working go toolchain on this host");

        assertThat(compiler.executable()).isRegularFile();
        assertThat(compiler.version()).isNotBlank();
    }

    @Test
    void installedRInterpreterIsVerifiedByRunningATrivialScript() {
        NativeCompilerLocator.Compiler compiler =
                NativeCompilerLocator.locate("Rscript", Language.R);
        assumeTrue(compiler != null, "No working Rscript on this host");

        assertThat(compiler.executable()).isRegularFile();
        assertThat(compiler.version()).isNotBlank();
    }
}
