package com.codingassistant.auth;

import cn.dev33.satoken.stp.StpInterface;
import com.codingassistant.user.AppUser;
import com.codingassistant.user.mapper.AppUserMapper;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class UserRoleProvider implements StpInterface {

    private final AppUserMapper userMapper;

    public UserRoleProvider(AppUserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return List.of();
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        AppUser user = userMapper.selectById(Long.valueOf(loginId.toString()));
        return user == null ? List.of() : List.of(user.getRole());
    }
}
