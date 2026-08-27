-- V1: Bảng lưu user được JIT-provision từ thông tin trong JWT/claims do Keycloak cấp.
-- Tương đương QT_NGUOI_DUNG trong scms-service (SsoNguoiDungProvisioner).
CREATE TABLE app_user (
    id                NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sso_subject        VARCHAR2(200) NOT NULL,   -- claim "sub" của Keycloak — khoá định danh bất biến
    username            VARCHAR2(200) NOT NULL,   -- claim "preferred_username"
    email               VARCHAR2(255),
    full_name           VARCHAR2(255),
    roles_csv           VARCHAR2(500),            -- roles từ realm_access.roles, ghép bằng dấu phẩy — chỉ để hiển thị/audit
    is_admin            BOOLEAN DEFAULT FALSE NOT NULL,   -- Oracle 23ai native BOOLEAN (khớp Hibernate 7 OracleDialect)
    first_login_at      TIMESTAMP,
    last_login_at       TIMESTAMP,
    created_at          TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
    updated_at          TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
    CONSTRAINT uq_app_user_sso_subject UNIQUE (sso_subject)
);

CREATE INDEX idx_app_user_username ON app_user (username);
