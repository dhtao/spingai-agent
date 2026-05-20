package cn.gupao.ai.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 登录页面控制器
 * 处理Spring Security自定义登录页面的路由
 */
@Controller
public class LoginController {

    /**
     * 显示登录页面
     * 使用forward将/login请求转发到静态资源/login.html
     */
    @GetMapping("/login")
    public String showLoginPage() {
        return "forward:/login.html";
    }

    /**
     * 登出成功后的页面（可选）
     * Spring Security的logoutSuccessUrl已配置为"/login?logout"
     * 这个端点可以处理登出后的额外逻辑，但不是必需的
     */
    @GetMapping("/logout")
    public String showLogoutPage() {
        return "redirect:/login?logout";
    }
}