package com.polyglotmesh.executor;

import com.polyglotmesh.dto.ExecutionRequest;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.Language;
import com.polyglotmesh.runtime.NativeExecutionSandbox;
import org.springframework.stereotype.Component;

/**
 * Go adapter backed by the {@code go} command.
 *
 * <p>Availability comes from a real build check: the configured Go installation
 * must compile and link a trivial program with a private module-free build
 * cache. An incomplete installation reports Go as unavailable and the API
 * answers 501, rather than pretending to run the source.</p>
 */
@Component
public class GoExecutor implements CodeExecutor {

    private final NativeExecutionSandbox sandbox;

    public GoExecutor(NativeExecutionSandbox sandbox) {
        this.sandbox = sandbox;
    }

    @Override
    public Language language() {
        return Language.GO;
    }

    @Override
    public boolean isAvailable() {
        return sandbox.isAvailable(Language.GO);
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        return sandbox.execute(request.code(), request.inputOrEmpty(), Language.GO);
    }
}
