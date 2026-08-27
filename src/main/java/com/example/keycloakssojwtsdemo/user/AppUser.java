package com.example.keycloakssojwtsdemo.user;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * User được JIT-provision từ claims trong JWT do Keycloak cấp.
 * Tương đương thực thể {@code NguoiDung} (bảng QT_NGUOI_DUNG) trong scms-service.
 */
@Entity
@Table(name = "APP_USER")
@Data
@NoArgsConstructor
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID")
    private Long id;

    /** claim "sub" — định danh bất biến của user bên Keycloak, dùng làm khoá tra cứu chính. */
    @Column(name = "SSO_SUBJECT", nullable = false, unique = true, length = 200)
    private String ssoSubject;

    @Column(name = "USERNAME", nullable = false, length = 200)
    private String username;

    @Column(name = "EMAIL", length = 255)
    private String email;

    @Column(name = "FULL_NAME", length = 255)
    private String fullName;

    @Column(name = "ROLES_CSV", length = 500)
    private String rolesCsv;

    @Column(name = "IS_ADMIN", nullable = false)
    private Boolean admin = false;

    @Column(name = "FIRST_LOGIN_AT")
    private LocalDateTime firstLoginAt;

    @Column(name = "LAST_LOGIN_AT")
    private LocalDateTime lastLoginAt;

    @Column(name = "CREATED_AT", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "UPDATED_AT", nullable = false)
    private LocalDateTime updatedAt;
}
