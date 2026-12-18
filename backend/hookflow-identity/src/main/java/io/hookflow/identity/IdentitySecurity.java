package io.hookflow.identity;

import java.util.ArrayList;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class IdentitySecurity {
    @Bean
    PasswordEncoder passwords() {
        return new Pbkdf2PasswordEncoder("", 16, 600000,
                Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, Sessions sessions, ApiKeys keys) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/identity").authenticated()
                        .requestMatchers("/api/v1/platform/**").hasAuthority("PLATFORM_ADMIN")
                        .requestMatchers("/api/v1/api-keys", "/api/v1/api-keys/**", "/api/v1/members").hasAuthority("TENANT_ADMIN")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.authenticationManagerResolver(request -> authentication -> {
                    String token = ((BearerTokenAuthenticationToken) authentication).getToken();
                    TenantPrincipal actor = token.startsWith("hf_")
                            ? keys.resolve(token).orElseThrow(Sessions::invalid) : sessions.resolve(token);
                    var authorities = new ArrayList<SimpleGrantedAuthority>();
                    authorities.add(new SimpleGrantedAuthority(actor.role()));
                    if (actor.platformAdmin()) authorities.add(new SimpleGrantedAuthority("PLATFORM_ADMIN"));
                    return UsernamePasswordAuthenticationToken.authenticated(actor, null, authorities);
                })).build();
    }
}
