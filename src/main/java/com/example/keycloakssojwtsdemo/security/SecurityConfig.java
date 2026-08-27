package com.example.keycloakssojwtsdemo.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.resource.OAuth2ResourceServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;

/**
 * 2 SecurityFilterChain tách biệt, giống cách scms-service phân luồng trong {@code SecurityConfig}:
 *
 * <ol>
 *   <li><b>apiFilterChain</b> ({@code /api/**}) — stateless, xác thực bằng Bearer JWT (RS256)
 *       do Keycloak ký (oauth2ResourceServer). Dùng cho client là app khác/Postman/curl.</li>
 *   <li><b>webFilterChain</b> (còn lại) — có session, dùng oauth2Login() để redirect người
 *       dùng qua trang login của Keycloak (Authorization Code flow) rồi callback về app.</li>
 * </ol>
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final KeycloakJwtAuthenticationConverter jwtAuthenticationConverter;
    private final KeycloakOidcUserService oidcUserService;
    private final ClientRegistrationRepository clientRegistrationRepository;

    @Value("${app.post-logout-redirect-uri:{baseUrl}/}")
    private String postLogoutRedirectUri;

    /**
     * Single Logout (RP-Initiated Logout): khi bấm "Đăng xuất", KHÔNG chỉ xoá session của app
     * mà còn tự redirect sang Keycloak's {@code end_session_endpoint} kèm {@code id_token_hint}
     * (lấy từ OidcUser hiện tại) — nhờ có id_token_hint, Keycloak xoá SSO session NGAY, KHÔNG
     * hiện trang xác nhận "Do you want to log out?" (trang đó chỉ xuất hiện khi thiếu
     * id_token_hint). Nếu chỉ muốn xoá session app (giữ SSO session Keycloak để demo hành vi SSO
     * — xem README mục 2.4), có thể tạm bỏ handler này và dùng lại {@code logoutSuccessUrl("/")}.
     */
    @Bean
    public LogoutSuccessHandler oidcLogoutSuccessHandler() {
        var handler = new OidcClientInitiatedLogoutSuccessHandler(clientRegistrationRepository);
        handler.setPostLogoutRedirectUri(postLogoutRedirectUri);
        return handler;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/api/**")
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/admin-only").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer((OAuth2ResourceServerConfigurer<HttpSecurity> rs) -> rs
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain webFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/error", "/webjars/**", "/css/**",
                                "/.well-known/**", "/api-demo", "/api-demo/**").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2Login(oauth2 -> oauth2
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUserService)))
                .logout(logout -> logout
                        .logoutSuccessHandler(oidcLogoutSuccessHandler())
                        .permitAll());
        return http.build();
    }
}
