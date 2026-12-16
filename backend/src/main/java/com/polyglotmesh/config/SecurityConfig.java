package com.polyglotmesh.config;

import com.polyglotmesh.security.JwtAuthenticationFilter;
import com.polyglotmesh.security.RestAccessDeniedHandler;
import com.polyglotmesh.security.RestAuthenticationEntryPoint;
import com.polyglotmesh.service.JwtService;
import com.polyglotmesh.service.UserStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * API security policy.
 *
 * <p>Read-only discovery, health, authentication entry points and API
 * documentation stay public. Executing code and reading the current account
 * require a valid JWT. The session is stateless: the token in the HttpOnly
 * cookie (or the Bearer header) is the whole session.</p>
 *
 * <p>CSRF protection is disabled because the API is stateless and the cookie is
 * {@code SameSite=Lax}; browsers therefore do not attach it to cross-site
 * POST/PUT requests. This is documented as a deliberate trade-off in
 * {@code docs/SECURITY.md}. If a deployment ever accepts cookies cross-site,
 * CSRF tokens must be added.</p>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_API_PATHS = {
        "/api/health",
        "/api/languages",
        "/api/auth/register",
        "/api/auth/login",
        "/api/auth/logout"
    };

    private static final String[] PROTECTED_API_PATHS = {
        "/api/execute",
        "/api/auth/me",
        "/api/programs",
        "/api/programs/**"
    };

    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;

    public SecurityConfig(
            RestAuthenticationEntryPoint authenticationEntryPoint,
            RestAccessDeniedHandler accessDeniedHandler) {
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(
            JwtService jwtService, UserStore users) {
        return new JwtAuthenticationFilter(jwtService, users);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        // BCrypt with the standard cost factor. Hashing happens off the request
        // path only during registration/login, so 10 is a reasonable default.
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PROTECTED_API_PATHS).authenticated()
                        .requestMatchers(PUBLIC_API_PATHS).permitAll()
                        // Health, info and metrics actuator endpoints plus the
                        // OpenAPI document and Swagger UI keep their previous
                        // public behaviour; other API paths return 404 rather
                        // than a misleading 401.
                        .requestMatchers("/actuator/**", "/v3/api-docs/**",
                                "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .anyRequest().permitAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(
                        jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable);
        return http.build();
    }
}
