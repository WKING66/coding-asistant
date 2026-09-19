package com.codingassistant.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 默认保护全部业务接口，只显式放行健康检查和注册登录入口。
        registry.addInterceptor(new SaInterceptor(handler -> StpUtil.checkLogin()))
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/system/health",
                        "/api/auth/email-code",
                        "/api/auth/register",
                        "/api/auth/login"
                );
        // 前端路由守卫只改善体验，管理员权限必须在服务端再次校验。
        registry.addInterceptor(new SaInterceptor(handler -> StpUtil.checkRole("ADMIN")))
                .addPathPatterns("/api/admin/**");
    }
}
