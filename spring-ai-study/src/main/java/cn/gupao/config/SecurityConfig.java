package cn.gupao.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(authorize -> authorize
                .requestMatchers("/", "/static/**", "/login", "/login.html", "/style.css", "/app.js", "/ai/history", "/ai/history/full", "/ai/history/context", "/ai/count", "/ai/select", "/ai/chat", "/ai/user/info").permitAll() // 允许未授权访问一些API
                .requestMatchers("/ai/upload/**", "/ai/uploadPdf/**", "/ai/uploadDocument", "/ai/hybrid/**", "/ai/task/**", "/ai/clear", "/ai/syncBm25").authenticated() // 上传和高级功能需要认证
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/login")
                .defaultSuccessUrl("/")
                .permitAll()
            )
            .logout(logout -> logout
                .logoutSuccessUrl("/login?logout")
                .permitAll()
            )
            .rememberMe(rememberMe -> rememberMe
                .key("uniqueAndSecret")
                .tokenValiditySeconds(86400) // 24小时
            )
            .csrf(AbstractHttpConfigurer::disable) // 为简化，禁用CSRF（生产环境应启用）
            .httpBasic(withDefaults());

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
    
    @Bean
    public UserDetailsService userDetailsService(PasswordEncoder passwordEncoder) {
        // 注意：在生产环境中，应该从数据库或其他外部存储加载用户
        // 这里使用内存用户仅用于演示目的
        
        // 使用BCrypt编码密码
        String userPassword = passwordEncoder.encode("password");
        String adminPassword = passwordEncoder.encode("admin123");
        
        UserDetails user = User.builder()
                .username("user")
                .password(userPassword)
                .roles("USER")
                .build();
        UserDetails admin = User.builder()
                .username("admin")
                .password(adminPassword)
                .roles("ADMIN", "USER")
                .build();
        return new InMemoryUserDetailsManager(user, admin);
    }
}