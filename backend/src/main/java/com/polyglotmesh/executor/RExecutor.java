package com.polyglotmesh.executor;

import com.polyglotmesh.dto.ExecutionRequest;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.Language;
import com.polyglotmesh.runtime.NativeExecutionSandbox;
import org.springframework.stereotype.Component;

/**
 * R adapter backed by the {@code Rscript} interpreter.
 *
 * <p>R has no separate compile step, so source and syntax problems surface as
 * runtime errors with the interpreter's diagnostics. Availability comes from a
 * real script run: the configured interpreter must execute a trivial file.
 * A host without R reports the language unavailable and the API answers 501,
 * rather than pretending to run the source.</p>
 */
@Component
public class RExecutor implements CodeExecutor {

    private final NativeExecutionSandbox sandbox;

    public RExecutor(NativeExecutionSandbox sandbox) {
        this.sandbox = sandbox;
    }

    @Override
    public Language language() {
        return Language.R;
    }

    @Override
    public boolean isAvailable() {
        return sandbox.isAvailable(Language.R);
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        return sandbox.execute(request.code(), request.inputOrEmpty(), Language.R);
    }
}
