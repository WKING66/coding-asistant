package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.codingassistant.common.ApiException;
import com.codingassistant.entity.AppUser;
import com.codingassistant.mapper.AppUserMapper;
import com.codingassistant.util.PasswordHasher;
import com.codingassistant.service.UserAdminService;
import com.codingassistant.service.UserAdminService.UserPage;
import com.codingassistant.service.UserAdminService.UserSummary;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

import static com.codingassistant.common.BusinessConstants.ErrorCode.USER_EXISTS;
import static com.codingassistant.common.BusinessConstants.ErrorCode.USER_NOT_FOUND;
import static com.codingassistant.common.BusinessConstants.ErrorCode.VALIDATION;
import static com.codingassistant.common.BusinessConstants.UserRole.ADMIN;
import static com.codingassistant.common.BusinessConstants.UserRole.USER;
import static com.codingassistant.common.BusinessConstants.UserStatus.ACTIVE;
import static com.codingassistant.common.BusinessConstants.UserStatus.DISABLED;

@Service
public class UserAdminServiceImpl implements UserAdminService {

    private final AppUserMapper userMapper;
    private final PasswordHasher passwordHasher;

    public UserAdminServiceImpl(AppUserMapper userMapper, PasswordHasher passwordHasher) {
        this.userMapper = userMapper;
        this.passwordHasher = passwordHasher;
    }

    @Override
    public UserPage list(int page, int pageSize, String rawKeyword) {
        String keyword = rawKeyword == null ? "" : rawKeyword.trim().toLowerCase(Locale.ROOT);
        Page<AppUser> result = userMapper.selectPage(new Page<>(page, pageSize),
                query(keyword).orderByDesc(AppUser::getCreatedAt));
        List<UserSummary> users = result.getRecords()
                .stream().map(UserSummary::from).toList();
        return new UserPage(users, result.getTotal(), page, pageSize);
    }

    @Override
    public UserSummary createAdmin(String rawEmail, String password) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        try {
            passwordHasher.validate(password);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, exception.getMessage());
        }

        AppUser admin = new AppUser();
        admin.setEmail(email);
        admin.setPasswordHash(passwordHasher.hash(password));
        admin.setRole(ADMIN);
        admin.setStatus(ACTIVE);
        admin.setMustChangePassword(true);
        try {
            userMapper.insert(admin);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(USER_EXISTS, HttpStatus.CONFLICT, "该邮箱已注册");
        }
        return UserSummary.from(admin);
    }

    @Override
    public UserSummary updateStatus(long id, String status) {
        AppUser user = userMapper.selectById(id);
        if (user == null) {
            throw new ApiException(USER_NOT_FOUND, HttpStatus.NOT_FOUND, "用户不存在");
        }
        if (!USER.equals(user.getRole())) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "管理员状态不能在此修改");
        }
        user.setStatus(status);
        userMapper.updateById(user);
        if (DISABLED.equals(status)) {
            // 禁用必须立即作用于已有 Token，不能只阻止下一次登录。
            StpUtil.logout(id);
        }
        return UserSummary.from(user);
    }

    private LambdaQueryWrapper<AppUser> query(String keyword) {
        LambdaQueryWrapper<AppUser> query = new LambdaQueryWrapper<>();
        if (!keyword.isBlank()) {
            query.like(AppUser::getEmail, keyword);
        }
        return query;
    }

}
