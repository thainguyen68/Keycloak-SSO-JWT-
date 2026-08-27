package com.example.keycloakssojwtsdemo.security;

import com.example.keycloakssojwtsdemo.user.UserProvisioningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Luồng oauth2Login (trang web): sau khi đổi authorization code lấy được id_token/access_token
 * từ Keycloak, Spring Security gọi service này để build principal (OidcUser).
 *
 * <p>Ở đây ta chèn thêm 2 việc, tương đương phần "sau khi SSO callback thành công" trong
 * {@code SsoLoginService}/{@code CurrentNguoiDungResolver} của scms-service:
 *  1) Map realm_access.roles → authority {@code ROLE_*} để {@code @PreAuthorize}/hasRole hoạt động.
 *  2) JIT-provision user vào bảng APP_USER local.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KeycloakOidcUserService extends OidcUserService {

    private static final String CLIENT_ID = "demo-client";

    private final UserProvisioningService provisioningService;

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = super.loadUser(userRequest);

        List<String> roles = KeycloakRoleClaims.extractRoles(oidcUser.getClaims(), CLIENT_ID);
        Set<GrantedAuthority> authorities = new LinkedHashSet<>(oidcUser.getAuthorities());
        authorities.addAll(roles.stream()
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r.toUpperCase()))
                .collect(Collectors.toSet()));

        provisioningService.provision(
                oidcUser.getSubject(),
                oidcUser.getPreferredUsername(),
                oidcUser.getEmail(),
                oidcUser.getFullName(),
                roles);

        log.info("[SSO-LOGIN] user={} sub={} roles={}", oidcUser.getPreferredUsername(), oidcUser.getSubject(), roles);
        return new DefaultOidcUser(authorities, oidcUser.getIdToken(), oidcUser.getUserInfo(), "preferred_username");
    }
}
