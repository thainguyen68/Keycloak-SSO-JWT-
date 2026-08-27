package com.example.keycloakssojwtsdemo.user;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * JIT (Just-In-Time) Provisioning: mỗi khi có JWT hợp lệ từ Keycloak (dù qua oauth2Login
 * ở web hay Bearer token ở REST API), tự tạo/đồng bộ user tương ứng vào bảng APP_USER local.
 *
 * <p>Đây là bản rút gọn của {@code SsoNguoiDungProvisioner} +
 * {@code NguoiDungIamSyncService} trong scms-service: KHÔNG cần user tự đăng ký trước —
 * Keycloak là "nguồn sự thật" (source of truth) về danh tính, hệ thống chỉ giữ 1 bản sao tối
 * thiểu để tra cứu/audit/join dữ liệu nghiệp vụ nội bộ.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserProvisioningService {

    private final AppUserRepository repository;

    @Transactional
    public AppUser provision(String ssoSubject, String username, String email, String fullName, List<String> roles) {
        LocalDateTime now = LocalDateTime.now();
        String rolesCsv = roles == null ? "" : String.join(",", roles);
        boolean isAdmin = roles != null && roles.contains("admin");

        AppUser user = repository.findBySsoSubject(ssoSubject).orElseGet(() -> {
            AppUser u = new AppUser();
            u.setSsoSubject(ssoSubject);
            u.setCreatedAt(now);
            u.setFirstLoginAt(now);
            log.info("[JIT] Tạo mới user local cho sub={} username={}", ssoSubject, username);
            return u;
        });

        boolean isNew = user.getId() == null;
        user.setUsername(username);
        user.setEmail(email);
        user.setFullName(fullName);
        user.setRolesCsv(rolesCsv);
        user.setAdmin(isAdmin);
        user.setLastLoginAt(now);
        user.setUpdatedAt(now);
        if (!isNew) {
            log.info("[JIT] Đồng bộ lại thông tin user local cho sub={} username={} roles={}", ssoSubject, username, rolesCsv);
        }

        return repository.save(user);
    }
}
