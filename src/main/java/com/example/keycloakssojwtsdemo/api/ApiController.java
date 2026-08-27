package com.example.keycloakssojwtsdemo.api;

import com.example.keycloakssojwtsdemo.security.KeycloakRoleClaims;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * REST API demo — xác thực bằng Bearer JWT (RS256) do Keycloak ký, KHÔNG dùng session/cookie.
 * Cách lấy access_token để test: xem README (Direct Access Grants / Postman / curl).
 */
@RestController
@RequestMapping("/api")
public class ApiController {

    /** Bất kỳ user đã đăng nhập hợp lệ (JWT còn hạn, chữ ký đúng) đều gọi được. */
    @GetMapping("/whoami")
    public Map<String, Object> whoami(JwtAuthenticationToken auth) {
        var jwt = auth.getToken();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("subject", jwt.getSubject());
        result.put("username", jwt.getClaimAsString("preferred_username"));
        result.put("email", jwt.getClaimAsString("email"));
        result.put("roles", KeycloakRoleClaims.extractRoles(jwt.getClaims(), "demo-client"));
        result.put("authorities", auth.getAuthorities().stream().map(Object::toString).toList());
        result.put("issuer", jwt.getClaimAsString("iss"));
        result.put("expiresAt", jwt.getExpiresAt());
        return result;
    }

    /** Chỉ user có role "admin" (realm role) mới gọi được — 403 nếu không đủ quyền. */
    @GetMapping("/admin-only")
    public Map<String, Object> adminOnly(JwtAuthenticationToken auth) {
        return Map.of(
                "message", "Chào " + auth.getToken().getClaimAsString("preferred_username") + ", bạn có quyền ADMIN.",
                "authorities", auth.getAuthorities().stream().map(Object::toString).toList());
    }
}
