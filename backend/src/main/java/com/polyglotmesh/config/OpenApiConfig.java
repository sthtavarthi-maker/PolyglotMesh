package com.polyglotmesh.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Metadata for the generated OpenAPI document.
 *
 * <p>Only the public {@code /api} contract is described. Actuator endpoints stay
 * outside the document because they are operational infrastructure, not part of
 * the client API.</p>
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI polyglotMeshOpenApi() {
        return new OpenAPI().info(new Info()
                .title("PolyglotMesh API")
                .version("0.0.1-SNAPSHOT")
                .description("""
                        Multi-language code execution API.

                        Java, Python, JavaScript, C, C++, Rust, Go and R execute when their
                        runtime or toolchain is present. Ruby is recognised by GET /api/languages
                        but returns 501 until its runtime is installed. Native languages require a
                        working compiler or interpreter on the host; when it is missing,
                        GET /api/languages reports the language as unavailable. A program that
                        compiles or runs unsuccessfully is still a valid execution result:
                        POST /api/execute returns HTTP 200 and classifies the outcome in the
                        `status` field. Request-level problems use the uniform ApiError body
                        instead. No authentication scheme is currently required.
                        """));
    }
}
