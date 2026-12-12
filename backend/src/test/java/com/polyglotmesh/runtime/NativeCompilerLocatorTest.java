package com.polyglotmesh.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.polyglotmesh.model.Language;
import org.junit.jupiter.api.Test;

/**
 * Discovery must fail closed. A wrong name or a path that does not exist has to
 * report "unavailable"; it must never fall back to a different compiler.
 */
class NativeCompilerLocatorTest {

    @Test
    void unknownCommandIsUnavailable() {
        assertThat(NativeCompilerLocator.locate(
                "polyglotmesh-missing-compiler-xyz", Language.C)).isNull();
    }

    @Test
    void nonexistentAbsolutePathIsNotReplacedByAFallback() {
        assertThat(NativeCompilerLocator.locate(
                "C:\\polyglotmesh\\definitely-missing\\gcc.exe", Language.C)).isNull();
    }

    @Test
    void emptyCommandIsUnavailable() {
        assertThat(NativeCompilerLocator.locate("  ", Language.C)).isNull();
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
}
