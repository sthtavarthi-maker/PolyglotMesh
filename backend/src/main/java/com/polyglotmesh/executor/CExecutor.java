package com.polyglotmesh.executor;

import com.polyglotmesh.dto.ExecutionRequest;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.Language;
import com.polyglotmesh.runtime.NativeExecutionSandbox;
import org.springframework.stereotype.Component;

/**
 * C adapter backed by a native compiler.
 *
 * <p>Availability comes from a real compiler check: the configured compiler
 * must be found and must compile and link a trivial program. A host without a
 * working toolchain reports C as unavailable and the API answers 501, rather
 * than pretending to run the source.</p>
 */
@Component
public class CExecutor implements CodeExecutor {

    private final NativeExecutionSandbox sandbox;

    public CExecutor(NativeExecutionSandbox sandbox) {
        this.sandbox = sandbox;
    }

    @Override
    public Language language() {
        return Language.C;
    }

    @Override
    public boolean isAvailable() {
        return sandbox.isAvailable(Language.C);
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        return sandbox.execute(request.code(), request.inputOrEmpty(), Language.C);
    }
}
