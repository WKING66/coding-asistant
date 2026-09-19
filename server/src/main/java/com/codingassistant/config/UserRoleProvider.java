package com.codingassistant.config;

import cn.dev33.satoken.stp.StpInterface;
import com.codingassistant.service.AuthService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class UserRoleProvider implements StpInterface {

    private final AuthService authService;

    public UserRoleProvider(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        // 当前只使用角色鉴权，细粒度权限表在出现真实需求前不引入。
        return List.of();
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        // 每次鉴权读取数据库，管理员角色变更可以立即生效，不依赖 Token 内缓存。
        String role = authService.role(Long.parseLong(loginId.toString()));
        return role == null ? List.of() : List.of(role);
    }
}
