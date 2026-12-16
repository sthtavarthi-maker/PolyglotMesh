package com.polyglotmesh.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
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
                        instead.

                        Authentication is required for POST /api/execute and GET /api/auth/me,
                        and for every program-management endpoint under /api/programs. Saved
                        programs belong only to the authenticated account; each caller sees
                        only its own programs, newest first. Browser clients receive a
                        short-lived JWT in an HttpOnly, SameSite=Lax cookie from
                        /api/auth/register or /api/auth/login. Non-browser clients can send the
                        token returned by those endpoints as `Authorization: Bearer <token>`.
                        Registration and login are public; health, language discovery and the
                        API documentation are public too.
                        """))
                .components(new Components().addSecuritySchemes(
                        "bearerAuth",
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Token returned by /api/auth/login or /api/auth/register")));
    }
}
