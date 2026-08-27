package com.example.keycloakssojwtsdemo.security;

import java.util.*;

/**
 * Đọc roles từ claims JWT/UserInfo do Keycloak cấp — dùng chung cho cả 2 luồng:
 *  - oauth2Login (web, claims lấy từ OidcUser.getClaims())
 *  - oauth2ResourceServer (API, claims lấy từ Jwt.getClaims())
 *
 * Cấu trúc claim chuẩn của Keycloak:
 * <pre>
 * {
 *   "realm_access": { "roles": ["user", "admin", "offline_access", ...] },
 *   "resource_access": { "demo-client": { "roles": [...] } }
 * }
 * </pre>
 * Tương đương {@code SsoJwtAuthenticationConverter} trong scms-service (ở đây rút gọn,
 * chỉ lấy realm roles + resource roles của chính client, bỏ qua các role kỹ thuật mặc định
 * của Keycloak như offline_access/uma_authorization).
 */
public final class KeycloakRoleClaims {

    private static final Set<String> TECHNICAL_ROLES = Set.of(
            "offline_access", "uma_authorization", "default-roles-demo-realm");

    private KeycloakRoleClaims() {
    }

    @SuppressWarnings("unchecked")
    public static List<String> extractRoles(Map<String, Object> claims, String clientId) {
        LinkedHashSet<String> roles = new LinkedHashSet<>();

        Object realmAccess = claims.get("realm_access");
        if (realmAccess instanceof Map<?, ?> realmMap) {
            Object realmRoles = realmMap.get("roles");
            if (realmRoles instanceof Collection<?> col) {
                col.forEach(r -> roles.add(String.valueOf(r)));
            }
        }

        Object resourceAccess = claims.get("resource_access");
        if (resourceAccess instanceof Map<?, ?> resourceMap && clientId != null) {
            Object clientEntry = resourceMap.get(clientId);
            if (clientEntry instanceof Map<?, ?> clientMap) {
                Object clientRoles = clientMap.get("roles");
                if (clientRoles instanceof Collection<?> col) {
                    col.forEach(r -> roles.add(String.valueOf(r)));
                }
            }
        }

        roles.removeAll(TECHNICAL_ROLES);
        return new ArrayList<>(roles);
    }
}
