package com.example.keycloakssojwtsdemo.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * Trang demo cho <b>luồng 2.2 (API — Bearer JWT, Resource Owner Password Credentials Grant)</b>,
 * đối lập với luồng 2.1 (Web SSO — Authorization Code) đã có ở trang chủ ("Đăng nhập bằng
 * Keycloak").
 *
 * <p>Khác với oauth2Login (luồng 2.1) — người dùng KHÔNG bị redirect sang trang login của
 * Keycloak. Thay vào đó, username/password được submit thẳng lên app này (server), app gọi
 * ngầm Keycloak's token endpoint bằng grant_type=password (Direct Access Grants) để lấy
 * access_token, rồi dùng chính access_token đó gọi {@code /api/whoami} và
 * {@code /api/admin-only} (đúng là REST API xác thực Bearer JWT, stateless, không session/cookie)
 * và hiển thị kết quả ngay trên trang — mô phỏng cách 1 app khác (mobile/service) gọi API của
 * hệ thống, KHÔNG phải là "tài khoản local riêng" — user/password vẫn là user Keycloak.</p>
 */
@Controller
public class ApiDemoController {

    private final RestClient restClient = RestClient.create();

    @Value("${spring.security.oauth2.client.provider.keycloak.issuer-uri}")
    private String issuerUri;

    @Value("${spring.security.oauth2.client.registration.keycloak.client-id}")
    private String clientId;

    @Value("${spring.security.oauth2.client.registration.keycloak.client-secret}")
    private String clientSecret;

    @Value("${server.port:8081}")
    private String serverPort;

    @GetMapping("/api-demo")
    public String showForm() {
        return "api-login";
    }

    @PostMapping("/api-demo")
    public String testLogin(@RequestParam String username,
                             @RequestParam String password,
                             Model model) {
        model.addAttribute("username", username);
        try {
            Map<String, Object> tokenResponse = requestToken(username, password);
            String accessToken = (String) tokenResponse.get("access_token");

            model.addAttribute("success", true);
            model.addAttribute("accessToken", accessToken);
            model.addAttribute("whoami", callApi("/api/whoami", accessToken));

            try {
                model.addAttribute("adminOnly", callApi("/api/admin-only", accessToken));
            } catch (HttpStatusCodeException e) {
                model.addAttribute("adminOnlyError",
                        "HTTP " + e.getStatusCode().value() + " — không có quyền ADMIN (role thiếu \"admin\")");
            }
        } catch (HttpStatusCodeException e) {
            model.addAttribute("error", "Sai username/password (Keycloak trả HTTP "
                    + e.getStatusCode().value() + " — invalid_grant).");
        } catch (Exception e) {
            model.addAttribute("error", "Lỗi kết nối Keycloak: " + e.getMessage());
        }
        return "api-login";
    }

    /** grant_type=password (Resource Owner Password Credentials) — chỉ dùng để DEMO, không nên dùng ở production. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> requestToken(String username, String password) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("username", username);
        form.add("password", password);

        return restClient.post()
                .uri(issuerUri + "/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> callApi(String path, String accessToken) {
        String url = UriComponentsBuilder.fromUriString("http://localhost:" + serverPort + path)
                .build().toUriString();
        return restClient.get()
                .uri(url)
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(Map.class);
    }
}
