package com.example.keycloakssojwtsdemo.web;

import com.example.keycloakssojwtsdemo.user.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Trang demo minh hoạ luồng oauth2Login (Authorization Code) — tương đương màn hình
 * "Đăng nhập SSO" gọi {@code AuthController#ssoLogin} rồi redirect về sau khi Keycloak
 * xác thực xong.
 */
@Controller
@RequiredArgsConstructor
public class WebController {

    private final CurrentUserService currentUserService;

    /**
     * Chrome DevTools tự động gửi request này (background probe cho tính năng "Automatic
     * Workspace Folders") khi F12 đang mở, KHÔNG liên quan gì tới luồng SSO/JWT của app.
     * Không có mapping -> Spring trả 404 Whitelabel Error Page, dễ gây nhầm là app lỗi.
     * Trả 204 No Content để im lặng bỏ qua, không hiện trang lỗi nữa.
     */
    @GetMapping("/.well-known/appspecific/com.chrome.devtools.json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void chromeDevtoolsProbe() {
    }

    @GetMapping("/")
    public String home(@AuthenticationPrincipal OidcUser principal, Model model) {
        model.addAttribute("principal", principal);
        return "index";
    }

    @GetMapping("/profile")
    public String profile(@AuthenticationPrincipal OidcUser principal, Model model) {
        var roles = currentUserService.getCurrentRoles();
        model.addAttribute("principal", principal);
        model.addAttribute("roles", roles);
        model.addAttribute("appUser", currentUserService.getCurrentAppUser().orElse(null));
        model.addAttribute("isAdmin", roles.contains("ROLE_ADMIN"));
        return "profile";
    }

    /** Yêu cầu ROLE_ADMIN — minh hoạ authorization theo role lấy từ realm_access.roles. */
    @GetMapping("/admin/dashboard")
    public String adminDashboard(@AuthenticationPrincipal OidcUser principal, Model model) {
        model.addAttribute("principal", principal);
        return "admin-dashboard";
    }
}
