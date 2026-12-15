package com.example.personal_management_app.core.config;

import com.example.personal_management_app.core.security.BearerIdentityFilter;
import com.example.personal_management_app.core.security.MaintenanceModeFilter;
import com.example.personal_management_app.core.security.MaintenanceStateProvider;
import com.example.personal_management_app.core.security.UserAuthorityLookup;
import com.example.personal_management_app.core.services.JwtService;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtService tokens,
            ObjectProvider<UserAuthorityLookup> authorityLookupProvider,
            ObjectProvider<MaintenanceStateProvider> maintenanceStateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        http
                .addFilterBefore(
                        new BearerIdentityFilter(tokens, authorityLookupProvider.getIfAvailable()),
                        AnonymousAuthenticationFilter.class)
                .addFilterAfter(
                        new MaintenanceModeFilter(
                                maintenanceStateProvider.getIfAvailable(),
                                objectMapperProvider.getIfAvailable()),
                        BearerIdentityFilter.class)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/system/maintenance").permitAll()
                        .requestMatchers(
                                "/auth/login",
                                "/auth/register",
                                "/auth/firebase",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html")
                        .permitAll()
                        .anyRequest().authenticated());
        return http.build();
    }
}
