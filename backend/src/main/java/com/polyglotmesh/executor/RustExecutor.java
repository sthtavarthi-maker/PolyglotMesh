package com.polyglotmesh.executor;

import com.polyglotmesh.dto.ExecutionRequest;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.Language;
import com.polyglotmesh.runtime.NativeExecutionSandbox;
import org.springframework.stereotype.Component;

/**
 * Rust adapter backed by {@code rustc}.
 *
 * <p>Availability comes from a real toolchain check: the configured compiler
 * must be found and must compile and link a trivial program. A host without a
 * complete Rust toolchain (including a working linker) reports Rust as
 * unavailable and the API answers 501, rather than pretending to run the
 * source.</p>
 */
@Component
public class RustExecutor implements CodeExecutor {

    private final NativeExecutionSandbox sandbox;

    public RustExecutor(NativeExecutionSandbox sandbox) {
        this.sandbox = sandbox;
    }

    @Override
    public Language language() {
        return Language.RUST;
    }

    @Override
    public boolean isAvailable() {
        return sandbox.isAvailable(Language.RUST);
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        return sandbox.execute(request.code(), request.inputOrEmpty(), Language.RUST);
    }
}
