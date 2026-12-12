package com.polyglotmesh.executor;

import com.polyglotmesh.dto.ExecutionRequest;
import com.polyglotmesh.model.ExecutionResult;
import com.polyglotmesh.model.Language;
import com.polyglotmesh.runtime.NativeExecutionSandbox;
import org.springframework.stereotype.Component;

/**
 * C++ adapter backed by a native compiler.
 *
 * <p>Part of the compiler check is compiling a trivial program, which catches
 * the common Windows failure mode where {@code g++.exe} starts but cannot load
 * its own DLLs or find its internal {@code cc1plus} stage.</p>
 */
@Component
public class CppExecutor implements CodeExecutor {

    private final NativeExecutionSandbox sandbox;

    public CppExecutor(NativeExecutionSandbox sandbox) {
        this.sandbox = sandbox;
    }

    @Override
    public Language language() {
        return Language.CPP;
    }

    @Override
    public boolean isAvailable() {
        return sandbox.isAvailable(Language.CPP);
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        return sandbox.execute(request.code(), request.inputOrEmpty(), Language.CPP);
    }
}
