package studio.sunnyart.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * One filter chain for the API (SEC-01): session cookie, CSRF for state-changing
 * requests (cookie {@code XSRF-TOKEN}, header {@code X-XSRF-TOKEN}), Problem Details for
 * 401 and 403, no redirects. Login is available only when dev login is enabled.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    static final String LOGIN_URL = "/api/v1/auth/login";
    static final String LOGOUT_URL = "/api/v1/auth/logout";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JsonMapper mapper,
            ObjectProvider<DevLoginSuccessHandler> devLogin) throws Exception {
        ProblemResponses problems = new ProblemResponses(mapper);

        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
                .requestMatchers("/v3/api-docs", "/v3/api-docs/**").permitAll() // disabled outside local and test
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated())
            .csrf(csrf -> csrf.spa())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(problems::unauthorized)
                .accessDeniedHandler(problems::forbidden))
            .httpBasic(AbstractHttpConfigurer::disable)
            .requestCache(cache -> cache.disable())
            .logout(logout -> logout
                .logoutUrl(LOGOUT_URL)
                .logoutSuccessHandler((request, response, auth) ->
                        response.setStatus(HttpServletResponse.SC_NO_CONTENT)));

        DevLoginSuccessHandler successHandler = devLogin.getIfAvailable();
        if (successHandler != null) {
            http.formLogin(form -> form
                .loginPage(LOGIN_URL) // also the processing URL; disables the generated login page
                .successHandler(successHandler)
                .failureHandler(problems::loginFailed)
                .permitAll());
        } else {
            http.formLogin(AbstractHttpConfigurer::disable);
        }
        return http.build();
    }
}
