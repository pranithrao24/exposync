package com.exposync.security;

import com.exposync.auth.AuthService;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import com.exposync.auth.GoogleOAuthEnabledCondition;
import com.exposync.auth.GoogleOAuthFailureHandler;
import com.exposync.auth.GoogleOAuthSuccessHandler;
import com.exposync.auth.GoogleOidcUserService;

@Configuration
public class SecurityConfiguration {
    @Bean
    @Order(1)
    @Profile("mysql & !provision-admin")
    @Conditional(GoogleOAuthEnabledCondition.class)
    SecurityFilterChain googleOAuthSecurity(HttpSecurity http,
                                            ClientRegistrationRepository registrations,
                                            OAuth2AuthorizationRequestResolver authorizationRequestResolver,
                                            GoogleOidcUserService oidcUserService,
                                            GoogleOAuthSuccessHandler successHandler,
                                            GoogleOAuthFailureHandler failureHandler) throws Exception {
        http.setSharedObject(ClientRegistrationRepository.class, registrations);
        http.securityMatcher("/api/v1/oauth2/authorization/**", "/api/v1/login/oauth2/code/**")
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(config -> config.securityContextRepository(new NullSecurityContextRepository()))
                .authorizeHttpRequests(rules -> rules.anyRequest().permitAll())
                .oauth2Login(login -> login
                        .authorizationEndpoint(endpoint -> endpoint
                                .baseUri("/api/v1/oauth2/authorization")
                                .authorizationRequestResolver(authorizationRequestResolver))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri("/api/v1/login/oauth2/code/*"))
                        .userInfoEndpoint(endpoint -> endpoint.oidcUserService(oidcUserService))
                        .successHandler(successHandler)
                        .failureHandler(failureHandler));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    @Profile("!provision-admin")
    SecurityFilterChain apiSecurity(HttpSecurity http, ObjectProvider<AccessTokens> jwtKeys,
                                    ObjectProvider<AuthService> authentication) throws Exception {
        http.cors(Customizer.withDefaults())
                // No Spring session or cookie authentication. AuthController explicitly gates cookie POSTs.
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(config -> config
                        .authenticationEntryPoint((request, response, error) -> response.setStatus(401))
                        .accessDeniedHandler((request, response, error) -> response.setStatus(403)))
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/health", "/api/v1/health/db",
                                "/api/v1/auth/colleges", "/api/v1/auth/google/status", "/api/v1/auth/application",
                                "/api/v1/public/certificates/verify",
                                "/api/v1/public/passport", "/api/v1/public/passport/pdf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register/*", "/api/v1/auth/login",
                                "/api/v1/auth/refresh", "/api/v1/auth/logout",
                                "/api/v1/auth/email/verify", "/api/v1/auth/email/resend",
                                "/api/v1/auth/faculty-invitations/accept",
                                "/api/v1/auth/industry-invitations/accept",
                                "/api/v1/auth/application/login", "/api/v1/auth/application/submit",
                                "/api/v1/auth/application/logout",
                                "/api/v1/auth/google/login/start", "/api/v1/auth/google/register/start").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/google/link/start").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/payments/webhooks/razorpay").permitAll()
                        .requestMatchers("/api/v1/oauth2/authorization/**", "/api/v1/login/oauth2/code/**").permitAll()
                        .requestMatchers("/api/v1/portals/student", "/api/v1/student/**").hasRole("STUDENT")
                        .requestMatchers("/api/v1/portals/college").hasAnyRole("COLLEGE_ADMIN", "FACULTY_COORDINATOR")
                        .requestMatchers("/api/v1/portals/industry").hasAnyRole("INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR")
                        .requestMatchers("/api/v1/portals/admin", "/api/v1/admin/**", "/api/v1/verification/organizations/**").hasRole("PLATFORM_ADMIN")
                        .requestMatchers("/api/v1/college/**").hasAnyRole("COLLEGE_ADMIN", "FACULTY_COORDINATOR")
                        .requestMatchers("/api/v1/industry/**").hasAnyRole("INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR")
                        .requestMatchers("/api/v1/verification/students/**").hasAnyRole("COLLEGE_ADMIN", "FACULTY_COORDINATOR")
                        .requestMatchers("/api/v1/notifications/**").authenticated()
                        .requestMatchers("/api/v1/messages/conversations/**")
                                .hasAnyRole("STUDENT", "COLLEGE_ADMIN", "FACULTY_COORDINATOR",
                                        "INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/opportunities/*/reviews", "/api/v1/industries/*/rating-summary")
                                .hasAnyRole("STUDENT", "COLLEGE_ADMIN", "FACULTY_COORDINATOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()
                        .anyRequest().denyAll());
        AccessTokens keys = jwtKeys.getIfAvailable();
        if (keys != null) {
            http.oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.decoder(keys.decoder())
                    .jwtAuthenticationConverter(token -> authenticate(token, authentication.getObject()))));
        }
        return http.build();
    }

    private JwtAuthenticationToken authenticate(Jwt token, AuthService auth) {
        var account = auth.accessAccount(token.getSubject(), token.getClaimAsString("sid"))
                .orElseThrow(() -> new InvalidBearerTokenException("Inactive session"));
        var authorities = account.roles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        return new JwtAuthenticationToken(token, authorities, token.getSubject());
    }
}
