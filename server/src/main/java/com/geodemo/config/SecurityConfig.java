package com.geodemo.config;

import com.geodemo.repo.AccountRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(AccountRepository accounts) {
        return username -> accounts.findByUsername(username)
                .map(account -> User.withUsername(account.username).password(account.passwordHash)
                        .roles(account.role.name()).build())
                .orElseThrow(() -> new UsernameNotFoundException("账号或密码错误"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/health", "/api/session/csrf", "/api/session/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/brands", "/api/tasks", "/api/topics").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/tasks/*/draft", "/api/rewrite/*/draft").hasRole("EDITOR")
                        .requestMatchers("/api/orders", "/api/orders/**").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.DELETE, "/api/demo-samples").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/strategy/**", "/api/collect", "/api/field", "/api/lab", "/api/rewrite", "/api/rewrite/*/stop", "/api/optimization", "/api/optimization/*/stop", "/api/optimization/*/repeat").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/reindex").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.PUT, "/api/questions").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/articles/*/review").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/articles").hasRole("EDITOR")
                        // Owner checks for operator-created research drafts are also enforced under the row lock.
                        .requestMatchers(HttpMethod.POST, "/api/articles/*/submit", "/api/studio/*/draft",
                                "/api/articles/*/revise", "/api/articles/*/check", "/api/articles/*/withdraw").hasAnyRole("EDITOR", "OPERATOR")
                        .requestMatchers(HttpMethod.PUT, "/api/articles").hasAnyRole("EDITOR", "OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/engines/*/key", "/api/engines/*/verify").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.DELETE, "/api/engines/*/key").hasRole("OPERATOR")
                        .requestMatchers("/api", "/api/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, exception) ->
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .requestCache(cache -> cache.disable())
                .formLogin(form -> form.loginProcessingUrl("/api/session/login")
                        .successHandler((request, response, auth) -> response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((request, response, error) -> response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .logout(logout -> logout.logoutUrl("/api/session/logout")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .build();
    }
}
