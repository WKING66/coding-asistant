package com.codingassistant.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import static com.codingassistant.common.BusinessConstants.UserRole.ADMIN;

@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 默认保护全部业务接口，只显式放行健康检查、注册登录入口和运行器拉取配置的内部接口。
        registry.addInterceptor(skipAsyncDispatch(new SaInterceptor(handler -> StpUtil.checkLogin())))
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/system/health",
                        "/api/auth/email-code",
                        "/api/auth/register",
                        "/api/auth/login",
                        // 运行器没有用户会话，改用它和 server 共享的 X-Runner-Token 校验，
                        // 校验逻辑在 RunnerConfigController 内，不经过 Sa-Token。
                        "/api/internal/**"
                );
        // 前端路由守卫只改善体验，管理员权限必须在服务端再次校验。
        registry.addInterceptor(skipAsyncDispatch(new SaInterceptor(handler -> StpUtil.checkRole(ADMIN))))
                .addPathPatterns("/api/admin/**");
    }

    /**
     * SSE 会在已鉴权的原请求之后触发 ASYNC 二次分派；异步线程没有 Sa-Token 请求上下文，不能重复鉴权。
     */
    static SaInterceptor skipAsyncDispatch(SaInterceptor delegate) {
        return new SaInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
                return request.getDispatcherType() == DispatcherType.ASYNC || delegate.preHandle(request, response, handler);
            }
        };
    }
}
