package com.example.keycloakssojwtsdemo.security;

import com.example.keycloakssojwtsdemo.user.UserProvisioningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Áp dụng cho các API dưới {@code /api/**} — xác thực bằng Bearer JWT (RS256) do Keycloak ký
 * (được Spring lấy JWKS từ issuer-uri để verify chữ ký, tương đương HybridJwtDecoder trong
 * scms-service nhưng ở demo này không cần "hybrid" vì chỉ có 1 nguồn JWT).
 *
 * <p>Chuyển realm_access.roles / resource_access.{client}.roles → {@code ROLE_*} authority,
 * giống {@code SsoJwtAuthenticationConverter}, đồng thời JIT-provision user local
 * (giống việc {@code CurrentNguoiDungResolver} tự tạo/đồng bộ QT_NGUOI_DUNG mỗi khi có JWT SSO hợp lệ).</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KeycloakJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String CLIENT_ID = "demo-client";

    private final UserProvisioningService provisioningService;

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        List<String> roles = KeycloakRoleClaims.extractRoles(jwt.getClaims(), CLIENT_ID);
        List<GrantedAuthority> authorities = roles.stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()))
                .collect(Collectors.toList());

        String username = jwt.getClaimAsString("preferred_username");
        provisioningService.provision(
                jwt.getSubject(),
                username,
                jwt.getClaimAsString("email"),
                jwt.getClaimAsString("name"),
                roles);
        log.info("[API-JWT] user={} sub={} roles={}", username, jwt.getSubject(), roles);

        return new JwtAuthenticationToken(jwt, authorities, username);
    }
}
