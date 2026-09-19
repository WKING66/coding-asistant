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
        registry.addInterceptor(new SaInterceptor(handler -> StpUtil.checkLogin()))
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/system/health",
                        "/api/auth/email-code",
                        "/api/auth/register",
                        "/api/auth/login"
                );
        registry.addInterceptor(new SaInterceptor(handler -> StpUtil.checkRole("ADMIN")))
                .addPathPatterns("/api/admin/**");
    }
}
