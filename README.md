# Keycloak SSO / JWT Demo

Project demo minh hoạ luồng **SSO + JWT với Keycloak** trong Spring Boot, được thiết kế lại
(rút gọn) theo đúng kiến trúc SSO đang dùng trong `scms-service` (xem `LUONG-SSO.md` ở project
gốc). Database dùng Oracle chạy local qua Docker.

## 0. Keycloak là gì? Tác dụng chính

**Keycloak** là 1 phần mềm **Identity Provider (IdP)** — tác dụng chính: **quản lý việc xác thực
(authentication) và cấp token tập trung**, để app (Spring Boot demo này) không cần tự viết logic
đăng nhập/lưu password. Cụ thể Keycloak làm 3 việc:

1. **Lưu & xác thực username/password** — Keycloak là nơi **duy nhất** biết password thật của user
   (`demo-user`/`demo123`,...). App **không bao giờ** thấy hay lưu password — chỉ redirect user
   sang Keycloak để nhập (luồng 2.1), hoặc gửi hộ password lên Keycloak để đổi lấy token (luồng
   2.2), rồi nhận lại kết quả.
2. **Cấp JWT (token) đã ký** — sau khi xác thực đúng, Keycloak phát ra `access_token`/`id_token`
   (JWT ký RS256) chứa thông tin user (username, email, roles...). App chỉ cần verify chữ ký (bằng
   public key lấy từ Keycloak, có cache) để biết token đáng tin, **không cần hỏi lại** Keycloak mỗi
   request (xem mục 2.2, bước 4-6).
3. **SSO — Single Sign-On** — nếu có **nhiều app** cùng trỏ về 1 Keycloak, user chỉ cần đăng nhập
   **1 lần**, sang app khác sẽ **tự động vào luôn** — vì Keycloak nhớ phiên đăng nhập (SSO session)
   dùng chung cho mọi app tin tưởng nó (xem mục 2.4).

Nói ngắn: **Keycloak thay thế phần "đăng nhập" của mọi app** — app chỉ cần tin vào JWT do Keycloak
ký, không cần tự làm màn hình login, tự lưu password, tự hash, tự "quên mật khẩu"... Đây đúng là
vai trò IAM/SSO mà `scms-service` (project gốc) cũng đang dùng (Viettel IAM/Keycloak thật), demo
này chỉ dựng 1 Keycloak riêng để thấy rõ luồng chạy.

### `keycloak/realm-export.json` dùng để làm gì?

File này chứa **cấu hình sẵn** (realm, role, user, client) để Keycloak **tự tạo** khi container
khởi động lần đầu (nhờ cờ `command: ["start-dev", "--import-realm"]` trong `docker-compose.yml`),
thay vì phải tự tay vào Admin Console (`http://localhost:8180`, `admin`/`admin`) làm từng bước:

1. Tạo realm `demo-realm` (Admin Console: đổi realm ở góc trên-trái → "Create realm").
2. Tạo 2 role `user`, `admin` ("Realm roles" → "Create role").
3. Tạo 2 user `demo-user`/`demo-admin`, set password `demo123` (tắt "Temporary"), gán role tương
   ứng ("Users" → "Create user" → tab "Credentials"/"Role mapping").
4. Tạo client `demo-client`, set secret `demo-client-secret`, khai `Valid redirect URIs`
   (`http://localhost:8081/login/oauth2/code/keycloak`), `Web origins`, bật "Standard flow" +
   "Direct access grants" ("Clients" → "Create client").

→ `realm-export.json` giúp **setup lại từ đầu chỉ trong vài giây, tự động, lặp lại được** (ví dụ
sau `docker compose down` rồi `up` lại) — không phụ thuộc vào việc nhớ đúng chục bước tay ở trên.

## 1. Kiến trúc demo

Có **2 SecurityFilterChain** tách biệt trong `SecurityConfig`:

| Chain | Áp dụng | Cơ chế | Tương đương trong `scms-service` |
|---|---|---|---|
| `apiFilterChain` | `/api/**` | `oauth2ResourceServer` (Bearer JWT, stateless) | `HybridJwtDecoder` + `SsoJwtAuthenticationConverter` |
| `webFilterChain` | còn lại | `oauth2Login` (Authorization Code, session) | `AuthController#ssoLogin/ssoCallback` + `SsoLoginService` |

Điểm khác biệt chính so với `scms-service`: demo dùng thẳng cơ chế `oauth2Login()`/
`oauth2ResourceServer()` có sẵn của Spring Security (khai báo qua `application.yml`), thay vì tự
viết proxy gọi API IAM như `SsoLoginService`/`IamProxyService`. Bản chất luồng OAuth2
Authorization Code + JWT là giống nhau.

## 2. Sơ đồ luồng chi tiết

### 2.1. Luồng Web — SSO (Authorization Code + session)

```mermaid
sequenceDiagram
    autonumber
    actor U as User (Browser)
    participant W as App - webFilterChain (:8081)
    participant KC as Keycloak (:8180)
    participant DB as Oracle - APP_USER

    U->>W: GET /
    U->>W: Click "Đăng nhập bằng Keycloak"
    W->>U: 302 Redirect /oauth2/authorization/keycloak
    U->>KC: GET /oauth2/authorization/keycloak
    KC->>U: 302 Redirect trang login Keycloak
    U->>KC: Nhập username/password (demo-user hoặc demo-admin)
    KC->>U: 302 Redirect /login/oauth2/code/keycloak?code=...
    U->>W: GET /login/oauth2/code/keycloak?code=...
    W->>KC: POST /token (đổi code -> id_token + access_token)
    KC-->>W: id_token, access_token, refresh_token
    W->>KC: GET /userinfo (KeycloakOidcUserService lấy claims)
    KC-->>W: claims (sub, preferred_username, realm_access.roles,...)
    W->>DB: UPSERT APP_USER (JIT - UserProvisioningService)
    DB-->>W: OK (id, is_admin,...)
    W->>U: Set-Cookie session, 302 Redirect /
    U->>W: GET /profile (đã có session)
    W->>U: 200 - hiển thị claims + roles + APP_USER
```

**Giải thích chi tiết từng bước:**

1. **`GET /`** — User mở trang chủ. Route này nằm trong `webFilterChain`, được `permitAll()` nên
   xem được kể cả khi chưa đăng nhập (`SecurityConfig#webFilterChain`).
2. **Click "Đăng nhập bằng Keycloak"** — Link trong `index.html` trỏ tới
   `/oauth2/authorization/keycloak` — đây là endpoint **có sẵn** của Spring Security
   (`oauth2Login()`), không phải controller tự viết.
3. **App redirect 302** — Spring Security tự sinh `state` + `nonce` (chống CSRF/replay cho OAuth2),
   lưu tạm vào session, rồi trả `302` sang Keycloak.
4. **`GET /oauth2/authorization/keycloak`** — Browser đi theo redirect tới Keycloak, kèm
   `client_id=demo-client`, `redirect_uri`, `scope=openid profile email`, `state`, ...
5. **Keycloak redirect sang trang login** — vì Keycloak chưa có session cho browser này (`sslRequired: none`
   trong realm, vì demo chạy HTTP local).
6. **User nhập username/password** — `demo-user`/`demo123` hoặc `demo-admin`/`demo123` (khai báo
   sẵn trong `keycloak/realm-export.json`). Keycloak tự xác thực, **App không hề thấy password**.
7. **Keycloak redirect về `redirect_uri`** — kèm **authorization `code`** (chuỗi ngắn hạn, dùng 1
   lần) + `state` (để App verify khớp với bước 3, chống CSRF).
8. **`GET /login/oauth2/code/keycloak?code=...`** — Đây là `redirect-uri` đã khai báo trong
   `application.yml` (`{baseUrl}/login/oauth2/code/{registrationId}`) và phải khớp **chính xác**
   với `redirectUris` khai báo bên Keycloak client, nếu không sẽ bị lỗi `invalid redirect_uri`.
9. **App đổi `code` lấy token** — `OAuth2AuthorizationCodeGrantFilter` (nội bộ Spring Security)
   gọi `POST /realms/demo-realm/protocol/openid-connect/token` với `code` + `client_secret` — bước
   này chạy **server-to-server** (App ↔ Keycloak), browser không tham gia và không thấy được token.
10. **Keycloak trả token** — gồm `id_token` (JWT chứa identity, dùng để hiển thị), `access_token`
    (JWT dùng để gọi API), `refresh_token` (dùng làm mới access_token khi hết hạn).
11. **App gọi `/userinfo`** — `KeycloakOidcUserService` (custom, override
    `OidcUserService` mặc định) gọi tiếp `userinfo` endpoint để lấy đầy đủ claims + roles.
12. **Keycloak trả claims** — gồm `sub` (id bất biến), `preferred_username`, `email`,
    `realm_access.roles` (`["user"]` hoặc `["user","admin"]`).
13. **JIT Provisioning** — `KeycloakOidcUserService` gọi `UserProvisioningService.provision(...)`
    → tìm theo `sso_subject`, tạo mới nếu chưa có, hoặc cập nhật `username/email/roles/lastLoginAt`
    nếu đã có (upsert).
14. **Oracle trả kết quả** — bản ghi `APP_USER` (id, `is_admin`,...) được set vào `Authentication`
    hiện tại của Spring Security để dùng cho các request tiếp theo trong session.
15. **App set session + redirect `/`** — Spring Security tạo `SecurityContext` gắn với session
    cookie (`JSESSIONID`), redirect người dùng về trang chủ, giờ đã ở trạng thái đăng nhập.
16. **`GET /profile`** — `WebController#profile` đọc `Authentication` từ `SecurityContextHolder`
    (qua `CurrentUserService`) để hiển thị claims JWT, roles và bản ghi `APP_USER` vừa được lưu.

### 2.2. Luồng API — Bearer JWT (Resource Server, stateless)

```mermaid
sequenceDiagram
    autonumber
    actor C as REST Client (curl/Postman)
    participant KC as Keycloak (:8180)
    participant A as App - apiFilterChain (:8081/api/**)
    participant DB as Oracle - APP_USER

    C->>KC: POST /realms/demo-realm/protocol/openid-connect/token<br/>(grant_type=password, chỉ dùng để demo/test)
    KC-->>C: access_token (JWT RS256)
    C->>A: GET /api/whoami<br/>Authorization: Bearer access_token
    A->>KC: GET /realms/demo-realm/protocol/openid-connect/certs (JWKS, có cache)
    KC-->>A: public key (kid)
    A->>A: Verify chữ ký + exp/iss (oauth2ResourceServer)
    A->>A: KeycloakJwtAuthenticationConverter -> map roles -> ROLE_*
    A->>DB: UPSERT APP_USER (JIT - UserProvisioningService)
    DB-->>A: OK
    A-->>C: 200 - {subject, username, roles, authorities}
    C->>A: GET /api/admin-only (Bearer token của demo-user)
    A-->>C: 403 Forbidden (thiếu ROLE_ADMIN)
```

**Giải thích chi tiết từng bước:**

1. **Client lấy token bằng Direct Access Grant** (`grant_type=password`) — gửi thẳng
   `username`/`password` + `client_id`/`client_secret` tới Keycloak, **không qua browser**, không
   có `code`/`state` như luồng web. Chỉ hợp lý khi dùng để **demo/test hoặc M2M nội bộ tin cậy**;
   client thật (SPA/mobile) production nên dùng Authorization Code + PKCE.
2. **Keycloak trả `access_token`** — JWT ký bằng **RS256** (khác `id_token` ở luồng web tuy cùng
   định dạng), thời hạn ngắn (`accessTokenLifespan: 300` giây = 5 phút, khai trong
   `realm-export.json`).
3. **Client gọi API kèm Bearer token** — header `Authorization: Bearer <access_token>`, route
   `/api/**` thuộc `apiFilterChain` (`SecurityConfig`), có `sessionCreationPolicy(STATELESS)` —
   **không** tạo session/cookie, mỗi request tự đứng độc lập, phải kèm token mỗi lần gọi.
4. **App lấy JWKS (public key) từ Keycloak** — endpoint `/certs` trả về bộ khoá công khai (theo
   `kid` trong header JWT) mà Keycloak dùng để **ký** token. Spring Boot tự động lấy qua
   `issuer-uri` khai trong `application.yml` (`spring.security.oauth2.resourceserver.jwt.issuer-uri`)
   và **cache lại** — không gọi `/certs` mỗi request, chỉ gọi lại khi `kid` lạ hoặc cache hết hạn.
5. **Keycloak trả public key tương ứng `kid`** — dùng để verify chữ ký JWT mà **không cần** hỏi lại
   Keycloak xem token còn hợp lệ hay không (đặc trưng của JWT tự chứa/self-contained, khác hẳn
   session ID phải tra server mỗi lần).
6. **App tự verify JWT (local, không gọi network)** — kiểm tra chữ ký khớp public key, `exp` (chưa
   hết hạn), `iss` (issuer khớp với `issuer-uri` cấu hình) — nếu bất kỳ điều kiện nào sai sẽ trả
   `401 invalid_token` ngay, không tới được controller.
7. **Map roles → authorities** — `KeycloakJwtAuthenticationConverter` đọc claim
   `realm_access.roles` (dùng chung logic với `KeycloakRoleClaims`), convert `"admin"` →
   `ROLE_ADMIN`, `"user"` → `ROLE_USER`, gắn vào `Authentication` cho request hiện tại.
8. **JIT Provisioning** — cũng gọi `UserProvisioningService.provision(...)` giống luồng web, upsert
   `APP_USER` theo `sso_subject` — nghĩa là **mỗi lần gọi API** (không chỉ lần đăng nhập đầu) đều
   cập nhật lại `last_login_at`.
9. **Oracle xác nhận lưu thành công.**
10. **App trả `200 OK`** kèm JSON `{subject, username, roles, authorities}` — nội dung do
    `ApiController#whoami` build từ `Authentication` (đã có `authorities` map ở bước 7).
11. **Gọi lại với token của `demo-user` vào `/api/admin-only`** — route này bị chặn bởi
    `.requestMatchers("/api/admin-only").hasRole("ADMIN")` trong `apiFilterChain`.
12. **Trả `403 Forbidden`** — vì `demo-user` chỉ có `ROLE_USER`, thiếu `ROLE_ADMIN`. Đây là ví dụ
    minh chứng phân quyền hoạt động đúng theo role lấy trực tiếp từ JWT, **không** phụ thuộc vào dữ
    liệu trong `APP_USER` (bảng `APP_USER` chỉ để audit/tra cứu, không phải nguồn phân quyền).

> Cả 2 luồng đều gọi chung `UserProvisioningService.provision()` — khác biệt duy nhất là *nơi lấy
> claims*: luồng web lấy qua `userinfo`/ID token (`KeycloakOidcUserService`), luồng API lấy trực
> tiếp từ access token đã verify (`KeycloakJwtAuthenticationConverter`).

### 2.3. Chọn luồng để test ngay trên UI (`/` vs `/api-demo`)

Trang chủ (`http://localhost:8081/`) khi chưa đăng nhập hiển thị **2 lựa chọn tách biệt**, tương
ứng đúng 2 luồng ở mục 2.1 và 2.2 — không cần dùng `curl`/Postman mới test được luồng API:

| Lựa chọn trên UI | Luồng | Có redirect sang Keycloak? | Có session/cookie? |
|---|---|---|---|
| **① "Đăng nhập bằng Keycloak"** (`/oauth2/authorization/keycloak`) | 2.1 — Web SSO | Có — browser bị đưa sang trang login của Keycloak | Có — `JSESSIONID` |
| **② "Test đăng nhập API"** (`/api-demo`) | 2.2 — API Bearer JWT | Không — nhập username/password ngay trên 1 trang của app | Không — mỗi request tự mang JWT |

Trang `/api-demo` (`ApiDemoController`) minh hoạ **Direct Access Grant** ngay trên UI: submit
form → app tự gọi Keycloak token endpoint (`grant_type=password`) lấy `access_token` → app tự gọi
tiếp `/api/whoami` và `/api/admin-only` kèm `Authorization: Bearer <access_token>` → hiển thị kết
quả JSON ngay trên trang. Về bản chất **vẫn đúng luồng 2.2 y như dùng curl** — chỉ khác là app tự
đóng vai "REST client" thay vì bạn gõ curl tay; hữu ích để **so sánh trực quan** sự khác biệt giữa
2 luồng (có/không session, có/không redirect) mà không cần rời khỏi trình duyệt.

> ⚠️ Đây **không phải** "tài khoản đăng nhập local riêng của app" — username/password nhập ở
> `/api-demo` vẫn là user Keycloak (`demo-user`/`demo-admin`), chỉ khác **cách lấy token** (password
> grant trực tiếp, không qua Authorization Code + redirect). Password grant chỉ nên dùng để demo/
> test, không dùng cho client production thật (xem cảnh báo ở mục 2.2, bước 1).

### 2.4. Logout & bản chất "SSO session" — dễ hiểu nhầm nhất

Đây là phần **hay bị hiểu sai**: nhiều người nghĩ SSO nghĩa là "giữ session để lần sau đăng nhập
lại không cần gõ password". Thực ra có **2 session hoàn toàn tách biệt**, và SSO đúng nghĩa là
**1 lần đăng nhập tại Keycloak dùng được cho nhiều app**, không phải cơ chế "nhớ mật khẩu" của
riêng 1 app:

| Session | Nằm ở đâu | Cookie | Mất khi nào |
|---|---|---|---|
| **App session** | Spring Boot app (`webFilterChain`) | `JSESSIONID` @ `localhost:8081` | Gọi `/logout` của **app**, hoặc session hết hạn/app restart |
| **SSO session** | Keycloak (IdP) | cookie riêng (`KEYCLOAK_SESSION`,...) @ `localhost:8180` | Logout **tại Keycloak** (hoặc dùng "single logout"/`end_session_endpoint`), hoặc session Keycloak hết hạn |

**Hành vi HIỆN TẠI của demo này: bấm "Đăng xuất" = Single Logout (xoá CẢ 2 session)**

```mermaid
sequenceDiagram
    autonumber
    actor U as User (Browser)
    participant W as App (:8081)
    participant KC as Keycloak (:8180)

    Note over U,KC: --- Đã đăng nhập trước đó: App session + SSO session đều còn ---
    U->>W: POST /logout (kèm CSRF token, form trong index.html)
    W->>W: Xoá SecurityContext + invalidate session app (LogoutFilter)
    W->>U: 302 Redirect Keycloak end_session_endpoint<br/>kèm id_token_hint + post_logout_redirect_uri<br/>(OidcClientInitiatedLogoutSuccessHandler)
    U->>KC: GET /realms/demo-realm/protocol/openid-connect/logout?id_token_hint=...&post_logout_redirect_uri=...
    Note over KC: Có id_token_hint -> Keycloak xoá SSO session NGAY,<br/>KHÔNG hiện trang xác nhận "Do you want to log out?"
    KC->>U: 302 Redirect về post_logout_redirect_uri (trang chủ app)
    U->>W: GET / (đã mất CẢ app session + SSO session)

    Note over U,KC: --- Test lại: bấm "Đăng nhập bằng Keycloak" ---
    U->>W: Click "Đăng nhập bằng Keycloak"
    W->>U: 302 Redirect /oauth2/authorization/keycloak
    U->>KC: GET .../auth?... (KHÔNG còn cookie SSO session)
    Note over KC: Không có session hợp lệ -> HIỆN form login
    KC->>U: 200 - Trang login (phải gõ lại username/password)
```

Cơ chế này gọi là **RP-Initiated Logout** (OIDC chuẨn), triển khai bằng
`OidcClientInitiatedLogoutSuccessHandler` (`SecurityConfig#oidcLogoutSuccessHandler`) gắn vào
`.logout().logoutSuccessHandler(...)`. Điểm mấu chốt là tham số **`id_token_hint`** (lấy từ
`OidcUser` hiện tại) — nhờ có nó, Keycloak biết chắc chắn ai đang logout nên xoá session ngay,
**không** hiện trang xác nhận trung gian của Keycloak.

**Vì sao cần biết cơ chế này khi test "đăng nhập thường" (không qua SSO tự động)?**

Vì `/logout` đã xoá cả 2 session, nên sau khi đăng xuất, bấm "Đăng nhập bằng Keycloak" lại **luôn**
phải gõ lại `username`/`password` — đây chính là cách để test lại đúng luồng 2.1 từ đầu (không bị
"tự động đăng nhập lại" do còn sót cookie SSO session).

> ⚠️ **Khác với hành vi SSO "thật"**: nếu có **nhiều app** cùng trust 1 Keycloak, `/logout` ở đây
> chỉ **local logout tại app này về phía route**, nhưng vì dùng RP-Initiated Logout nên nó xoá
> **luôn cả SSO session dùng chung** — nghĩa là user cũng bị đăng xuất khỏi **mọi app khác** đang
> dùng chung SSO session đó (đúng bản chất "Single **Logout**", đối xứng với "Single **Sign-On**").
> Muốn demo hành vi "chỉ xoá session app này, giữ SSO session cho app khác" (ít dùng hơn trong thực
> tế), cần đổi lại `logoutSuccessHandler(oidcLogoutSuccessHandler())` thành
> `logoutSuccessUrl("/")` trong `SecurityConfig#webFilterChain`.

**Ý nghĩa thực tế của SSO** (đúng với tên gọi *Single Sign-On*): nếu có **app thứ 2** cũng khai báo
`issuer-uri` trỏ về cùng `demo-realm`, người dùng đăng nhập app 1 xong, sang app 2 bấm đăng nhập sẽ
**tự động vào luôn** (nhờ cookie SSO session tại `localhost:8180`) — hoàn toàn không phải do app
"nhớ" username/password của mình, mà do **Keycloak nhớ** phiên đăng nhập đó cho mọi app tin tưởng
(trust) vào nó. Đây chính là điểm khác biệt cốt lõi giữa "SSO" và "remember me/giữ session" thông
thường của 1 app đơn lẻ.

## 3. Cấu trúc code

```
security/
  KeycloakRoleClaims.java              # đọc realm_access.roles / resource_access.roles từ claims
  KeycloakJwtAuthenticationConverter.java  # map roles -> ROLE_* cho luồng API (Bearer JWT)
  KeycloakOidcUserService.java             # map roles -> ROLE_* cho luồng web (oauth2Login)
  SecurityConfig.java                      # 2 SecurityFilterChain (api / web)
user/
  AppUser.java, AppUserRepository.java     # bảng local lưu user (JIT), tương đương QT_NGUOI_DUNG
  UserProvisioningService.java             # JIT provisioning, tương đương SsoNguoiDungProvisioner
  CurrentUserService.java                  # đọc user hiện tại từ SecurityContext, giống SecurityUtils
web/WebController.java                     # /, /profile, /admin/dashboard (Thymeleaf)
web/ApiDemoController.java                 # /api-demo - demo luồng API (Direct Access Grant) ngay trên UI
api/ApiController.java                     # /api/whoami, /api/admin-only (REST, Bearer JWT)
```

## 4. Bảng `APP_USER` (JIT provisioning) — chi tiết

| Cột | Ý nghĩa |
|---|---|
| `sso_subject` | claim `sub` của Keycloak — khoá bất biến, **KHÔNG** dùng `username` làm khoá vì user có thể đổi tên |
| `username` | claim `preferred_username`, đồng bộ lại mỗi lần login |
| `roles_csv` | roles từ `realm_access.roles`, ghép dấu phẩy — chỉ để hiển thị/audit, **không** dùng để phân quyền (phân quyền dùng `Authentication.getAuthorities()` map trực tiếp từ JWT mỗi request) |
| `is_admin` | suy ra từ roles tại thời điểm login gần nhất (`roles.contains("admin")`) |
| `first_login_at` / `last_login_at` | set lần đầu tạo / cập nhật mỗi lần login thành công |

Logic nằm ở `UserProvisioningService#provision()`: `findBySsoSubject` → nếu chưa có thì tạo mới, có rồi thì
đồng bộ lại `username/email/roles/lastLoginAt` (upsert), tương tự `SsoNguoiDungProvisioner` trong `scms-service`.
Được gọi ở **cả 2 luồng**: `KeycloakOidcUserService` (web, login) và `KeycloakJwtAuthenticationConverter`
(API, mỗi request có Bearer JWT hợp lệ).

## 5. Yêu cầu hệ thống

- Java 21+, Maven (dùng kèm `mvnw.cmd`)
- Docker Desktop (chạy Keycloak + Oracle Free) — bật WSL2 backend trên Windows

## 6. Chạy lần đầu (tự động)

```
start.cmd
```

Script sẽ: kiểm tra/khởi động Docker → `docker compose up -d` (Keycloak + Oracle) → đợi cả 2
sẵn sàng → `mvnw spring-boot:run` (Flyway tự tạo bảng `APP_USER`).

## 7. Chạy thủ công (từng bước)

```bash
docker compose up -d
# đợi tới khi:
docker logs oracle-free-sso-demo   # thấy "DATABASE IS READY TO USE"
curl http://localhost:8180/realms/demo-realm   # trả về 200 (JSON realm info)

mvnw.cmd spring-boot:run
```

App chạy tại **http://localhost:8081**.

### ⚠️ Lưu ý quan trọng về Flyway `baseline-on-migrate`

`application.yml` có `baseline-on-migrate: true` **và** `baseline-version: 0` (mục đích: cho phép
Flyway tự baseline khi schema đã tồn tại từ trước, không cần chạy `flyway baseline` tay). Nếu bỏ
`baseline-version: 0`, giá trị mặc định là `1` — trùng với version của `V1__create_app_user_table.sql`,
khiến Flyway hiểu nhầm là *"V1 đã được áp dụng rồi"* và **bỏ qua luôn việc tạo bảng `APP_USER`**, sau đó
Hibernate validate schema sẽ báo lỗi `missing table [app_user]`. Luôn để `baseline-version` **nhỏ hơn**
version của migration đầu tiên.

## 8. Tài khoản & thông tin demo (đã import sẵn trong `keycloak/realm-export.json`)

| | |
|---|---|
| Keycloak admin console | http://localhost:8180 — `admin` / `admin` |
| Realm | `demo-realm` |
| Client | `demo-client` / secret `demo-client-secret` |
| User thường | `demo-user` / `demo123` — role `user` |
| User admin | `demo-admin` / `demo123` — role `user` + `admin` |

## 9. Test luồng Web (Authorization Code)

1. Mở http://localhost:8081 → bấm **"Đăng nhập bằng Keycloak"**.
2. Bị redirect sang trang login Keycloak → đăng nhập bằng `demo-user`/`demo123` (hoặc
   `demo-admin`/`demo123`).
3. Được redirect về `/`, thấy tên hiển thị → vào **"Xem thông tin & role"** (`/profile`) để xem
   claims JWT + roles + bản ghi `APP_USER` vừa được JIT-provision.
4. Nếu đăng nhập bằng `demo-admin`, `/profile` sẽ có link vào `/admin/dashboard` (chặn 403 nếu
   dùng `demo-user`).

## 10. Test luồng API (Bearer JWT) — 2 cách: trên UI hoặc bằng curl

### 10.1. Cách nhanh nhất — ngay trên UI, không cần curl

1. Mở http://localhost:8081 (chưa đăng nhập) → bấm **"Test đăng nhập API (nhập user/pass tại đây)"**
   (link tới `/api-demo`).
2. Nhập `demo-user`/`demo123` (hoặc `demo-admin`/`demo123`) → bấm **"Lấy JWT & gọi API"**.
3. Trang hiển thị ngay: `access_token` (rút gọn), kết quả `GET /api/whoami` (luôn thành công),
   kết quả `GET /api/admin-only` (`200 OK` nếu `demo-admin`, hoặc thông báo lỗi 403 nếu
   `demo-user`).
4. So sánh với luồng ①: trang `/api-demo` **không** redirect sang Keycloak, **không** tạo
   `JSESSIONID` — mọi thứ diễn ra ngay trên 1 trang.

### 10.2. Bằng curl (tự tay từng bước, hiểu rõ giao thức hơn)

Lấy access_token bằng **Direct Access Grant** (password grant — chỉ dùng để demo/test, KHÔNG
dùng password grant trong production thật):

```bash
curl -s -X POST "http://localhost:8180/realms/demo-realm/protocol/openid-connect/token" \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password" \
  -d "client_id=demo-client" \
  -d "client_secret=demo-client-secret" \
  -d "username=demo-user" \
  -d "password=demo123"
```

Copy `access_token` trong response, gọi API:

```bash
TOKEN="<access_token vừa lấy>"

curl -s http://localhost:8081/api/whoami -H "Authorization: Bearer $TOKEN"

# demo-user KHÔNG có role admin -> 403 Forbidden
curl -i http://localhost:8081/api/admin-only -H "Authorization: Bearer $TOKEN"
```

Lấy token của `demo-admin` (đổi `username=demo-admin`) rồi gọi lại `/api/admin-only` sẽ thấy
`200 OK`.

> **Trên Windows PowerShell**: `curl` là alias của `Invoke-WebRequest` (không hiểu cú pháp
> `-d "key=value"` nhiều lần kiểu curl thật). Dùng **`curl.exe`** (ép gọi curl thật, có sẵn từ
> Windows 10) thay vì `curl` để các lệnh phía trên chạy đúng.

## 11. Kiểm tra dữ liệu JIT-provision trong Oracle

```bash
docker exec -it oracle-free-sso-demo sqlplus sso_demo/sso_demo@//localhost:1521/FREEPDB1
SQL> SELECT id, sso_subject, username, roles_csv, is_admin, last_login_at FROM app_user;
```

## 12. Kết quả kiểm thử E2E đã xác minh (2026-08-27)

Đã chạy thật toàn bộ luồng (không chỉ code lý thuyết) và xác nhận hoạt động đúng:

| Bước kiểm thử | Kết quả |
|---|---|
| `docker compose up -d` (Keycloak + Oracle) | 2 container `keycloak-sso-demo`, `oracle-free-sso-demo` chạy healthy |
| `mvnw spring-boot:run` | Flyway migrate `V1` thành công → tạo bảng `APP_USER`, Hibernate `validate` pass, Tomcat start port `8081` |
| `POST /realms/demo-realm/protocol/openid-connect/token` (`demo-user`) | Trả `access_token` JWT (RS256) hợp lệ |
| `GET /api/whoami` với token `demo-user` | `200 OK` — trả đúng `subject/username/email/roles=["user"]/authorities=["ROLE_USER"]` |
| `GET /api/admin-only` với token `demo-user` | `403 Forbidden` (đúng, vì thiếu `ROLE_ADMIN`) |
| `GET /api/whoami` + `/api/admin-only` với token `demo-admin` | Cả 2 đều `200 OK`, `authorities=["ROLE_ADMIN","ROLE_USER"]` |
| Kiểm tra bảng `APP_USER` sau khi 2 user gọi API | Cả `demo-user` (`is_admin=FALSE`) và `demo-admin` (`is_admin=TRUE`) đã được JIT-provision, có `last_login_at` cập nhật đúng thời điểm gọi |

→ Toàn bộ pipeline **SSO (OIDC) + JWT (Resource Server) + JIT Provisioning + phân quyền theo role**
hoạt động đúng như thiết kế trên Oracle local qua Docker.

## 13. Thêm migration mới

Thêm file `V2__xxx.sql` vào `src/main/resources/db/migration/`, chạy lại `mvnw spring-boot:run`
— Flyway tự phát hiện và migrate (giống cơ chế trong `scms-service`/`flyway-demo`).

## 14. Dừng / dọn dẹp

```bash
docker compose down          # dừng Keycloak + Oracle (giữ data)
docker compose down -v       # dừng và XOÁ luôn data Oracle (mất hết dữ liệu JIT)
```

## 15. Troubleshooting

- **Port 8081 đã bị chiếm**: đổi `SERVER_PORT` trong `application.yml` hoặc set biến môi trường
  `SERVER_PORT`.
- **Port 8180/1522 đã bị chiếm**: sửa lại port map trong `docker-compose.yml`, nhớ sửa tương ứng
  `KEYCLOAK_ISSUER_URI`/`DB_URL` khi chạy app.
- **Lỗi `invalid_token`/chữ ký JWT sai** khi gọi `/api/**`: kiểm tra `issuer-uri` trong
  `application.yml` phải khớp với `iss` claim trong token (mặc định `http://localhost:8180/realms/demo-realm`).
- **`/profile` không thấy roles**: vào Keycloak admin console → Client scopes → `roles` →
  Mappers → mapper "realm roles" → đảm bảo "Add to ID token" = ON (mặc định Keycloak 26 đã bật).
- **`SchemaManagementException: missing table [app_user]` dù Flyway báo "up to date"**: xem mục 7
  (Flyway `baseline-on-migrate` baseline nhầm version 1). Cách khắc phục nhanh khi gặp lại: xoá
  bảng `flyway_schema_history` (và `app_user` nếu có) trong schema `sso_demo`, sửa
  `baseline-version` đúng, chạy lại app.
- **Xoá bảng để reset Flyway trong container Oracle**: tên bảng `flyway_schema_history` do Flyway
  tạo là *chữ thường*, Oracle mặc định coi định danh không quote là UPPERCASE, nên phải quote khi
  DROP: `DROP TABLE "flyway_schema_history";` (không quote sẽ báo `ORA-00942: table or view does
  not exist`). Cách chạy an toàn nhất trên Windows: ghi câu lệnh vào file `.sql`, `docker cp` file
  đó vào container, rồi `docker exec ... sqlplus -s user/pass@//host:port/SERVICE @/tmp/file.sql`
  — tránh lỗi quoting nhiều lớp khi nhồi SQL trực tiếp qua `bash -c "... | sqlplus"`.
- **Docker Desktop tự restart giữa lúc đang chạy** (thấy lỗi
  `failed to connect to the docker API at npipe://...`): tất cả container đang chạy sẽ bị dừng
  (`Exited (255)`). Chạy lại `docker compose up -d`, đợi Oracle log `DATABASE IS READY TO USE`
  rồi mới chạy tiếp app — dữ liệu trong volume `oracle-free-sso-demo-data` vẫn còn, không mất.
- **PowerShell**: dùng `curl.exe` (không dùng `curl` trần) khi test API bằng `-d`; ghép nhiều
  lệnh trên 1 dòng dùng `;` thay vì `&&` (PowerShell không hỗ trợ `&&` như bash/cmd).
