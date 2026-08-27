package com.example.keycloakssojwtsdemo.user;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Đọc user hiện tại từ {@code SecurityContextHolder} — tương đương
 * {@code CurrentNguoiDungResolver}/{@code SecurityUtils} trong scms-service, nhưng gộp gọn lại
 * vì demo chỉ có 1 nguồn định danh (Keycloak), không cần phân biệt local JWT vs SSO JWT.
 *
 * <p>Hỗ trợ cả 2 kiểu principal: {@link OidcUser} (đăng nhập qua trang web) và
 * {@link JwtAuthenticationToken} (gọi REST API bằng Bearer token).</p>
 */
@Service
@RequiredArgsConstructor
public class CurrentUserService {

    private final AppUserRepository repository;

    public Optional<AppUser> getCurrentAppUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return Optional.empty();
        }
        String sub = extractSubject(auth);
        if (sub == null) {
            return Optional.empty();
        }
        return repository.findBySsoSubject(sub);
    }

    public List<String> getCurrentRoles() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return List.of();
        }
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    private String extractSubject(Authentication auth) {
        Object principal = auth.getPrincipal();
        if (principal instanceof OidcUser oidcUser) {
            return oidcUser.getSubject();
        }
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            return jwtAuth.getToken().getSubject();
        }
        return null;
    }
}
